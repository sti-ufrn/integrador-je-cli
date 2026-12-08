#!/usr/bin/env python3
"""Confere os relatórios do build Maven e os limites de qualidade do projeto."""
import argparse
from collections import Counter
from datetime import date, datetime, timezone
import hashlib
import json
from pathlib import Path
import sys
import time
from urllib.parse import parse_qsl, urlsplit
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile

ROOT = Path(__file__).resolve().parents[2]
POM_NS = {'m': 'http://maven.apache.org/POM/4.0.0'}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_json(path):
    try:
        return json.loads(path.read_text(encoding='utf-8'))
    except ValueError as error:
        raise ValueError(f'{path}: {error}') from error


def read_xml(path, expected):
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as error:
        raise ValueError(f'{path}: {error}') from error
    require(root.tag.rsplit('}', 1)[-1] == expected, f'{path}: esperado {expected}')
    return root


def check_tests(module, totals):
    source = module / 'src/test/java'
    for suffix, runner in [('Test', 'surefire'), ('IT', 'failsafe')]:
        expected = {'.'.join(path.relative_to(source).with_suffix('').parts)
                    for path in source.rglob(f'*{suffix}.java')}
        for report in (module / f'target/{runner}-reports').glob('TEST-*.xml'):
            suite = read_xml(report, 'testsuite')
            count = int(suite.attrib['tests'])
            skipped = int(suite.attrib['skipped'])
            require(count > skipped and not any(int(suite.attrib[key]) for key in ('errors', 'failures')),
                    f'{report}: suíte com falha ou sem testes executados')
            expected.discard(suite.attrib['name'])
            totals[runner] += count - skipped
        require(not expected, f'{runner}: relatórios ausentes para {", ".join(sorted(expected))}')


def source_path(root, value):
    path = (root / value).resolve()
    return path.relative_to(root).as_posix() if path.is_relative_to(root) else path.name


def check_module(root, module, tests, metrics, static, findings):
    check_tests(module, tests)
    sources = list((module / 'src/main/java').rglob('*.java'))
    metrics['maxModuleJavaFiles'] = max(metrics['maxModuleJavaFiles'], len(sources))
    for path in sources:
        metrics['maxJavaFileLines'] = max(metrics['maxJavaFileLines'], len(path.read_text().splitlines()))

    target = module / 'target'
    for tool, filename, tag, item, rule, line in (
            ('Checkstyle', 'checkstyle-result.xml', 'checkstyle', 'error', 'source', 'line'),
            ('PMD', 'pmd.xml', 'pmd', 'violation', 'rule', 'beginline')):
        report = read_xml(target / filename, tag)
        for file in report.findall('.//{*}file'):
            for entry in file.findall('{*}' + item):
                static[tool.lower()] += 1
                name = entry.attrib[rule].rsplit('.', 1)[-1]
                findings.add(f'{tool}:{name}:{source_path(root, file.attrib["name"])}:{entry.attrib[line]}')
                if tool == 'PMD' and name in ('CyclomaticComplexity', 'CognitiveComplexity', 'NPathComplexity'):
                    metrics['complexityViolations'] += 1
    bugs = read_xml(target / 'spotbugsXml.xml', 'BugCollection')
    for bug in bugs.findall('BugInstance'):
        static['spotbugs'] += 1
        source = bug.find('.//SourceLine')
        attrs = source.attrib if source is not None else {}
        findings.add(f'SpotBugs:{bug.attrib["type"]}:{attrs.get("sourcepath", "unknown")}:{attrs.get("start", "0")}')
    cpd = read_xml(target / 'cpd.xml', 'pmd-cpd')
    metrics['duplicateBlocks'] += len(cpd.findall('{*}duplication'))


def check_packaged_inventory(root, version):
    bom = read_json(root / 'target/bom.json')
    require(bom['bomFormat'] == 'CycloneDX' and bom['components'], 'SBOM vazio ou inválido')
    require(bom['metadata']['component']['version'] == version, f'SBOM de versão diferente de {version}')
    inventory = set()
    for component in bom['components']:
        classifier = dict(parse_qsl(urlsplit(component['purl']).query)).get('classifier')
        stem = f"{component['name']}-{component['version']}"
        filename = f'{stem}-{classifier}.jar' if classifier else f'{stem}.jar'
        for item in component.get('hashes', []):
            if item['alg'] == 'SHA-256':
                digest = item['content'].lower()
                inventory.add((filename, digest))
                # O Spring Boot usa o grupo como prefixo quando dois JARs têm o mesmo nome.
                inventory.add((f"{component['group']}-{filename}", digest))
    jar = root / 'integrador-je-cli/target' / f'integrador-je-cli-{version}.jar'
    try:
        with ZipFile(jar) as archive:
            libraries = [entry for entry in archive.infolist()
                         if entry.filename.startswith('BOOT-INF/lib/') and entry.filename.endswith('.jar')]
            require(libraries, f'{jar}: nenhuma biblioteca em BOOT-INF/lib/')
            for entry in libraries:
                digest = hashlib.sha256(archive.read(entry)).hexdigest()
                filename = Path(entry.filename).name
                require((filename, digest) in inventory, f'{entry.filename}: nome ou SHA-256 diverge do SBOM ({digest})')
    except BadZipFile as error:
        raise ValueError(f'{jar}: JAR inválido') from error
    return {'components': len(bom['components']), 'librariesVerifiedBySha256': len(libraries)}


def release_metrics(root, policy, findings):
    detected = total = 0
    for module in ('integrador-je-domain', 'integrador-je-application'):
        path = root / module / 'target/pit-reports/mutations.xml'
        mutations = read_xml(path, 'mutations').findall('mutation')
        require(mutations, f'{path}: relatório PIT vazio')
        total += len(mutations)
        detected += sum(m.get('detected') == 'true' or m.attrib['status'] in
                        ('KILLED', 'TIMED_OUT', 'MEMORY_ERROR', 'NON_VIABLE') for m in mutations)

    target = root / 'target'
    require((target / 'generated-sources/license/THIRD-PARTY.txt').stat().st_size, 'Avisos de terceiros vazios')
    require(read_json(target / 'security/licenses.json')['failures'] == [], 'Revisão de licenças pendente')

    path = target / 'dependency-check-report.json'
    require(time.time() - path.stat().st_mtime <= policy['scaMaxAgeHours'] * 3600, f'{path}: relatório vencido')
    dependencies = read_json(path)['dependencies']
    require(isinstance(dependencies, list) and dependencies, f'{path}: relatório sem dependências')
    severity = Counter(high=0, critical=0)
    for dep in dependencies:
        for vuln in dep.get('vulnerabilities', []):
            component = source_path(root, dep.get('fileName') or dep['filePath'])
            findings.add(f'SCA:{vuln["name"]}:{component}')
            severity[vuln.get('severity', 'unknown').lower()] += 1
    return {'mutation': {'score': detected / total}, 'vulnerabilities': dict(severity)}


def check_waivers(directory, findings, profile):
    for path in sorted(directory.glob('*.json')):
        waiver = read_json(path)
        require(waiver['schemaVersion'] == 1, f'{path}: versão inválida')
        for key in ('finding', 'owner', 'approver', 'reason', 'evidence', 'expiresOn'):
            require(isinstance(waiver.get(key), str) and waiver[key].strip(), f'{path}: falta {key}')
        require(date.fromisoformat(waiver['expiresOn']) >= date.today(), f'{path}: exceção vencida')
        finding = waiver['finding']
        require('*' not in finding and finding.lower() not in ('all', 'any', 'everything'),
                f'{path}: a exceção precisa identificar um único achado')
        if profile == 'release' or not finding.startswith('SCA:'):
            require(finding in findings, f'{path}: achado ausente no build atual')


def check_thresholds(metrics, policy, directory):
    path = directory / 'baseline.json'
    accepted = {}
    if path.is_file():
        baseline = read_json(path)
        require(baseline['schemaVersion'] == 1 and baseline['authoritative'] is True
                and baseline['status'] == 'accepted-legacy', f'{path}: baseline inválida')
        for key in ('approvedBy', 'approvedOn', 'decision'):
            require(isinstance(baseline[key], str) and baseline[key].strip(), f'{path}: falta {key}')
        date.fromisoformat(baseline['approvedOn'])
        accepted = baseline['metrics']
        require(isinstance(accepted, dict) and accepted, f'{path}: faltam métricas')
    for group, observed in metrics.items():
        # O Maven já aplica a política de cobertura. A baseline ainda pode exigir valores maiores.
        limits = {} if group == 'coverage' else policy[group]
        for key, limit in (limits | accepted.get(group, {})).items():
            actual = observed[key]
            minimum = group in ('coverage', 'mutation')
            require(actual >= limit if minimum else actual <= limit,
                    f'{group}.{key} = {actual} ({"mínimo" if minimum else "máximo"} {limit})')


def evaluate(root, profile):
    directory = root / '.quality'
    policy = read_json(directory / 'policy.json')
    pom = read_xml(root / 'pom.xml', 'project')
    plugins = 'm:build/m:plugins/m:plugin'
    spotless = f"{plugins}[m:artifactId='spotless-maven-plugin']"
    require(pom.find(f"{spotless}/m:executions/m:execution/m:goals/m:goal[.='check']", POM_NS)
            is not None, 'Falta a verificação Spotless')
    spotbugs = f"{plugins}[m:artifactId='spotbugs-maven-plugin']"
    require(pom.find(f"{spotbugs}/m:dependencies/m:dependency[m:artifactId='findsecbugs-plugin']", POM_NS)
            is not None, 'Falta o FindSecBugs')

    tests = Counter()
    size = dict(maxJavaFileLines=0, maxModuleJavaFiles=0, complexityViolations=0, duplicateBlocks=0)
    static = dict(checkstyle=0, pmd=0, spotbugs=0)
    findings = set()
    for module in pom.findall('m:modules/m:module', POM_NS):
        check_module(root, root / module.text, tests, size, static, findings)
    require(tests['surefire'] and tests['failsafe'], 'Faltam testes unitários ou de integração')
    arch = root / 'integrador-je-cli/target/surefire-reports/TEST-br.ufrn.sti.je.cli.ArchitectureTest.xml'
    require(arch.is_file(), 'Relatório ArchUnit ausente')

    coverage = read_json(root / 'target/changed-coverage/coverage.json')
    require(coverage['result'] == 'passed' and coverage['failures'] == [], 'Verificação de cobertura reprovada')
    ratios = {key: coverage['metrics'][name]['ratio'] for key, name in (
        ('lines', 'global-line'), ('branches', 'global-branch'),
        ('changedLines', 'changed-line'), ('changedBranches', 'changed-branch'))}
    require(all(isinstance(value, (float, int)) and not isinstance(value, bool) and 0 <= value <= 1
                for value in ratios.values()), 'Relatório de cobertura inválido')
    require(read_json(root / 'target/security/gitleaks.json') == [], 'Varredura de segredos reprovada')
    metrics = {'coverage': ratios, 'maintainability': size, 'staticFindings': static}
    evidence = {'tests': dict(tests)}
    if profile == 'release':
        evidence['sbom'] = check_packaged_inventory(root, pom.findtext('m:version', namespaces=POM_NS))
        metrics.update(release_metrics(root, policy, findings))
    check_thresholds(metrics, policy, directory)
    check_waivers(directory / 'waivers', findings, profile)
    return {**evidence, **metrics}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('profile', choices=('standard', 'release'))
    profile = parser.parse_args().profile
    report = {'profile': profile, 'status': 'failed'}
    try:
        report['evidence'] = evaluate(ROOT, profile)
        report['status'] = 'passed'
    except (KeyError, TypeError, AttributeError, OSError, ValueError) as error:
        report['error'] = str(error)
        print(f'Falha na verificação: {error}', file=sys.stderr)
    stamp = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')
    output = ROOT / '.quality/runs' / f'{stamp}-{profile}' / 'summary.json'
    output.parent.mkdir(parents=True)
    output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f'{profile}: {report["status"]} ({output.relative_to(ROOT)})')
    return int(report['status'] != 'passed')


if __name__ == '__main__':
    sys.exit(main())
