#!/usr/bin/env python3
"""Measure an existing CI command without changing its exit status."""
import json
from pathlib import Path
import subprocess
import sys
import time
from datetime import datetime, timezone

if __name__ == '__main__':
    label, separator, *command = sys.argv[1:]
    if separator != '--' or not command or not label.replace('-', '').isalnum():
        raise SystemExit('Usage: timed.py label -- command [arguments]')
    started = time.monotonic()
    try:
        status = subprocess.run(command).returncode
    except OSError:
        status = 127
    folder = Path(__file__).resolve().parents[2] / '.metrics/timings'
    folder.mkdir(parents=True, exist_ok=True)
    (folder / (label + '.json')).write_text(json.dumps(dict(
        stage=label, duration_seconds=time.monotonic()-started, exit_code=status,
        captured_at=datetime.now(timezone.utc).isoformat())))
    raise SystemExit(status)
