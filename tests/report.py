"""Collect actual test outcomes and coverage; no inferred 100% for unexecuted code."""
import json
import re
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / '.metrics/tests'


def jvm_reports():
    modules = {}
    for module in ('api', 'fns-common', 'integration-mocks'):
        build = ROOT / 'backend' / module / 'build'
        files = list((build / 'test-results/test').glob('TEST-*.xml'))
        errors = []
        counts = {key: 0 for key in ('tests', 'failures', 'errors', 'skipped')}
        for file in files:
            try:
                suite = ET.parse(file).getroot()
            except (ET.ParseError, OSError):
                errors.append(str(file.relative_to(ROOT))); continue
            for key in counts:
                counts[key] += int(suite.get(key, 0))
        expected = set()
        for source in (ROOT / 'tests/backend' / module / 'kotlin').rglob('*.kt'):
            text = source.read_text()
            package = re.search(r'^package ([\w.]+)', text, re.M)
            if not package:
                continue
            for match in re.finditer(r'\b(abstract\s+)?class\s+(\w+(?:Test|Tests))\b', text):
                if not match.group(1):
                    expected.add(package.group(1) + '.' + match.group(2))
        actual = {file.name[5:-4] for file in files}
        missing_classes = sorted(expected - actual)
        coverage_file = build / 'reports/jacoco/test/jacocoTestReport.xml'
        coverage = {}
        if coverage_file.exists():
            try:
                counters = ET.parse(coverage_file).getroot().findall('counter')
            except (ET.ParseError, OSError):
                errors.append(str(coverage_file.relative_to(ROOT))); counters = []
            for counter in counters:
                if counter.get('type') in ('LINE', 'BRANCH'):
                    hit, missed = int(counter.get('covered')), int(counter.get('missed'))
                    coverage[counter.get('type').lower()] = {'covered': hit, 'missed': missed,
                        'percent': round(100 * hit / (hit + missed), 2) if hit + missed else None}
        modules[module] = {**counts, 'coverage': coverage, 'report_files': len(files), 'incomplete_reports': errors, 'missing_test_classes': missing_classes}
    return modules


def lcov_report(file):
    counts = {key: 0 for key in ('LF', 'LH', 'BRF', 'BRH')}
    files = []
    if file.exists():
        for line in file.read_text().splitlines():
            key, _, value = line.partition(':')
            if key in counts:
                counts[key] += int(value)
            if key == 'SF':
                files.append(value)
    return {'files': files, 'line': round(100 * counts['LH'] / counts['LF'], 2) if counts['LF'] else None,
            'branch': round(100 * counts['BRH'] / counts['BRF'], 2) if counts['BRF'] else None}


def write_report(stages, environment):
    OUT.mkdir(parents=True, exist_ok=True)
    result = {'captured_at': datetime.now(timezone.utc).isoformat(), 'environment': environment, 'stages': stages,
              'backend': jvm_reports(), 'backend_executed_in_this_run': any(stage['name'] == 'backend' for stage in stages), 'frontend_unit_coverage': lcov_report(OUT / 'node-coverage.lcov'),
              'coverage_scope': 'Reports not produced by a selected stage are prior artifacts with timestamps, not new results. JVM: all production classes in three modules. Node: executed pure modules only. Browser: separate V8 report; not proof of all UI paths.'}
    for name, file in [('api_contract', OUT / 'api-contract.json'), ('e2e', OUT / 'e2e/results.json'),
                       ('browser_coverage', ROOT / '.metrics/browser-results.json'), ('load', ROOT / '.metrics/load-run.json')]:
        if file.exists():
            result[name] = {'artifact': str(file.relative_to(ROOT)), 'modified_at': datetime.fromtimestamp(file.stat().st_mtime, timezone.utc).isoformat()}
    result['status'] = 'failed' if any(stage['exit_code'] != 0 for stage in stages) else 'ok'
    (OUT / 'report.json').write_text(json.dumps(result, ensure_ascii=False, indent=2))
    lines = ['# Test report', '', f"Environment: {environment}; result: {result['status']}", '',
             '| Stage | Result | Seconds |', '|---|---|---:|']
    for stage in stages:
        lines.append(f"| {stage['name']} | {'PASS' if not stage['exit_code'] else 'FAIL'} | {stage['seconds']:.1f} |")
    lines += ['', '| JVM module | Tests | Skipped | Line coverage | Branch coverage |', '|---|---:|---:|---:|---:|']
    for module, data in result['backend'].items():
        line = data['coverage'].get('line', {}).get('percent')
        branch = data['coverage'].get('branch', {}).get('percent')
        lines.append(f"| {module} | {data['tests']} | {data['skipped']} | {line}% | {branch}% |")
    lines += ['', result['coverage_scope'], '', 'Raw outputs: .metrics/tests/*.log; API schema report, E2E JSON/JUnit/HTML and load reports are linked in report.json.']
    (OUT / 'report.md').write_text('\n'.join(lines) + '\n')
    return result


if __name__ == '__main__':
    reports = jvm_reports()
    failures = {module: data['missing_test_classes'] for module, data in reports.items() if data['missing_test_classes']}
    if failures:
        raise SystemExit('Incomplete test discovery (run without the old compiler cache): ' + json.dumps(failures))
    print('Test inventory: all concrete test classes have JUnit results')
