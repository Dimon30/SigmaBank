#!/usr/bin/env python3
"""Checks split deployment via its public API. Creates only synthetic demo applications."""
import argparse
import json
import time
import uuid
from demo_scenarios import request, run_documents, SCENARIOS, submit, wait


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--api', default='http://localhost:8080')
    args = parser.parse_args()
    api = args.api.rstrip('/')
    token, app_id = submit(api, SCENARIOS[0])
    app, elapsed = wait(api, token, app_id)
    assert app['status'] in {'APPROVED', 'COUNTER_OFFER'}, app['status']
    request(api, 'POST', f'/client/applications/{app_id}/offer/accept', token,
            headers={'Idempotency-Key': str(uuid.uuid4())})
    key = str(uuid.uuid4())
    request(api, 'POST', f'/client/applications/{app_id}/sign', token,
            {'password': 'demo1234'}, {'Idempotency-Key': key})
    deadline = time.monotonic() + 120
    while time.monotonic() < deadline:
        app = request(api, 'GET', f'/client/applications/{app_id}', token)
        if app['status'] == 'ISSUED':
            break
        time.sleep(1)
    assert app['status'] == 'ISSUED', app['status']
    contract = app['contract']
    request(api, 'POST', f'/client/applications/{app_id}/sign', token,
            {'password': 'demo1234'}, {'Idempotency-Key': key})
    repeated = request(api, 'GET', f'/client/applications/{app_id}', token)
    assert repeated['contract'] == contract, 'Contract changed on replay'
    ok, note = run_documents(api)
    assert ok, note
    print(json.dumps({'credit_flow': 'passed', 'signing_replay': 'passed',
                      'async_document_flow': 'passed', 'application_id': app_id,
                      'automatic_decision_seconds': elapsed}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
