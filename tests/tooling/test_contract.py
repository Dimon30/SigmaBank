from support import ROOT
import sys
sys.path.insert(0, str(ROOT / 'tests/api'))
import json
import unittest
from contract import Contracts


class ContractTests(unittest.TestCase):
    def setUp(self):
        self.contracts = Contracts.__new__(Contracts)
        self.contracts.observed = set()
        self.contracts.specs = {'api.test': {'paths': {'/api/v1/items/{id}': {'get': {'responses': {'200': {'content': {
            'application/json': {'schema': {'$ref': '#/components/schemas/Item'}}}}}}}}, 'components': {'schemas': {
                'Item': {'type': 'object', 'required': ['id', 'amount'], 'properties': {
                    'id': {'type': 'string', 'format': 'uuid'}, 'amount': {'type': 'number', 'minimum': 0},
                    'status': {'enum': ['DRAFT', 'APPROVED']}}}}}}}
        self.body = {'id': '34ed2653-a7ca-4ed8-8a62-c6681d2c9fb4', 'amount': 20, 'status': 'DRAFT'}

    def check(self, body):
        self.contracts.validate('GET', 'https://api.test/api/v1/items/34ed2653-a7ca-4ed8-8a62-c6681d2c9fb4', 200, 'application/json', json.dumps(body).encode())

    def test_valid_reference_and_path_parameters_are_checked(self):
        self.check(self.body)
        self.assertIn(('GET', '/api/v1/items/{id}', 200), self.contracts.observed)

    def test_missing_fields_wrong_types_negative_amount_and_bad_uuid_are_rejected(self):
        for body in [{'id': self.body['id']}, {**self.body, 'amount': '20'}, {**self.body, 'amount': -1},
                     {**self.body, 'id': 'bad'}, {**self.body, 'status': 'BROKEN'}]:
            with self.subTest(body=body), self.assertRaises(AssertionError):
                self.check(body)

    def test_unknown_operation_wrong_content_type_and_empty_json_fail(self):
        for method, url, content_type, payload in [('POST', 'https://api.test/api/v1/items/id', 'application/json', b'{}'),
            ('GET', 'https://api.test/unknown', 'application/json', b'{}'),
            ('GET', 'https://api.test/api/v1/items/id', 'text/html', b'<html>'),
            ('GET', 'https://api.test/api/v1/items/id', 'application/json', b'')]:
            with self.subTest(method=method, url=url), self.assertRaises(AssertionError):
                self.contracts.validate(method, url, 200, content_type, payload)

    def test_undocumented_error_status_still_enforces_common_error_envelope(self):
        url = 'https://api.test/api/v1/items/id'
        self.contracts.validate('GET', url, 409, 'application/json', b'{"code":"CONFLICT","message":"Retry","details":null}')
        with self.assertRaises(AssertionError):
            self.contracts.validate('GET', url, 409, 'application/json', b'{"error":"internal stack trace"}')
