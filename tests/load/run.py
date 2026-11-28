#!/usr/bin/env python3
"""Dispatch k6 on the configured machine; retain reports even when thresholds fail."""
import argparse
import hashlib
import json
import os
import shlex
import subprocess
import sys
import uuid
from collections import defaultdict
from statistics import median
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))
from tests.config import DEFAULT_CONFIG, load_config


def worker_command(config):
    worker = ROOT / 'tests/load/host.py'
    if config['environment'] == 'local':
        return [sys.executable, str(worker)]
    # Upload the exact worker code with the command; scenario and config arrive via stdin.
    # Nothing is executed from a potentially outdated remote checkout.
    remote = shlex.join(['python3', '-c', worker.read_text()])
    return ['ssh', '-T', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10', '-o', 'ServerAliveInterval=15', '-o', 'ServerAliveCountMax=3', '--', config['target']['ssh_host'], remote]


def publish(config, report, directory, upload):
    sys.path.insert(0, str(ROOT / 'scripts/metrics'))
    from manage import envelope, measurement, persist, version
    measured = [sample for sample in report['samples'] if not sample['warmup'] and sample['summary']]
    values = []
    groups = defaultdict(list)
    for index, sample in enumerate(measured, 1):
        (directory / f'k6-{index}.json').write_text(json.dumps(sample['summary'], indent=2))
        for name, item in sample['summary']['metrics'].items():
            for stat, value in item.get('values', {}).items():
                if isinstance(value, (int, float)):
                    unit = 'ratio' if item.get('type') == 'rate' else 'ms' if item.get('contains') == 'time' else 'number'
                    groups[(name, stat, unit)].append(value)
    for (name, stat, unit), samples in groups.items():
        if len(samples) != config['load']['repetitions']:
            continue
        reducer = min if stat == 'rate' and name in ('application_completed', 'checks') else max if stat == 'rate' else median
        values.append(measurement('load', name, stat, reducer(samples), unit))
    scenario = b''.join((ROOT / 'tests/load' / name).read_bytes() for name in ('scenario.js', 'contract.js', 'host.py'))
    conditions = {'scenario': 'coffee-approval-configured-v1', 'load': config['load'],
                  'target': config['target']['api_url'], 'execution_host': report.get('execution_host'),
                  'execution_system': report.get('execution_system'), 'engine': report.get('engine'),
                  'harness': hashlib.sha256(scenario).hexdigest(), 'aggregation': 'median-timings-worst-rates', 'reset': 'existing-test-environment'}
    result = envelope('performance', values, conditions, report, report['status'], version())
    result['methodology'] = 'sigma-configured-load-v1'
    result['environment'] = config['environment'] + '-load'
    result['id'] = directory.name
    persist(result, 'load-run.json', upload)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, default=DEFAULT_CONFIG)
    parser.add_argument('--environment', choices=['local', 'server'])
    parser.add_argument('--no-upload', action='store_true')
    parser.add_argument('--dry-run', action='store_true')
    args = parser.parse_args()
    try:
        config = load_config(args.config, args.environment)
    except (ValueError, KeyError, OSError) as error:
        parser.error(str(error))
    if args.dry_run:
        print(json.dumps({'environment': config['environment'], 'execution': 'SSH' if config['environment'] == 'server' else 'local',
                          'target': config['target']['api_url'], 'load': config['load']}, indent=2))
        return 0
    out = ROOT / '.metrics/load' / str(uuid.uuid4())
    out.mkdir(parents=True)
    packet = {'config': config, 'files': {name: (ROOT / 'tests/load' / name).read_text() for name in ('scenario.js', 'contract.js')}}
    try:
        process = subprocess.run(worker_command(config), input=json.dumps(packet), capture_output=True, text=True)
        try:
            report = json.loads(process.stdout)
        except ValueError:
            report = {'status': 'failed', 'samples': [], 'error': process.stderr[-3000:] or 'Load worker returned no report'}
        if process.returncode:
            report['status'] = 'failed'
    except OSError as error:
        report = {'status': 'failed', 'samples': [], 'error': str(error)}
    (out / 'report.json').write_text(json.dumps(report, indent=2))
    print(f"Load: {report['status']}; execution={report.get('execution_host', config['environment'])}; report={out / 'report.json'}")
    if report.get('error'):
        print(report['error'], file=sys.stderr)
    try:
        publish(config, report, out, not args.no_upload)
    except (OSError, subprocess.CalledProcessError) as error:
        print(f'History unavailable; report remains on disk: {error}', file=sys.stderr)
    return 0 if report['status'] == 'ok' else 1


if __name__ == '__main__':
    raise SystemExit(main())
