"""Проверки доставки без SSH, сборки образов и изменения рабочего стенда."""
from support import ROOT
import json
import os
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import unittest


class ReleaseTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.home = Path(self.tmp.name).resolve()
        self.root = self.home / 'sigmabank'
        (self.root / 'shared').mkdir(parents=True)
        (self.root / 'shared/.env').write_text('PUBLIC_IP=192.0.2.40\nDB_PASSWORD=test\nJWT_SECRET=test-secret-at-least-32-bytes-long\n')
        self.previous = self.root / 'previous'
        self.previous.mkdir()
        (self.root / 'current').symlink_to(self.previous)
        self.commit = 'a' * 40
        self.run_id = f'{os.getpid()}-1'
        self.archive = Path(f'/tmp/sigmabank-{self.run_id}.tar')
        self.addCleanup(self.archive.unlink, missing_ok=True)
        with tarfile.open(self.archive, 'w') as archive:
            archive.add(ROOT / 'deploy/compose.production.yml', arcname='deploy/compose.production.yml')
        self.bin = self.home / 'bin'
        self.bin.mkdir()
        self.log = self.home / 'commands.jsonl'
        self.env = {**os.environ, 'HOME': str(self.home), 'PATH': f'{self.bin}:{os.environ["PATH"]}',
                    'COMMAND_LOG': str(self.log)}
        self.executable('docker', '''#!/usr/bin/env python3
import json, os, sys
with open(os.environ['COMMAND_LOG'], 'a') as log:
    log.write(json.dumps(sys.argv[1:]) + '\\n')
if os.environ.get('FAIL_COMMAND') in sys.argv[1:]:
    sys.exit(42)
if sys.argv[-2:] == ['printenv', 'PUBLIC_IP']:
    sys.stdin.read()  # compose exec также может присоединить stdin SSH.
    print('192.0.2.40')
# Compose --wait считает завершившийся одноразовый контейнер ошибкой.
if 'up' in sys.argv and '--wait' in sys.argv and ('api' not in sys.argv or 'llm-init' in sys.argv):
    sys.exit(17)
# По умолчанию compose run забирает stdin, включая остаток SSH-скрипта bash -s.
if 'run' in sys.argv and '--interactive=false' not in sys.argv:
    sys.stdin.read()
''')
        self.executable('curl', '''#!/bin/sh
if [ "${FAIL_HEALTH:-}" = "1" ]; then exit 22; fi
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
                                   ('gateway', 'deploy/https/gateway')]:
            self.assertEqual(Path(services[service]['build']['context']), release / directory)
        self.assertEqual({name for name, service in services.items() if service.get('ports')}, {'gateway'})
        self.assertEqual({int(p['published']) for p in services['gateway']['ports']}, {80, 443, 8444, 8445, 8446})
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
