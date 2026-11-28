from support import ROOT
import copy
import json
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from tests.config import load_config
from tests.load.host import command, complete_summary, docker_url, execute
from tests.load.run import worker_command


class LoadConfigTests(unittest.TestCase):
    def setUp(self):
        self.data = json.loads((ROOT / 'tests/config.json').read_text())

    def load(self, **changes):
        data = copy.deepcopy(self.data)
        data.update(changes)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'config.json'
            path.write_text(json.dumps(data))
            return load_config(path)

    def test_local_executes_local_worker(self):
        config = self.load()
        self.assertNotEqual(worker_command(config)[0], 'ssh')
        self.assertTrue(worker_command(config)[1].endswith('/tests/load/host.py'))

    def test_server_requires_an_explicit_ssh_target_and_never_falls_back(self):
        with self.assertRaisesRegex(ValueError, 'ssh_host'):
            self.load(environment='server')
        self.data['environments']['server']['ssh_host'] = 'team@bank-test.example.com'
        config = self.load(environment='server')
        cmd = worker_command(config)
        self.assertEqual(cmd[0], 'ssh')
        self.assertIn('team@bank-test.example.com', cmd)
        self.assertIn('Self-contained load worker', cmd[-1])
        self.assertNotIn('localhost', cmd[cmd.index('--') + 1])

    def test_invalid_config_is_rejected_before_running_any_process(self):
        for value in [0, -1, True, 5.5, '5']:
            self.data['load']['vus'] = value
            with self.subTest(value=value), self.assertRaises(ValueError):
                self.load()
        self.data['load']['vus'] = 5
        for host in ['-oProxyCommand=sh', 'user@host; echo secret', '']:
            self.data['environments']['server']['ssh_host'] = host
            with self.subTest(host=host), self.assertRaises(ValueError):
                self.load(environment='server')
        for url in ['ftp://host', 'http://user:password@host', 'http://host?token=secret']:
            self.data['environments']['local']['api_url'] = url
            with self.subTest(url=url), self.assertRaises(ValueError):
                self.load()

    def test_docker_reaches_the_selected_host_on_mac_and_linux(self):
        self.assertEqual(docker_url('http://127.0.0.1:8080', 'Darwin'), 'http://host.docker.internal:8080')
        self.assertEqual(docker_url('https://server.example.com', 'Darwin'), 'https://server.example.com')
        linux = command(Path('/tmp/load'), {'API_URL': 'http://127.0.0.1:8080'}, None, 'Linux')
        self.assertIn('host', linux)
        self.assertIn('API_URL=http://127.0.0.1:8080', linux)
        self.assertNotIn('--network', command(Path('/tmp/load'), {}, None, 'Darwin'))
        self.assertEqual(command(Path('/tmp/load'), {}, '/usr/bin/k6', 'Linux'), ['/usr/bin/k6', 'run', '/tmp/load/scenario.js'])

    def test_empty_and_interrupted_runs_are_not_green(self):
        self.assertFalse(complete_summary(None))
        self.assertFalse(complete_summary({'metrics': {}}))
        self.assertFalse(complete_summary({'metrics': {'applications_started': {'values': {'count': 3}},
                                                     'application_completed': {'values': {'passes': 2, 'fails': 0}}}}))
        self.assertTrue(complete_summary({'metrics': {'applications_started': {'values': {'count': 3}},
                                                    'application_completed': {'values': {'passes': 3, 'fails': 0}}}}))

    def test_worker_retains_failed_threshold_result_and_stops_repetitions(self):
        config = self.load()
        packet = {'config': config, 'files': {'scenario.js': '', 'contract.js': ''}}
        def fail(cmd, **kwargs):
            env = kwargs['env']
            Path(env['LOAD_SUMMARY_PATH']).write_text(json.dumps({'metrics': {
                'applications_started': {'values': {'count': 1}},
                'application_completed': {'values': {'passes': 0, 'fails': 1}}}}))
            return subprocess.CompletedProcess(cmd, 99, 'threshold failed', '')
        with patch('tests.load.host.shutil.which', return_value='/usr/bin/k6'), patch('tests.load.host.subprocess.run', side_effect=fail) as run:
            report = execute(packet)
        self.assertEqual(report['status'], 'failed')
        self.assertEqual(len(report['samples']), 1)
        self.assertIsNotNone(report['samples'][0]['summary'])
        self.assertEqual(run.call_count, 1)


if __name__ == '__main__':
    unittest.main()
