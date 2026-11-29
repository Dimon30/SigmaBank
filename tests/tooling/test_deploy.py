"""Проверки доставки без SSH, сборки образов и изменения рабочего стенда."""
from support import ROOT
import json
import io
from http.server import BaseHTTPRequestHandler, HTTPServer
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import threading
import unittest


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.home = Path(self.tmp.name).resolve()
        self.root = self.home / 'sigmabank'
        (self.root / 'shared').mkdir(parents=True)
        (self.root / 'shared/.env').write_text('PUBLIC_IP=192.0.2.40\nDB_PASSWORD=test\nJWT_SECRET=test-secret-at-least-32-bytes-long\n')
        self.previous_sha = 'b' * 40
        self.previous = self.root / 'releases' / f'{self.previous_sha}-123-1'
        self.previous.mkdir(parents=True)
        (self.root / 'current').symlink_to(self.previous)
        self.commit = 'a' * 40
        self.run_id = f'{os.getpid()}-1'
        self.archive = Path(f'/tmp/sigmabank-{self.run_id}.tar')
        self.addCleanup(self.archive.unlink, missing_ok=True)
        self.secrets_dir = Path(f'/tmp/sigmabank-{self.run_id}')
        self.secrets_dir.mkdir(exist_ok=True)
        self.addCleanup(shutil.rmtree, self.secrets_dir, ignore_errors=True)
        with tarfile.open(self.secrets_dir / 'monitoring-secrets.tar', 'w') as secrets:
            for name, value in {
                'telegram-bot-token': '123456:test-token',
                'telegram-chat-id': '-123456',
                'monitoring-heartbeat-curl.conf': 'url = "https://example.test/heartbeat"\n',
                'runtime.env': 'METRICS_ENVIRONMENT=production\nAPPLICATION_NETWORK=smart-credit_default\nPUBLIC_API_URL=http://api:8080/actuator/health/readiness\nPUBLIC_CLIENT_URL=http://client-web:8080/\nPUBLIC_BANK_URL=http://bank-web:8080/\n',
            }.items():
                data = value.encode()
                entry = tarfile.TarInfo(name)
                entry.size = len(data)
                secrets.addfile(entry, io.BytesIO(data))
        with tarfile.open(self.archive, 'w') as archive:
            archive.add(ROOT / 'deploy/compose.production.yml', arcname='deploy/compose.production.yml')
            archive.add(ROOT / 'monitoring/compose.yml', arcname='monitoring/compose.yml')
        self.bin = self.home / 'bin'
        self.bin.mkdir()
        self.log = self.home / 'commands.jsonl'
        self.env = {**os.environ, 'HOME': str(self.home), 'PATH': f'{self.bin}:{os.environ["PATH"]}',
                    'COMMAND_LOG': str(self.log)}
        self.executable('docker', '''#!/usr/bin/env python3
import json, os, sys
with open(os.environ['COMMAND_LOG'], 'a') as log:
    log.write(json.dumps(sys.argv[1:]) + '\\n')
if os.environ.get('REGISTRY_CHECK_FILE'):
    with open(os.environ['REGISTRY_CHECK_FILE'], 'w') as check:
        check.write(os.environ.get('KONTRAGENTPRO_API_KEY', ''))
if os.environ.get('FAIL_MONITORING') and 'sigma-metrics' in sys.argv and 'up' in sys.argv:
    sys.exit(43)
if '--force-recreate' in sys.argv and os.environ.get('FAIL_RECREATE'):
    sys.exit(44)
if 'port' in sys.argv:
    service, internal = sys.argv[-2:]
    port = os.environ.get(service.upper() + '_PORT', internal)
    print('127.0.0.1:' + port)
if os.environ.get('FAIL_COMMAND') in sys.argv[1:]:
    sys.exit(42)
if sys.argv[-2:] == ['printenv', 'PUBLIC_IP']:
    sys.stdin.read()  # compose exec также может присоединить stdin SSH.
    print('192.0.2.40')
# Compose --wait считает завершившийся одноразовый контейнер ошибкой.
if 'smart-credit' in sys.argv and 'up' in sys.argv and '--wait' in sys.argv and ('api' not in sys.argv or 'llm-init' in sys.argv):
    sys.exit(17)
# По умолчанию compose run забирает stdin, включая остаток SSH-скрипта bash -s.
if 'run' in sys.argv and '--interactive=false' not in sys.argv:
    sys.stdin.read()
''')
        self.executable('curl', '''#!/bin/sh
if [ "${FAIL_HEALTH:-}" = "1" ]; then exit 22; fi
for url in "$@"; do :; done
case "$url" in
    *:8448/*)
        if [ "${FAIL_DOCS_HEALTH:-}" = "1" ]; then exit 22; fi ;;
esac
case "$url" in
    */-/ready)
        if [ -n "${REAL_READY_CURL:-}" ]; then exec "$REAL_READY_CURL" "$@"; fi
        printf '%s' "${READY_CODE:-200}"
        exit 0 ;;
esac
printf '%s\\n' '{"schemaVersion":"1"}'
''')
        # На macOS нет util-linux. Реальная блокировка проверяется отдельно на Linux.
        if not shutil.which('flock'):
            self.executable('flock', '#!/bin/sh\nexit 0\n')

    def executable(self, name, content):
        path = self.bin / name
        path.write_text(content)
        path.chmod(0o755)

    def release(self, *args, **env):
        return subprocess.run(['bash', '-s', '--', self.commit, self.run_id, *args],
                              input=(ROOT / 'deploy/scripts/release.sh').read_text(),
                              env={**self.env, **env}, text=True, capture_output=True)

    def commands(self):
        return [json.loads(line) for line in self.log.read_text().splitlines()]

    def assert_compose_env_order(self):
        for command in self.commands():
            if 'sigma-metrics' in command:
                continue
            env_files = [Path(command[i + 1]) for i, arg in enumerate(command) if arg == '--env-file']
            self.assertEqual(env_files, [self.root / 'shared/public-ip.env', self.root / 'shared/.env'])

    def resolved_services(self):
        # Настоящий Compose получает те же аргументы, что в release.sh.
        command = self.commands()[0]
        env = os.environ.copy()
        env.pop('PUBLIC_IP', None)
        result = subprocess.run(['docker', *command[:-1], '--format', 'json'],
                                env=env, text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        return json.loads(result.stdout)['services']

    def test_release_saves_forwarded_ip_and_keeps_server_settings(self):
        server_env = self.root / 'shared/.env'
        before = server_env.read_bytes()
        result = self.release('198.51.100.11')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((self.root / 'shared/public-ip.env').read_text(), 'PUBLIC_IP=198.51.100.11\n')
        self.assertEqual(server_env.read_bytes(), before)
        self.assert_compose_env_order()

    def test_release_without_ip_reuses_saved_ip(self):
        public_env = self.root / 'shared/public-ip.env'
        public_env.write_text('PUBLIC_IP=198.51.100.12\n')
        server_env = self.root / 'shared/.env'
        server_env.write_text(server_env.read_text().split('\n', 1)[1])
        result = self.release()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(public_env.read_text(), 'PUBLIC_IP=198.51.100.12\n')
        self.assert_compose_env_order()

    def test_registry_secret_is_exported_to_compose_without_logging_value(self):
        key = b'test-registry-key'
        with tarfile.open(self.secrets_dir / 'monitoring-secrets.tar', 'a') as archive:
            entry = tarfile.TarInfo('kontragentpro-api-key')
            entry.size = len(key)
            archive.addfile(entry, io.BytesIO(key))
        check_file = self.home / 'registry-check'
        result = self.release(REGISTRY_CHECK_FILE=str(check_file))
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(check_file.read_text(), key.decode())
        self.assertNotIn(key.decode(), result.stdout + result.stderr)
        saved = self.root / 'shared/monitoring/kontragentpro-api-key'
        self.assertEqual(saved.stat().st_mode & 0o777, 0o600)

    def test_release_rejects_unsafe_ip_before_writing_or_running_docker(self):
        public_env = self.root / 'shared/public-ip.env'
        for previous in (None, 'PUBLIC_IP=198.51.100.12\n'):
            with self.subTest(previous=previous):
                if previous is not None:
                    public_env.write_text(previous)
                result = self.release('198.51.100.11;echo invalid')
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(self.log.exists())
                self.assertEqual(public_env.read_text() if public_env.exists() else None, previous)

    def test_healthy_release_is_promoted_after_build_and_start(self):
        result = self.release()
        self.assertEqual(result.returncode, 0, result.stderr)
        release = self.root / f'releases/{self.commit}-{self.run_id}'
        self.assertEqual((self.root / 'current').resolve(), release)
        commands = self.commands()
        self.assertEqual(commands[1][-1], 'build')
        self.assertIn('--no-build', commands[2])
        self.assertFalse(self.archive.exists())

    def test_release_builds_only_requested_application_images(self):
        result = self.release('', 'api', 'none', self.previous_sha)
        self.assertEqual(result.returncode, 0, result.stderr)
        commands = self.commands()
        app_build = next(command for command in commands if 'smart-credit' in command and 'build' in command)
        self.assertEqual(app_build[-1], 'api')
        self.assertFalse(any('build' in command and 'sigma-metrics' in command for command in commands))

    def test_docs_only_release_builds_and_starts_documentation(self):
        result = self.release('', 'docs', 'none', self.previous_sha)
        self.assertEqual(result.returncode, 0, result.stderr)
        commands = self.commands()
        build = next(cmd for cmd in commands if 'smart-credit' in cmd and 'build' in cmd)
        self.assertEqual(build[-1], 'docs')
        start = next(cmd for cmd in commands if 'smart-credit' in cmd and 'up' in cmd)
        self.assertIn('docs', start)

    def test_skipped_release_rebuilds_all_images_before_selective_update(self):
        result = self.release('', 'client-web,bank-web', 'none', 'c' * 40)
        self.assertEqual(result.returncode, 0, result.stderr)
        for project in ('smart-credit', 'sigma-metrics'):
            commands = [cmd for cmd in self.commands() if project in cmd]
            build = next(i for i, cmd in enumerate(commands) if cmd[-1] == 'build')
            start = next(i for i, cmd in enumerate(commands) if 'up' in cmd)
            self.assertLess(build, start)

    def test_release_rejects_unknown_build_target(self):
        result = self.release('', 'api;gateway', 'none', self.previous_sha)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Invalid image build target', result.stderr)
        self.assertFalse(any('up' in command for command in self.commands()))

    def test_monitoring_failure_does_not_promote_release(self):
        result = self.release(FAIL_MONITORING='1')
        self.assertEqual(result.returncode, 43)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertFalse(self.secrets_dir.exists())

    def test_monitoring_is_started_and_secrets_are_cleaned(self):
        result = self.release()
        self.assertEqual(result.returncode, 0, result.stderr)
        commands = self.commands()
        monitoring = [cmd for cmd in commands if 'sigma-metrics' in cmd]
        self.assertTrue(any('build' in cmd for cmd in monitoring))
        starts = [cmd[cmd.index('up'):] for cmd in monitoring if 'up' in cmd]
        self.assertEqual(len(starts), 2)
        self.assertIn('--no-build', starts[0])
        self.assertIn('--no-deps', starts[1])
        self.assertIn('--force-recreate', starts[1])
        self.assertEqual(starts[1][-2:], ['alertmanager', 'monitoring-watchdog'])
        for start in starts:
            self.assertIn('--wait', start)
            self.assertIn('--wait-timeout', start)
        self.assertTrue(any('document-backup' in cmd for cmd in commands))
        self.assertFalse(self.secrets_dir.exists())
        monitoring_env = (self.root / 'shared/monitoring.env').read_text()
        self.assertIn('PUBLIC_API_URL=https://192.0.2.40/api/v1/system/info', monitoring_env)
        self.assertIn('PUBLIC_CLIENT_URL=https://192.0.2.40/', monitoring_env)
        self.assertIn('PUBLIC_BANK_URL=https://192.0.2.40:8444/', monitoring_env)
        self.assertEqual((self.root / 'shared/monitoring.env').stat().st_mode & 0o777, 0o600)

    def test_monitoring_recreation_failure_leaves_previous_release(self):
        result = self.release(FAIL_RECREATE='1')
        self.assertEqual(result.returncode, 44)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertFalse(any('port' in cmd for cmd in self.commands()))

    def test_monitoring_redirect_is_not_ready(self):
        result = self.release(READY_CODE='302')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('prometheus readiness returned HTTP 302', result.stderr)
        self.assertEqual((self.root / 'current').resolve(), self.previous)

    @unittest.skipUnless(shutil.which('curl'), 'curl is not installed')
    def test_monitoring_retries_readiness_on_published_ports(self):
        # У каждого сервиса свой случайный порт. После перезапуска Alertmanager сначала даёт 503.
        def endpoint(responses):
            calls = []
            class Handler(BaseHTTPRequestHandler):
                def do_GET(self):
                    calls.append(self.path)
                    self.send_response(responses.pop(0))
                    self.end_headers()

                def log_message(self, *args):
                    pass

            server = HTTPServer(('127.0.0.1', 0), Handler)
            thread = threading.Thread(target=server.serve_forever)
            thread.start()
            self.addCleanup(server.server_close)
            self.addCleanup(thread.join)
            self.addCleanup(server.shutdown)
            return str(server.server_port), calls

        prometheus_port, prometheus_calls = endpoint([200])
        alertmanager_port, alertmanager_calls = endpoint([503, 200])
        result = self.release(REAL_READY_CURL=shutil.which('curl'),
                              PROMETHEUS_PORT=prometheus_port, ALERTMANAGER_PORT=alertmanager_port)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(prometheus_calls, ['/-/ready'])
        self.assertEqual(alertmanager_calls, ['/-/ready', '/-/ready'])

    def test_failed_build_does_not_update_containers_or_current(self):
        result = self.release(FAIL_COMMAND='build')
        self.assertEqual(result.returncode, 42)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertFalse(any('up' in cmd for cmd in self.commands()))
        self.assertIn('logs', self.commands()[-1])

    def test_failed_health_check_does_not_promote_release(self):
        result = self.release(FAIL_HEALTH='1')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertIn('ps', self.commands()[-2])
        self.assertIn('logs', self.commands()[-1])

    def test_failed_documentation_check_does_not_promote_release(self):
        result = self.release(FAIL_DOCS_HEALTH='1')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertFalse(any('sigma-metrics' in cmd for cmd in self.commands()))

    def test_failed_model_initialization_does_not_promote_release(self):
        result = self.release(FAIL_COMMAND='run')
        self.assertEqual(result.returncode, 42)
        self.assertEqual((self.root / 'current').resolve(), self.previous)
        self.assertIn('logs', self.commands()[-1])

    @unittest.skipUnless(shutil.which('docker'), 'Docker Compose CLI is not installed')
    def test_release_command_resolves_real_build_contexts_inside_release(self):
        result = self.release()
        self.assertEqual(result.returncode, 0, result.stderr)
        services = self.resolved_services()
        release = (self.root / 'current').resolve()
        for service, directory in [('api', 'backend'), ('integration-mocks', 'backend'),
                                   ('client-web', 'frontend'), ('bank-web', 'frontend'),
                                   ('gateway', 'deploy/https/gateway'), ('docs', '.')]:
            self.assertEqual(Path(services[service]['build']['context']), release / directory)
        self.assertEqual({name for name, service in services.items() if service.get('ports')}, {'gateway'})
        self.assertEqual({int(p['published']) for p in services['gateway']['ports']}, {80, 443, 8444, 8445, 8446, 8447, 8448})
        self.assertTrue(set(services['api']['networks']) & set(services['postgres']['networks']))
        self.assertTrue(set(services['api']['networks']) & set(services['integration-mocks']['networks']))
        self.assertTrue(set(services['gateway']['networks']).isdisjoint(services['postgres']['networks']))
        self.assertTrue(set(services['certbot']['networks']).isdisjoint(services['postgres']['networks']))

    @unittest.skipUnless(shutil.which('docker'), 'Docker Compose CLI is not installed')
    def test_real_compose_uses_saved_ip_unless_server_specifies_one(self):
        result = self.release('198.51.100.11')
        self.assertEqual(result.returncode, 0, result.stderr)
        server_env = self.root / 'shared/.env'
        for expected in ('192.0.2.40', '198.51.100.11'):
            with self.subTest(expected=expected):
                services = self.resolved_services()
                for service in ('gateway', 'certbot'):
                    self.assertEqual(services[service]['environment']['PUBLIC_IP'], expected)
            server_env.write_text(server_env.read_text().replace('PUBLIC_IP=192.0.2.40\n', ''))


if __name__ == '__main__':
    unittest.main()
