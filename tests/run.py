#!/usr/bin/env python3
"""Run selected test suites with one environment config. The stack must already be running."""
import argparse
import os
import subprocess
import shutil
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from tests.config import DEFAULT_CONFIG, load_config, target_env
from tests.report import write_report

SUITES = ['unit', 'backend', 'frontend', 'api', 'e2e', 'history', 'load']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('suites', nargs='*', choices=['all', *SUITES], default=['all'])
    parser.add_argument('--config', type=Path, default=DEFAULT_CONFIG)
    parser.add_argument('--environment', choices=['local', 'server'])
    args = parser.parse_args()
    try:
        config = load_config(args.config, args.environment)
    except (ValueError, KeyError, OSError) as error:
        parser.error(str(error))
    selected = SUITES if not args.suites or 'all' in args.suites else args.suites
    out = ROOT / '.metrics/tests'
    out.mkdir(parents=True, exist_ok=True)
    env = {**os.environ, **target_env(config), 'LOG_FORMAT': 'logstash', 'PYTHONUNBUFFERED': '1'}
    if 'PLAYWRIGHT_CHANNEL' not in env and not Path('/Applications/Google Chrome.app').exists():
        env['PLAYWRIGHT_CHANNEL'] = 'chromium'
        env['PLAYWRIGHT_BROWSERS_PATH'] = str(ROOT / '.metrics/browsers')
    env['TEST_OCR_MODE'] = 'native' if shutil.which('tesseract') else 'docker'
    if env['TEST_OCR_MODE'] == 'docker':
        env['PATH'] = str(ROOT / 'tests/bin') + os.pathsep + env.get('PATH', '')
    stages = []
    def run(name, cmd, cwd=ROOT, stdin=None):
        started = time.monotonic()
        print(f'[{name}] running', flush=True)
        with (out / f'{name}.log').open('w') as stream:
            try:
                result = subprocess.run([str(x) for x in cmd], cwd=cwd, env=env, input=stdin, text=True, stdout=stream, stderr=subprocess.STDOUT)
                code = result.returncode
            except OSError as error:
                stream.write(str(error)); code = 1
        stage = {'name': name, 'exit_code': code, 'seconds': time.monotonic() - started, 'log': f'.metrics/tests/{name}.log'}
        stages.append(stage)
        write_report(stages, config['environment'])
        print(f"[{name}] {'PASS' if code == 0 else 'FAIL'} ({stage['seconds']:.1f}s)", flush=True)
    for suite in selected:
        if suite == 'unit':
            run('tooling', [sys.executable, '-m', 'unittest', 'discover', '-s', 'tests/tooling', '-p', 'test_*.py'])
            files = sorted((ROOT / 'tests/frontend').glob('*.test.mjs')) + sorted((ROOT / 'tests/prototype').glob('*.test.mjs'))
            run('node', ['node', '--experimental-test-coverage', '--test-coverage-exclude=**/node_modules/**', '--test-coverage-exclude=tests/**',
                         '--test-reporter=spec', '--test-reporter-destination=stdout', '--test-reporter=lcov',
                         f'--test-reporter-destination={out / "node-coverage.lcov"}', '--test', *files])
        elif suite == 'backend':
            run('backend', ['./gradlew', 'test', 'metricsSelfTest', 'checkArchitecture', '--console=plain'], ROOT / 'backend')
        elif suite == 'frontend':
            for module in ('shared', 'client-web', 'bank-web'):
                run(f'types-{module}', ['node', 'node_modules/typescript/bin/tsc', '-p', f'{module}/tsconfig.json'], ROOT / 'frontend')
        elif suite == 'api':
            run('smoke', ['bash', 'tests/api/smoke.sh'])
            run('api-scenarios', [sys.executable, 'tests/api/demo_scenarios.py', '--api', config['target']['api_url']])
            run('api-contract', [sys.executable, 'tests/api/check_collection.py'])
        elif suite == 'e2e':
            shutil.rmtree(ROOT / '.metrics/browser-samples', ignore_errors=True)
            (ROOT / '.metrics/browser-results.json').unlink(missing_ok=True)
            env['METRICS_COLLECT'] = '1'
            run('e2e', ['node', 'node_modules/@playwright/test/cli.js', 'test'], ROOT / 'tests/e2e')
        elif suite == 'history':
            run('history', ['docker', 'compose', '--env-file', ROOT / '.metrics/monitoring.env', '-f', ROOT / 'monitoring/compose.yml',
                            'exec', '-T', 'history', 'python', '-'], stdin=(ROOT / 'tests/monitoring/test_history.py').read_text())
        elif suite == 'load':
            run('load', [sys.executable, 'tests/load/run.py', '--config', args.config.resolve(), '--environment', config['environment']])
    report = write_report(stages, config['environment'])
    print(f"Report: {out / 'report.md'}")
    return 0 if report['status'] == 'ok' else 1


if __name__ == '__main__':
    raise SystemExit(main())
