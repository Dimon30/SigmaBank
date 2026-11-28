#!/usr/bin/env python3
"""Self-contained load worker. Received over SSH stdin in server mode."""
import json
import os
import platform
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from urllib.parse import urlsplit, urlunsplit

IMAGE = 'grafana/k6:1.3.0'


def docker_url(url, system):
    parsed = urlsplit(url)
    if system == 'Darwin' and parsed.hostname in ('localhost', '127.0.0.1', '::1'):
        parsed = parsed._replace(netloc='host.docker.internal' + (f':{parsed.port}' if parsed.port else ''))
    return urlunsplit(parsed)


def command(directory, env, native, system):
    if native:
        return [native, 'run', str(directory / 'scenario.js')]
    args = ['docker', 'run', '--rm', '--user', f'{os.getuid()}:{os.getgid()}', '-v', f'{directory}:/work', '-w', '/work']
    if system == 'Linux':
        args += ['--network', 'host']
    for name, value in sorted(env.items()):
        args += ['-e', f'{name}={value}']
    return [*args, IMAGE, 'run', '/work/scenario.js']


def duration_seconds(value):
    return int(value[:-1]) * (60 if value.endswith('m') else 1)


def complete_summary(summary):
    if not summary:
        return False
    metrics = summary.get('metrics', {})
    started = metrics.get('applications_started', {}).get('values', {}).get('count', 0)
    finished = metrics.get('application_completed', {}).get('values', {})
    return started > 0 and started == finished.get('passes', 0) + finished.get('fails', 0)


def execute(packet):
    config = packet['config']
    settings = config['load']
    native = shutil.which('k6')
    if not native and not shutil.which('docker'):
        raise RuntimeError('Install k6 or Docker on the selected execution machine')
    system = platform.system()
    env = {f'LOAD_{key.upper()}': str(value) for key, value in settings.items()}
    env['API_URL'] = config['target']['api_url'] if native else docker_url(config['target']['api_url'], system)
    report = {'execution_host': platform.node(), 'execution_system': system, 'engine': 'native' if native else IMAGE,
              'environment': config['environment'], 'samples': [], 'status': 'ok'}
    with tempfile.TemporaryDirectory(prefix='sigma-load-') as temporary:
        directory = Path(temporary)
        for name in ('scenario.js', 'contract.js'):
            (directory / name).write_text(packet['files'][name])
        stages = [('warmup', True)] + [(f'measured-{i + 1}', False) for i in range(settings['repetitions'])]
        for name, warmup in stages:
            result_file = directory / f'{name}.json'
            run_env = {**env, 'METRICS_WARMUP': '1' if warmup else '0',
                       'LOAD_SUMMARY_PATH': str(result_file) if native else f'/work/{name}.json'}
            timeout = 660 if warmup else duration_seconds(settings['duration']) + duration_seconds(settings['graceful_stop']) + 120
            result = subprocess.run(command(directory, run_env, native, system), env={**os.environ, **run_env},
                                    text=True, capture_output=True, timeout=timeout)
            summary = json.loads(result_file.read_text()) if result_file.exists() else None
            valid = complete_summary(summary)
            sample = {'name': name, 'warmup': warmup, 'exit_code': result.returncode if valid else 1, 'summary': summary,
                      'diagnostic': (result.stdout + result.stderr)[-6000:] if result.returncode or not valid else ''}
            report['samples'].append(sample)
            if result.returncode or not valid:
                report['status'] = 'failed'
                break
    return report


def main():
    try:
        result = execute(json.load(sys.stdin))
    except Exception as error:
        result = {'status': 'failed', 'execution_host': platform.node(), 'samples': [], 'error': str(error)}
    print(json.dumps(result))
    return 0 if result['status'] == 'ok' else 1


if __name__ == '__main__':
    raise SystemExit(main())
