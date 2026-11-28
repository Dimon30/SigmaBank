#!/usr/bin/env python3
"""Local monitoring lifecycle, immutable run envelopes and isolated benchmarks."""
import argparse
import hashlib
import json
import os
import platform
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import time
import urllib.request
import uuid
import xml.etree.ElementTree as ET
import threading
from datetime import datetime, timezone
from prometheus_snapshot import measurements as runtime_measurements
from repeated import aggregate

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / '.metrics'
MONITORING = ROOT / 'monitoring'
METHOD = 'sigma-metrics-v1'


def command(args, cwd=ROOT, env=None):
    subprocess.run([str(x) for x in args], cwd=cwd, env=env, check=True)


def output(args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def version():
    commit = os.environ.get('GITHUB_SHA') or output(['git', 'rev-parse', 'HEAD'])
    if not os.environ.get('CI'):
        diff = subprocess.check_output(['git', 'diff', 'HEAD', '--binary'], cwd=ROOT)
        untracked = output(['git', 'ls-files', '--others', '--exclude-standard']).splitlines()
        digest = hashlib.sha256(diff)
        for name in untracked:
            p = ROOT / name
            if p.is_file():
                digest.update(name.encode()); digest.update(p.read_bytes())
        if diff or untracked:
            commit += '-dirty-' + digest.hexdigest()[:12]
    return commit


def settings():
    OUT.mkdir(exist_ok=True)
    os.chmod(OUT, 0o700)
    file = OUT / 'monitoring.env'
    if not file.exists():
        with file.open('x') as stream:
            os.chmod(file, 0o600)
            for name in ('METRICS_DB_PASSWORD', 'METRICS_READER_PASSWORD', 'METRICS_INGEST_TOKEN', 'GRAFANA_PASSWORD'):
                stream.write(f'{name}={secrets.token_hex(24)}\n')
    config = dict(line.split('=', 1) for line in file.read_text().splitlines() if line and not line.startswith('#'))
    for name in ('METRICS_DB_PASSWORD', 'METRICS_READER_PASSWORD', 'METRICS_INGEST_TOKEN', 'GRAFANA_PASSWORD'):
        if not config.get(name):
            config[name] = secrets.token_hex(24)
    file.write_text(''.join(f'{name}={value}\n' for name, value in config.items()))
    os.chmod(file, 0o600)
    secret_defaults = {
        'telegram-bot-token': '',
        'telegram-chat-id': '0\n',
        'monitoring-heartbeat-curl.conf': '',
    }
    for name, initial in secret_defaults.items():
        secret_file = OUT / name
        if not secret_file.exists():
            secret_file.write_text(initial)
            os.chmod(secret_file, 0o644)
    bot_token = (OUT / 'telegram-bot-token').read_text().strip()
    chat_id = (OUT / 'telegram-chat-id').read_text().strip()
    alertmanager_config = MONITORING / ('alertmanager.yml' if bot_token and chat_id.lstrip('-').isdigit() else 'alertmanager.disabled.yml')
    (OUT / 'alertmanager.yml').write_text(alertmanager_config.read_text())
    os.chmod(OUT / 'alertmanager.yml', 0o644)
    return config


def monitor(*args):
    settings()
    env_files = []
    if (ROOT / '.env').exists():
        env_files.extend(['--env-file', ROOT / '.env'])
    env_files.extend(['--env-file', OUT / 'monitoring.env'])
    command(['docker', 'compose', *env_files, '-f', MONITORING / 'compose.yml', *args])


def post(route, data, url=None, token=None):
    config = settings()
    url = url or os.environ.get('METRICS_URL', 'http://127.0.0.1:9130')
    token = token or os.environ.get('METRICS_TOKEN') or config['METRICS_INGEST_TOKEN']
    request = urllib.request.Request(url.rstrip('/') + route, json.dumps(data).encode(), {
        'Content-Type': 'application/json', 'Authorization': 'Bearer ' + token,
    })
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                response.read()
            return
        except OSError:
            if attempt == 2:
                raise
            time.sleep(1)


def envelope(kind, measurements, conditions, details=None, status='ok', commit=None):
    return dict(id=str(uuid.uuid4()), commit=commit or version(),
                captured_at=datetime.now(timezone.utc).isoformat(),
                branch=os.environ.get('GITHUB_HEAD_REF') or os.environ.get('GITHUB_REF_NAME') or output(['git', 'branch', '--show-current']) or 'detached',
                kind=kind, environment=os.environ.get('METRICS_ENVIRONMENT', 'local'), methodology=METHOD,
                conditions=conditions, measurements=measurements, details=details or {}, status=status)


def persist(data, name, upload=True):
    OUT.mkdir(exist_ok=True)
    file = OUT / name
    file.write_text(json.dumps(data, ensure_ascii=False, indent=2))
    if upload:
        post('/runs', data)
    print(f'Measurement saved: {file}')


def measurement(component, entity, metric, value, unit):
    return dict(component=component, entity=entity, metric=metric, value=value, unit=unit)


def package_code(upload=True):
    measurements, details = [], {}
    missing = []
    for name in ('backend-code', 'frontend-code'):
        file = OUT / f'{name}.json'
        if not file.exists():
            missing.append(name); continue
        data = json.loads(file.read_text())
        measurements.extend(data['measurements']); details[name] = data['details']
    report = ROOT / 'backend/api/build/reports/jacoco/test/jacocoTestReport.xml'
    if not report.exists():
        report = OUT / 'backend-coverage.xml'
    if report.exists():
        for counter in ET.parse(report).getroot().findall('counter'):
            kind = counter.attrib['type'].lower()
            if kind not in ('line', 'branch'):
                continue
            covered, missed = int(counter.attrib['covered']), int(counter.attrib['missed'])
            if covered + missed:
                measurements.append(measurement('backend', 'api', f'coverage.{kind}', 100 * covered / (covered + missed), 'percent'))
    else:
        missing.append('backend-coverage')
    # Изменение конфигурации инструментов делает набор несопоставимым автоматически.
    config = hashlib.sha256()
    for file in ('scripts/metrics/BackendMetrics.java', 'frontend/scripts/code-metrics.mjs'):
        config.update((ROOT / file).read_bytes())
    data = envelope('code', measurements, {'analyzer': config.hexdigest(), 'scope': 'all'},
                    {**details, 'missing': missing}, 'partial' if missing else 'ok')
    data['methodology'] = 'sigma-code-v3'
    persist(data, 'code-run.json', upload)
    stages = [json.loads(p.read_text()) for p in sorted((OUT/'timings').glob('*.json'))]
    if stages:
        values = []
        for stage in stages:
            values.append(measurement('ci',stage['stage'],'duration',stage['duration_seconds'],'seconds'))
            values.append(measurement('ci',stage['stage'],'exit_code',stage['exit_code'],'code'))
        ci = envelope('ci',values,{'scope':'ci-stages'}, {'stages':stages},
                      'failed' if any(s['exit_code'] for s in stages) else 'ok')
        persist(ci,'ci-run.json',upload)


def benchmark(upload=True, repetitions=3):
    if not 3 <= repetitions <= 10:
        raise ValueError('Use 3 to 10 independent repetitions')
    OUT.mkdir(exist_ok=True)
    # Не допускаем одновременно два прогона в этом checkout.
    import fcntl
    with (OUT / 'benchmark.lock').open('w') as lock:
        repeated_results = []
        conditions = dict(scenario='coffee-approval-v2', repetitions=repetitions,
                          reset='fresh-database-per-repetition', warmup_applications=3,
                          aggregation='median-timings-worst-error-and-completion-rates-v1')
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise SystemExit('A benchmark is already running')
        commit = version()
        env = dict(os.environ, APP_COMMIT=commit, METRICS_ENVIRONMENT='benchmark',
                   METRICS_UID=str(os.getuid()), METRICS_GID=str(os.getgid()))
        compose = ['docker', 'compose', '-p', 'sigma-benchmark', '-f', ROOT / 'docker-compose.yml', '-f', MONITORING / 'test-compose.yml']
        for name in ('performance-run.json','browser-run.json'):
            (OUT/name).unlink(missing_ok=True)
        try:
            # Только тестовые тома. История мониторинга и основной стенд не затрагиваются.
            command([*compose, 'down', '-v', '--remove-orphans'], env=env)
            command([*compose, 'up', '-d', '--build', '--wait', '--wait-timeout', '300'], env=env)
            if upload:
                post('/deployments', dict(id=str(uuid.uuid4()), commit=commit,
                     environment=os.environ.get('METRICS_ENVIRONMENT', 'local') + '-benchmark'))
            info = json.loads(output(['docker', 'info', '--format', '{{json .}}']))
            conditions.update(dict(vus=5, duration_seconds=30,
                              mocks_latency_ms=100, stage_delay_ms=0, retry_backoff_ms=1000, llm=False,
                              api_cpu=2, api_memory_mb=2048, docker_cpu=info['NCPU'], docker_memory=info['MemTotal'],
                              architecture=info['Architecture'], docker_version=info['ServerVersion'],
                              runner_class=('github-hosted' if os.environ.get('GITHUB_ACTIONS') else 'local') + ':' + platform.system(), k6='1.3.0',
                              runner_identity=os.environ.get('METRICS_RUNNER_CLASS') or
                                ('github-hosted:'+platform.processor() if os.environ.get('GITHUB_ACTIONS') else platform.node()),
                              harness=hashlib.sha256((ROOT/'tests/load/scenario.js').read_bytes()+(MONITORING/'test-compose.yml').read_bytes()+
                                                     (ROOT/'scripts/metrics/repeated.py').read_bytes()).hexdigest()))
            for name in ('k6.json', 'warmup.json', 'browser-results.json'):
                (OUT / name).unlink(missing_ok=True)
            def scrape():
                return subprocess.check_output([str(x) for x in [*compose,'exec','-T','api','curl','-fsS','http://localhost:9091/actuator/prometheus']], env=env, text=True)
            archive = OUT / 'benchmark-samples' / str(uuid.uuid4())
            archive.mkdir(parents=True)
            for repetition in range(1, repetitions+1):
                print(f'Benchmark repetition {repetition}/{repetitions}', flush=True)
                if repetition > 1:
                    command([*compose, 'down', '-v', '--remove-orphans'], env=env)
                    command([*compose, 'up', '-d', '--no-build', '--wait', '--wait-timeout', '300'], env=env)
                command([*compose, '--profile', 'load', 'run', '--rm', '-e', 'METRICS_WARMUP=1', 'k6'], env=env)
                warmup = json.loads((OUT / 'warmup.json').read_text())
                if warmup['metrics'].get('application_completed', {}).get('values', {}).get('rate') != 1:
                    raise ValueError('Full-scenario warmup failed')
                before = scrape()
                samples, scrape_errors = [], []
                stopped = threading.Event()
                def sample_resources():
                    while not stopped.wait(5):
                        try:
                            samples.append(scrape())
                        except subprocess.CalledProcessError:
                            scrape_errors.append('scrape failed')
                sampler = threading.Thread(target=sample_resources, daemon=True)
                sampler.start()
                try:
                    command([*compose, '--profile', 'load', 'run', '--rm', 'k6'], env=env)
                finally:
                    stopped.set(); sampler.join(timeout=15)
                summary = json.loads((OUT / 'k6.json').read_text())
                shutil.copyfile(OUT/'k6.json', archive/f'k6-{repetition}.json')
                values = runtime_measurements(before, scrape(), samples)
                for name, item in summary['metrics'].items():
                    for stat, value in item.get('values', {}).items():
                        if isinstance(value, (int, float)):
                            unit = ('samples' if stat in ('count', 'passes', 'fails') else
                                    'ratio' if item.get('type') == 'rate' else
                                    'ms' if item.get('contains') == 'time' else 'number')
                            values.append(measurement('load', name, stat, value, unit))
                good = all(summary['metrics'].get(key, {}).get('values', {}).get('rate') == 1
                           for key in ('application_completed', 'checks'))
                repeated_results.append(dict(index=repetition, status='ok' if good else 'failed',
                    captured_at=datetime.now(timezone.utc).isoformat(), measurements=values, scrape_errors=scrape_errors))
            values, details, status = aggregate(repeated_results, repetitions)
            details.update(resource_sample_seconds=5, host=platform.node())
            data = envelope('performance', values, conditions, details, status=status, commit=commit)
            data['methodology'] = 'sigma-benchmark-v2'
            data['environment'] = os.environ.get('METRICS_ENVIRONMENT', 'local') + '-benchmark'
            # Server-side resource / stage counters remain available even for this short-lived stack.
            with urllib.request.urlopen('http://localhost:18080/actuator/health', timeout=10) as response:
                response.read()
            persist(data, 'performance-run.json', upload)
            shutil.rmtree(OUT / 'browser-samples', ignore_errors=True)
            browser_env = dict(env, CLIENT_URL='http://localhost:13000', BANK_URL='http://localhost:13001', METRICS_COLLECT='1')
            chrome = Path('/Applications/Google Chrome.app/Contents/MacOS/Google Chrome').exists() or shutil.which('google-chrome') or shutil.which('google-chrome-stable')
            if not chrome and not browser_env.get('PLAYWRIGHT_CHANNEL'):
                browser_env['PLAYWRIGHT_CHANNEL'] = 'chromium'
                browser_env['PLAYWRIGHT_BROWSERS_PATH'] = str(OUT / 'browsers')
                command(['npx', '--no-install', 'playwright', 'install', 'chromium'], cwd=ROOT / 'tests/e2e', env=browser_env)
            browser_status = 'ok'
            try:
                command(['npx', '--no-install', 'playwright', 'test'], cwd=ROOT / 'tests/e2e', env=browser_env)
            except subprocess.CalledProcessError:
                browser_status = 'failed'
            browser_file = OUT / 'browser-results.json'
            if browser_file.exists():
                browser = json.loads(browser_file.read_text())
                if browser_status == 'ok' and (browser.get('details', {}).get('missingMaps', 0) or not browser.get('details', {}).get('files', 0)):
                    browser_status = 'partial'
                browser_conditions = {**conditions, 'scenario': 'browser-journey-v1', 'viewport': '1440x900',
                                      'browser': browser.get('browser'), 'repetitions': 5, 'vitals_report_all_changes': True}
                browser_harness = hashlib.sha256()
                for file in sorted((ROOT/'tests/e2e').glob('specs/*.ts')) + [ROOT/'tests/e2e/browser-metrics.ts', ROOT/'tests/e2e/metrics-teardown.mjs',ROOT/'tests/e2e/playwright.config.ts']:
                    browser_harness.update(file.read_bytes())
                browser_conditions['browser_harness'] = browser_harness.hexdigest()
                b = envelope('browser', browser['measurements'], browser_conditions, browser.get('details'), browser_status, commit)
                b['environment'] = data['environment']
                persist(b, 'browser-run.json', upload)
            else:
                b = envelope('browser', [], {**conditions, 'scenario': 'browser-journey-v1'},
                             {'error': 'browser run produced no measurements'}, 'failed', commit)
                b['environment'] = data['environment']
                persist(b, 'browser-run.json', upload)
            if browser_status != 'ok':
                print('Browser measurement failed; recorded without a deployment gate.', file=sys.stderr)
        except (subprocess.CalledProcessError, OSError, ValueError) as exc:
            values, details, _ = aggregate(repeated_results, repetitions)
            failed = envelope('performance', values, conditions,
                              {**details, 'error': str(exc)[:2000]}, 'failed', commit)
            failed['methodology'] = 'sigma-benchmark-v2'
            failed['environment'] = os.environ.get('METRICS_ENVIRONMENT','local')+'-benchmark'
            try:
                persist(failed,'performance-run.json',upload)
            except OSError:
                print('Failed result saved locally; history receiver unavailable.',file=sys.stderr)
            raise
        finally:
            command([*compose, 'down', '-v', '--remove-orphans'], env=env)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('action', choices=['up', 'down', 'credentials', 'package', 'import', 'benchmark', 'sync', 'version', 'deployment', 'telegram-setup'])
    parser.add_argument('files', nargs='*')
    parser.add_argument('--no-upload', action='store_true')
    parser.add_argument('--repetitions', type=int, default=3, help='Independent benchmark repetitions (3–10)')
    args = parser.parse_args()
    if args.action == 'up':
        # Поддерживается запуск панели до основного приложения.
        if subprocess.run(['docker', 'network', 'inspect', 'smart-credit_default'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode:
            command(['docker', 'network', 'create', '--label', 'com.docker.compose.project=smart-credit',
                     '--label', 'com.docker.compose.network=default', 'smart-credit_default'])
        monitor('up', '-d', '--build', '--wait', '--wait-timeout', '180')
        monitor('up', '-d', '--force-recreate', 'monitoring-watchdog')
        print('Grafana: http://localhost:3030 — credentials: make metrics-credentials')
        if not (OUT / 'telegram-bot-token').read_text().strip() or not (OUT / 'telegram-chat-id').read_text().strip():
            print('Telegram delivery is disabled. Run make metrics-telegram-setup after creating a bot and chat.')
    elif args.action == 'down':
        monitor('down')
    elif args.action == 'credentials':
        print('Login: developer\nPassword: ' + settings()['GRAFANA_PASSWORD'])
    elif args.action == 'telegram-setup':
        import getpass
        settings()
        token = getpass.getpass('Telegram bot token: ').strip()
        chat_id = input('Telegram chat ID: ').strip()
        if not token or not chat_id.lstrip('-').isdigit():
            raise SystemExit('A non-empty bot token and an integer chat ID are required.')
        for name, value in (('telegram-bot-token', token + '\n'), ('telegram-chat-id', chat_id + '\n')):
            secret_file = OUT / name
            secret_file.write_text(value)
            os.chmod(secret_file, 0o644)
        settings()
        monitor('up', '-d', '--force-recreate', 'alertmanager')
        print('Telegram receiver enabled. Trigger a short monitoring alert to verify the bot can post to this chat.')
    elif args.action == 'version':
        print(version())
    elif args.action == 'deployment':
        if (OUT / 'monitoring.env').exists():
            try:
                actual = output(['docker','compose','exec','-T','api','printenv','APP_COMMIT'])
                post('/deployments', dict(id=str(uuid.uuid4()), commit=actual,
                     environment=os.environ.get('METRICS_ENVIRONMENT', 'local')))
            except (OSError, subprocess.CalledProcessError):
                print('Monitoring is unavailable; deployment remains successful.', file=sys.stderr)
    elif args.action == 'package':
        package_code(not args.no_upload)
    elif args.action == 'benchmark':
        benchmark(not args.no_upload, args.repetitions)
    elif args.action == 'import':
        for pattern in args.files:
            p = Path(pattern)
            files = p.rglob('*-run.json') if p.is_dir() else [p]
            for file in files:
                post('/runs', json.loads(file.read_text()))
                print(f'Imported {file}')
    elif args.action == 'sync':
        if not shutil.which('gh'):
            raise SystemExit('Install/authenticate GitHub CLI, or download CI artifacts and use make metrics-import FILE=...')
        runs = json.loads(output(['gh', 'run', 'list', '--workflow', 'ci.yml', '--limit', '30', '--json', 'databaseId']))
        for run in runs:
            folder = OUT / 'ci' / str(run['databaseId'])
            if (folder / '.imported').exists():
                continue
            folder.mkdir(parents=True,exist_ok=True)
            result = None
            if not list(folder.rglob('*-run.json')):
                result = subprocess.run(['gh', 'run', 'download', str(run['databaseId']), '--pattern', 'metrics-*', '--dir', str(folder)], cwd=ROOT)
            files = list(folder.rglob('*-run.json'))
            if (result and result.returncode) or not files:
                shutil.rmtree(folder); continue
            for file in files:
                post('/runs', json.loads(file.read_text()))
            (folder / '.imported').touch()
            print(f'Imported CI run {run["databaseId"]}')


if __name__ == '__main__':
    main()
