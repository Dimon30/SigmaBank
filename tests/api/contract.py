"""Validate actual JSON responses against the running OpenAPI 3.1 document."""
import json
import re
import urllib.request
from pathlib import Path
from urllib.parse import urlsplit
from jsonschema import Draft202012Validator, FormatChecker

ROOT = Path(__file__).resolve().parents[2]
# GlobalExceptionHandler / source error envelope is shared even where Springdoc omits it.
ERROR_SCHEMA = {'type': 'object', 'required': ['code', 'message'], 'properties': {
    'code': {'type': 'string'}, 'message': {'type': 'string'}, 'details': {}}}


class Contracts:
    def __init__(self, roots):
        self.specs = {}
        self.observed = set()
        for root in roots:
            with urllib.request.urlopen(root.rstrip('/') + '/v3/api-docs', timeout=30) as response:
                self.specs[urlsplit(root).netloc] = json.load(response)

    def validate(self, method, url, status, content_type, body):
        spec = self.specs.get(urlsplit(url).netloc)
        if not spec:
            raise AssertionError('Response origin has no loaded OpenAPI specification')
        path = urlsplit(url).path
        matched = next((template for template in spec['paths'] if re.fullmatch(
            re.sub(r'\\\{[^}]+\\\}', r'[^/]+', re.escape(template)), path)), None)
        if not matched or method.lower() not in spec['paths'][matched]:
            raise AssertionError(f'Undocumented operation: {method} {path}')
        operation = spec['paths'][matched][method.lower()]
        responses = operation['responses']
        response = responses.get(str(status), responses.get('default'))
        if response is None and status >= 400:
            response = {'content': {'application/json': {'schema': ERROR_SCHEMA}}}
        if response is None:
            raise AssertionError(f'Undocumented status: {method} {matched} {status}')
        self.observed.add((method.upper(), matched, status))
        content = response.get('content', {})
        if not body:
            if status != 204 and content:
                raise AssertionError(f'Empty response: {method} {matched}')
            return
        if 'json' not in content_type:
            if any('json' in media for media in content) and not any(media in content_type for media in content if 'json' not in media):
                raise AssertionError(f'Expected JSON: {method} {matched}')
            return
        media = next((value for key, value in content.items() if 'json' in key or key == '*/*'), None)
        if not media or 'schema' not in media:
            raise AssertionError(f'Missing response schema: {method} {matched} {status}')
        schema = {**media['schema'], 'components': spec.get('components', {})}
        errors = list(Draft202012Validator(schema, format_checker=FormatChecker()).iter_errors(json.loads(body)))
        if errors:
            error = errors[0]
            pointer = '/'.join(str(part) for part in error.absolute_path)
            raise AssertionError(f'{method} {matched} {status}: /{pointer}: {error.validator} contract violated')

    def save(self, file=ROOT / '.metrics/tests/api-contract.json'):
        file.parent.mkdir(parents=True, exist_ok=True)
        documented = {(origin, verb.upper(), path) for origin, spec in self.specs.items() for path, operations in spec['paths'].items()
                      for verb in operations if verb in ('get', 'post', 'put', 'patch', 'delete')}
        file.write_text(json.dumps({'documented_operations': len(documented),
            'tested_operations': len({(method, path) for method, path, _ in self.observed}),
            'responses': [dict(method=method, path=path, status=status) for method, path, status in sorted(self.observed)]}, indent=2))
