#!/usr/bin/env python3
"""Bloqueia cobertura global e diferencial abaixo dos limites do projeto."""
import fnmatch
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
REPORT = ROOT / 'integrador-je-cli/target/site/jacoco-aggregate/jacoco.xml'
OUTPUT = ROOT / 'target/changed-coverage'
EXCLUDES = ('**/*Configuration.java', '**/*Properties.java', '**/package-info.java')


def git(*args):
    return subprocess.check_output(['git', '-C', str(ROOT), *args], text=True).strip()


def changed_lines():
    ref = os.environ.get('JE_COVERAGE_BASE')
    if ref:
        base = git('rev-parse', '--verify', ref + '^{tree}')
    else:
        local = subprocess.run(['git', '-C', str(ROOT), 'show-ref', '--verify', '--quiet',
                                'refs/heads/develop'], check=False)
        develop = 'refs/heads/develop' if local.returncode == 0 else 'refs/remotes/origin/develop'
        base = git('merge-base', develop, 'HEAD')
    changed = {}
    current = None
    for line in git('diff', '--no-ext-diff', '--unified=0', base, '--', '*.java').splitlines():
        if line.startswith('+++ b/'):
            current = line[6:]
        elif line.startswith('+++ /dev/null'):
            current = None
        elif current and line.startswith('@@'):
            match = re.search(r'\+(\d+)(?:,(\d+))?', line)
            start, count = int(match[1]), int(match[2] or 1)
            changed.setdefault(current, set()).update(range(start, start + count))
    for name in git('ls-files', '--others', '--exclude-standard', '--', '*.java').splitlines():
        changed[name] = set(range(1, len((ROOT / name).read_text().splitlines()) + 1))
    return base, {name: lines for name, lines in changed.items()
                  if '/src/main/java/' in name and lines
                  and not any(fnmatch.fnmatch(name, pattern) for pattern in EXCLUDES)}


def ratio(covered, total):
    return covered / total if total else 1.0


def evaluate():
    tree = ET.parse(REPORT).getroot()
    base, changed = changed_lines()
    sources = {}
    for package in tree.iter('package'):
        for source in package.findall('sourcefile'):
            sources[package.get('name') + '/' + source.get('name')] = source
    failures = []
    counters = {kind: (int(c.get('covered')), int(c.get('covered')) + int(c.get('missed')))
                for c in tree.findall('counter') for kind in [c.get('type')]}
    metrics = {}
    limits = json.loads((ROOT / '.quality/policy.json').read_text())['coverage']
    for kind, threshold in [('LINE', limits['lines']), ('BRANCH', limits['branches'])]:
        covered, total = counters[kind]
        if not total:
            failures.append('Contador de cobertura global vazio: ' + kind)
        metrics['global-' + kind.lower()] = {'covered': covered, 'total': total, 'ratio': ratio(covered, total), 'minimum': threshold}
    lines_covered = lines_total = branches_covered = branches_total = 0
    uncovered = []
    for name, changed_set in changed.items():
        suffix = name.split('/src/main/java/', 1)[1]
        source = sources.get(suffix)
        if source is None:
            failures.append('Sem relatório de cobertura: ' + name)
            continue
        if (ROOT / name).stat().st_mtime_ns > REPORT.stat().st_mtime_ns:
            failures.append('Código posterior ao relatório: ' + name)
        for line in source.findall('line'):
            if int(line.get('nr')) not in changed_set:
                continue
            covered, missed = int(line.get('ci')), int(line.get('mi'))
            if covered + missed:
                lines_total += 1
                lines_covered += covered > 0
                if not covered:
                    uncovered.append(name + ':' + line.get('nr'))
            branches_covered += int(line.get('cb'))
            branches_total += int(line.get('cb')) + int(line.get('mb'))
    metrics['changed-line'] = {'covered': lines_covered, 'total': lines_total, 'ratio': ratio(lines_covered, lines_total), 'minimum': limits['changedLines']}
    metrics['changed-branch'] = {'covered': branches_covered, 'total': branches_total, 'ratio': ratio(branches_covered, branches_total), 'minimum': limits['changedBranches']}
    for name, value in metrics.items():
        if value['ratio'] < value['minimum']:
            failures.append(f"{name}: {value['ratio']:.2%} abaixo de {value['minimum']:.0%}")
    return {'base': base, 'metrics': metrics, 'uncovered': uncovered, 'failures': failures}


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    try:
        summary = evaluate()
    except (OSError, ValueError, TypeError, KeyError, ET.ParseError, subprocess.CalledProcessError):
        summary = {'metrics': {}, 'failures': ['Confira o relatório JaCoCo e o histórico Git de develop ou origin/develop.']}
    summary['result'] = 'failed' if summary['failures'] else 'passed'
    (OUTPUT / 'coverage.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
    text = ['# Cobertura global e diferencial', '', 'Resultado: ' + summary['result'], '',
            '| Métrica | Cobertos | Total | Cobertura | Mínimo |', '| --- | ---: | ---: | ---: | ---: |']
    for name, value in summary['metrics'].items():
        text.append(f"| {name} | {value['covered']} | {value['total']} | {value['ratio']:.2%} | {value['minimum']:.0%} |")
    text.extend(['', *summary['failures'], ''])
    (OUTPUT / 'summary.md').write_text('\n'.join(text))
    suite = ET.Element('testsuite', name='je.coverage', tests='1', failures=str(bool(summary['failures'])*1), errors='0', skipped='0')
    case = ET.SubElement(suite, 'testcase', name='global-and-changed-coverage')
    if summary['failures']:
        ET.SubElement(case, 'failure', message='; '.join(summary['failures']))
    ET.ElementTree(suite).write(OUTPUT / 'TEST-coverage.xml', encoding='utf-8', xml_declaration=True)
    print('\n'.join(text))
    return bool(summary['failures'])*1


if __name__ == '__main__':
    sys.exit(main())
