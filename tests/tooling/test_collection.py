from support import ROOT
import json
import re
import sys
import unittest
from email import policy
from email.parser import BytesParser

sys.path.insert(0, str(ROOT / 'tests/api'))
import build_collection
import check_collection


class CollectionTests(unittest.TestCase):
    def test_committed_collection_matches_generator(self):
        committed = json.loads((ROOT / 'docs/api/SigmaBank.postman_collection.json').read_text())
        self.assertEqual(build_collection.collection, committed)

    def test_registration_multipart_matches_required_controller_parts(self):
        item = next(item for folder in build_collection.collection['item'] for item in folder['item']
                    if item['request']['url']['raw'] == '{{baseUrl}}/auth/register')
        request = item['request']
        self.assertEqual(request['body']['mode'], 'formdata')
        self.assertFalse(any(header['key'].lower() == 'content-type' for header in request['header']))
        body, content_type = check_collection.multipart(request['body']['formdata'])
        message = BytesParser(policy=policy.default).parsebytes(
            f'Content-Type: {content_type}\r\nMIME-Version: 1.0\r\n\r\n'.encode() + body)
        parts = {part.get_param('name', header='Content-Disposition'): part for part in message.iter_parts()}
        controller = (ROOT / 'backend/api/src/main/kotlin/ru/smartcredit/api/auth/RegistrationController.kt').read_text()
        self.assertEqual(set(parts), set(re.findall(r'@RequestPart\("([^"]+)"\)', controller)))
        self.assertEqual(parts['request'].get_content_type(), 'application/json')
        payload = json.loads(parts['request'].get_payload(decode=True))
        self.assertTrue(payload['personalDataConsent'])
        self.assertTrue(payload['authorityConfirmed'])
        files = [part for part in parts.values() if part.get_filename()]
        self.assertEqual(len(files), 1)
        self.assertEqual(files[0].get_content_type(), 'image/png')
        self.assertEqual(files[0].get_payload(decode=True), (ROOT / 'tests/api/fixtures/passport-sample.png').read_bytes())
