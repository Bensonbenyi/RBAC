#!/usr/bin/env python3
"""汇总各 Maven 模块的 Surefire 结果与 JaCoCo 覆盖率，写入 docs/implementation。"""
from datetime import date
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
version = (ROOT / 'docs/redesign/VERSION').read_text().strip()
modules = sys.argv[1:] or ['backend', 'rbac-core', 'backend-full']
result = {'version': version, 'date': date.today().isoformat(), 'modules': {}}

for module in modules:
    target = ROOT / module / 'target'
    suites = []
    tests = failures = errors = skipped = 0
    for report in sorted((target / 'surefire-reports').glob('TEST-*.xml')):
        root = ET.parse(report).getroot()
        values = {key: int(root.attrib.get(key, 0)) for key in ('tests', 'failures', 'errors', 'skipped')}
        tests += values['tests']
        failures += values['failures']
        errors += values['errors']
        skipped += values['skipped']
        suites.append({'name': root.attrib.get('name', report.stem), **values})
    jacoco = target / 'site/jacoco/jacoco.xml'
    coverage = {}
    if jacoco.exists():
        root = ET.parse(jacoco).getroot()
        for counter in root.findall('counter'):
            covered = int(counter.attrib['covered'])
            missed = int(counter.attrib['missed'])
            total = covered + missed
            coverage[counter.attrib['type']] = {
                'covered': covered,
                'missed': missed,
                'percent': round(100 * covered / total, 2) if total else 100.0,
            }
    result['modules'][module] = {
        'tests': tests,
        'failures': failures,
        'errors': errors,
        'skipped': skipped,
        'suites': suites,
        'coverage': coverage,
    }

output = ROOT / 'docs/implementation' / f'test-summary-{version}.json'
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
print(f'测试汇总写入 {output.relative_to(ROOT)}')
