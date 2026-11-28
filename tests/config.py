"""Одна конфигурация адресов для API, браузеров и места запуска нагрузки."""
import json
import re
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_CONFIG = ROOT / 'tests/config.json'


def load_config(path=DEFAULT_CONFIG, environment=None):
    data = json.loads(Path(path).read_text())
    name = environment or data['environment']
    if name not in ('local', 'server'):
        raise ValueError('environment must be local or server')
    target = dict(data['environments'][name])
    for key in ('api_url', 'client_url', 'bank_url', 'mocks_url'):
        url = urlsplit(target[key])
        if url.scheme not in ('http', 'https') or not url.hostname or url.username or url.password or url.query or url.fragment:
            raise ValueError(f'Invalid {key}')
        target[key] = target[key].rstrip('/')
    if name == 'server' and not re.fullmatch(r'[A-Za-z0-9_][A-Za-z0-9_.@-]*', target.get('ssh_host', '')):
        raise ValueError('Set environments.server.ssh_host; server mode never falls back to local')
    load = dict(data['load'])
    for key, maximum in [('vus', None), ('repetitions', 10), ('warmup_iterations', 100)]:
        value = load[key]
        if type(value) is not int or (value < 1 or (maximum is not None and value > maximum)):
            raise ValueError(f'Invalid {key}')
    for key in ('duration', 'graceful_stop'):
        if not re.fullmatch(r'[1-9][0-9]*[sm]', load[key]):
            raise ValueError(f'Invalid {key}')
    for key in ('poll_interval_seconds', 'decision_timeout_seconds', 'request_timeout_seconds', 'http_p95_ms', 'decision_p95_ms'):
        value = load[key]
        if type(value) not in (int, float) or not 0 < value <= 3600000:
            raise ValueError(f'Invalid {key}')
    for key in ('max_error_rate', 'min_completion_rate'):
        if type(load[key]) not in (int, float) or not 0 <= load[key] <= 1:
            raise ValueError(f'Invalid {key}')
    return {'environment': name, 'target': target, 'load': load}


def target_env(config):
    return {key.upper(): value for key, value in config['target'].items() if key.endswith('_url')}
