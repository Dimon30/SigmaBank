"""Run inside history container: python - < tests/monitoring/test_history.py."""
import copy
import json
import os
import unittest
import uuid
from datetime import datetime, timezone
from urllib.request import Request, urlopen
from server import connect, save_run, validate_run, fingerprint


class HistoryTests(unittest.TestCase):
    def setUp(self):
        self.data = dict(id=str(uuid.uuid4()), commit='history-integration-test', branch='test', kind='code',
                         environment='test', methodology='test-v1', conditions={'a': 1, 'b': 2},
                         captured_at='2020-01-01T12:00:00+00:00', status='ok', measurements=[
                             dict(component='test',entity='test',metric='test',value=2,unit='number')])

    def tearDown(self):
        with connect() as conn:
            conn.execute('DELETE FROM details WHERE run_id=%s',(self.data['id'],))
            conn.execute('DELETE FROM measurements WHERE run_id=%s',(self.data['id'],))
            conn.execute('DELETE FROM runs WHERE id=%s',(self.data['id'],))

    def test_retries_are_immutable_and_measurement_timestamp_survives_import(self):
        save_run(self.data)
        self.data['measurements'][0]['value']=99
        save_run(self.data)
        with connect() as conn:
            value=conn.execute('SELECT value FROM measurements WHERE run_id=%s',(self.data['id'],)).fetchone()[0]
            at=conn.execute('SELECT captured_at FROM runs WHERE id=%s',(self.data['id'],)).fetchone()[0]
        self.assertEqual(value,2)
        self.assertEqual(at,datetime(2020,1,1,12,tzinfo=timezone.utc))

    def test_invalid_measurements_are_rejected_before_any_write(self):
        for invalid in [float('nan'),float('inf'),True]:
            data=copy.deepcopy(self.data);data['measurements'][0]['value']=invalid
            with self.assertRaises(ValueError):save_run(data)
        with connect() as conn:
            self.assertEqual(conn.execute('SELECT count(*) FROM runs WHERE id=%s',(self.data['id'],)).fetchone()[0],0)

    def test_duplicate_keys_are_not_silently_overwritten(self):
        self.data['measurements']*=2
        with self.assertRaises(ValueError):validate_run(self.data)

    def test_quoted_labels_round_trip_through_runs_measurements_and_details(self):
        label = "O'Brien — 50%_готово; этап 2"
        self.data.update(branch=label, conditions={"этап": label}, details={"заметка": label})
        self.data["measurements"][0]["entity"] = label
        save_run(self.data)
        with connect() as conn:
            rows = conn.execute("""
                SELECT r.branch, r.conditions, m.entity, d.payload
                FROM runs r JOIN measurements m ON m.run_id = r.id JOIN details d ON d.run_id = r.id
                WHERE r.id = %s
            """, (self.data["id"],)).fetchall()
        self.assertEqual(rows, [(label, {"этап": label}, label, {"заметка": label})])

    def test_deployment_endpoint_preserves_quoted_commit_and_environment(self):
        record = {"id": self.data["id"], "commit": "team's-build", "environment": "50%_готово; O'Brien"}
        request = Request("http://127.0.0.1:8080/deployments", data=json.dumps(record).encode(),
                          headers={"Authorization": "Bearer " + os.environ["INGEST_TOKEN"],
                                   "Content-Type": "application/json"})
        try:
            with urlopen(request, timeout=5) as response:
                self.assertEqual(response.status, 201)
            with connect() as conn:
                rows = conn.execute("SELECT commit_id, environment FROM deployments WHERE id = %s",
                                    (record["id"],)).fetchall()
            self.assertEqual(rows, [(record["commit"], record["environment"])])
        finally:
            with connect() as conn:
                conn.execute("DELETE FROM deployments WHERE id = %s", (record["id"],))

    def test_fingerprint_is_order_independent_but_detects_different_load(self):
        self.assertEqual(fingerprint({'a':1,'b':2}),fingerprint({'b':2,'a':1}))
        self.assertNotEqual(fingerprint({'vus':5}),fingerprint({'vus':10}))


if __name__=='__main__':unittest.main()
