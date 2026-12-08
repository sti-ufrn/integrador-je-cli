"""Regressões dos controles que complementam as verificações nativas do Maven."""
from collections import Counter
from datetime import date, timedelta
from pathlib import Path
import hashlib
import json
import os
import sys
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / 'scripts/quality'))
import coverage as project_coverage
import quality_gate as gate


class QualityGateTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.policy = gate.read_json(ROOT / '.quality/policy.json')

    def write(self, name, content):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content if isinstance(content, str) else json.dumps(content))
        return path

    def test_both_runners_require_reports_for_their_suites(self):
        for suffix, runner in [('Test', 'surefire'), ('IT', 'failsafe')]:
            name = 'Project' + suffix
            self.write(f'src/test/java/pkg/{name}.java', '')
            with self.subTest(runner=runner), self.assertRaisesRegex(ValueError, 'pkg.' + name):
                gate.check_tests(self.root, Counter())
            path = self.write(f'target/{runner}-reports/TEST-pkg.{name}.xml',
                              f'<testsuite name="pkg.{name}" tests="1" failures="0" errors="0" skipped="0"/>')
            good = path.read_text()
            for key in ('failures', 'errors', 'skipped'):
                path.write_text(good.replace(f'{key}="0"', f'{key}="1"'))
                with self.subTest(key=key), self.assertRaisesRegex(ValueError, 'suíte'):
                    gate.check_tests(self.root, Counter())
            path.write_text(good)
        totals = Counter()
        gate.check_tests(self.root, totals)
        self.assertEqual(totals, {'surefire': 1, 'failsafe': 1})

    def test_static_reports_and_size_limits(self):
        self.write('src/main/java/A.java', 'class A {}\n')
        self.write('target/checkstyle-result.xml', '<checkstyle/>')
        self.write('target/spotbugsXml.xml', '<BugCollection/>')
        self.write('target/pmd.xml', '<pmd><file name="A.java"><violation rule="CognitiveComplexity" beginline="1"/></file></pmd>')
        args = (self.root, self.root, Counter(), Counter(), Counter(), set())
        with self.assertRaises(FileNotFoundError):
            gate.check_module(*args)
        self.write('target/cpd.xml', '<broken')
        with self.assertRaisesRegex(ValueError, 'cpd.xml'):
            gate.check_module(*args)
        self.write('target/cpd.xml', '<pmd-cpd><duplication lines="20"/></pmd-cpd>')
        size, static, findings = Counter(), Counter(), set()
        gate.check_module(self.root, self.root, Counter(), size, static, findings)
        self.assertEqual(size, dict(maxJavaFileLines=1, maxModuleJavaFiles=1, complexityViolations=1, duplicateBlocks=1))
        self.assertEqual(static['pmd'], 1)
        self.assertIn('PMD:CognitiveComplexity:A.java:1', findings)
        for key, limit in self.policy['maintainability'].items():
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                observed = {**dict.fromkeys(size, 0), key: limit + 1}
                gate.check_thresholds({'maintainability': observed}, self.policy, self.root)

    def test_maven_coverage_checks_global_and_changed_code(self):
        self.write('.quality/policy.json', self.policy)
        source = 'module/src/main/java/pkg/A.java'
        self.write(source, 'class A {}')
        template = ('<report><package name="pkg"><sourcefile name="A.java">'
                    '<line nr="1" ci="{ci}" mi="{mi}" cb="{cb}" mb="{mb}"/>'
                    '</sourcefile></package><counter type="LINE" covered="{lc}" missed="{lm}"/>'
                    '<counter type="BRANCH" covered="{bc}" missed="{bm}"/></report>')
        counters = dict(ci=1, mi=0, cb=1, mb=0, lc=9, lm=1, bc=8, bm=2)
        cases = [({}, []), ({'lc': 8}, ['global-line']), ({'bc': 7}, ['global-branch']),
                 ({'ci': 0, 'mi': 1}, ['changed-line']), ({'cb': 8, 'mb': 2}, ['changed-branch']),
                 ({'lc': 0, 'lm': 0}, ['global vazio'])]
        for updates, expected in cases:
            report = self.write('jacoco.xml', template.format(**(counters | updates)))
            with self.subTest(updates=updates), patch.multiple(project_coverage, ROOT=self.root, REPORT=report), \
                    patch.object(project_coverage, 'changed_lines', return_value=('develop', {source: {1}})):
                failures = project_coverage.evaluate()['failures']
                self.assertEqual(len(failures), len(expected), failures)
                for fragment in expected:
                    self.assertIn(fragment, failures[0])

    def test_accepted_baseline_is_enforced(self):
        baseline = {'schemaVersion': 1, 'authoritative': True, 'status': 'accepted-legacy',
                    'approvedBy': 'STI', 'approvedOn': '2026-01-01', 'decision': 'Referência',
                    'metrics': {'coverage': {'lines': .96}}}
        self.write('baseline.json', baseline)
        gate.check_thresholds({'coverage': {'lines': .96}}, self.policy, self.root)
        with self.assertRaisesRegex(ValueError, 'coverage.lines'):
            gate.check_thresholds({'coverage': {'lines': .95}}, self.policy, self.root)

    def test_waivers_require_a_current_exact_finding_and_expiration(self):
        finding = 'PMD:CognitiveComplexity:A.java:1'
        waiver = dict(schemaVersion=1, owner='STI', approver='UFRN', reason='Teste', evidence='pmd.xml',
                      finding=finding, expiresOn=date.today().isoformat())
        self.write('one.json', waiver)
        gate.check_waivers(self.root, {finding}, 'standard')
        for fields in ({'expiresOn': str(date.today() - timedelta(days=1))}, {'finding': '*'},
                       {'owner': ''}, {'finding': 'PMD:unused'}):
            self.write('one.json', waiver | fields)
            with self.subTest(fields=fields), self.assertRaises(ValueError):
                gate.check_waivers(self.root, {finding}, 'standard')

    def test_packaged_libraries_must_match_the_sbom_by_sha256(self):
        version = '1.0.0-SNAPSHOT'
        jar = self.root / f'integrador-je-cli/target/integrador-je-cli-{version}.jar'
        jar.parent.mkdir(parents=True)

        def component(name, data, qualifier=''):
            return {'group': 'example', 'name': name, 'version': '1',
                    'purl': f'pkg:maven/example/{name}@1?type=jar{qualifier}',
                    'hashes': [{'alg': 'SHA-256', 'content': hashlib.sha256(data).hexdigest()}]}

        domain = component('domain', b'modulo local', '&classifier=extra')
        tool = component('spring-boot-jarmode-tools', b'ferramentas')
        bom = {'bomFormat': 'CycloneDX', 'metadata': {'component': {'version': version}},
               'components': [domain, tool]}
        self.write('target/bom.json', bom)
        with ZipFile(jar, 'w') as archive:
            archive.writestr('META-INF/MANIFEST.MF', 'Manifest-Version: 1.0')
        with self.assertRaisesRegex(ValueError, 'nenhuma biblioteca'):
            gate.check_packaged_inventory(self.root, version)
        with ZipFile(jar, 'a') as archive:
            archive.writestr('BOOT-INF/lib/domain-1-extra.jar', b'modulo local')
            archive.writestr('BOOT-INF/lib/spring-boot-jarmode-tools-1.jar', b'ferramentas')
        self.assertEqual(gate.check_packaged_inventory(self.root, version)['librariesVerifiedBySha256'], 2)
        with self.assertRaisesRegex(ValueError, 'versão'):
            gate.check_packaged_inventory(self.root, 'outra-versao')

        invalid = {'inventário vazio': [], 'ferramenta ausente': [domain],
                   'conteúdo divergente': [domain, component('spring-boot-jarmode-tools', b'outro')],
                   'nome divergente': [domain, component('outra-biblioteca', b'ferramentas')]}
        for case, components in invalid.items():
            self.write('target/bom.json', {**bom, 'components': components})
            with self.subTest(case=case), self.assertRaisesRegex(ValueError, 'SBOM'):
                gate.check_packaged_inventory(self.root, version)

    def test_release_requires_current_sca_mutation_and_licenses(self):
        for module in ('domain', 'application'):
            self.write(f'integrador-je-{module}/target/pit-reports/mutations.xml',
                       '<mutations><mutation detected="true" status="KILLED"/></mutations>')
        self.write('target/generated-sources/license/THIRD-PARTY.txt', 'Avisos')
        self.write('target/security/licenses.json', {'failures': []})
        sca = self.write('target/dependency-check-report.json', {'dependencies': [{'fileName': 'jdbc.jar'}]})
        metrics = gate.release_metrics(self.root, self.policy, set())
        gate.check_thresholds(metrics, self.policy, self.root)
        for severity in ('high', 'critical'):
            sca.write_text(json.dumps({'dependencies': [{'fileName': 'jdbc.jar', 'vulnerabilities': [
                {'name': 'CVE-test', 'severity': severity.upper()}]}]}))
            findings = set()
            metrics = gate.release_metrics(self.root, self.policy, findings)
            self.assertEqual(findings, {'SCA:CVE-test:jdbc.jar'})
            with self.subTest(severity=severity), self.assertRaisesRegex(ValueError, severity):
                gate.check_thresholds(metrics, self.policy, self.root)
        os.utime(sca, (0, 0))
        with self.assertRaisesRegex(ValueError, 'vencido'):
            gate.release_metrics(self.root, self.policy, set())
        sca.touch()
        for path, invalid in [('target/security/licenses.json', {'failures': ['jdbc']}),
                              ('integrador-je-domain/target/pit-reports/mutations.xml', '<mutations/>')]:
            with self.subTest(path=path):
                original = (self.root / path).read_text()
                self.write(path, invalid)
                with self.assertRaises(ValueError):
                    gate.release_metrics(self.root, self.policy, set())
                self.write(path, original)
        self.write('integrador-je-domain/target/pit-reports/mutations.xml',
                   '<mutations><mutation detected="false" status="SURVIVED"/></mutations>')
        metrics = gate.release_metrics(self.root, self.policy, set())
        with self.assertRaisesRegex(ValueError, 'mutation.score'):
            gate.check_thresholds(metrics, self.policy, self.root)


if __name__ == '__main__':
    unittest.main()
