"""Maintain the single IP certificate used by both public HTTPS entrances."""

import hashlib
import ipaddress
import os
from pathlib import Path
import signal
import subprocess
import sys
from threading import Event
import time
from urllib.parse import urlsplit


PRODUCTION_CA = "https://acme-v02.api.letsencrypt.org/directory"
CHECK_INTERVAL = 6 * 60 * 60
FIRST_RETRY = 5 * 60
MAX_RETRY = 60 * 60


def certificate_request():
    address = ipaddress.ip_address(os.environ.get("PUBLIC_IP", ""))
    directory = os.environ.get("ACME_DIRECTORY") or PRODUCTION_CA
    url = urlsplit(directory)
    if url.scheme != "https" or not url.hostname or url.username or url.password:
        raise ValueError("ACME_DIRECTORY must be an HTTPS directory URL without credentials")
    if getattr(address, "scope_id", None) or address.is_multicast or address.is_unspecified:
        raise ValueError("PUBLIC_IP must be a single unicast IPv4 or IPv6 address")
    if url.hostname.rstrip(".").endswith(".letsencrypt.org") and not address.is_global:
        raise ValueError("Let's Encrypt requires a globally reachable PUBLIC_IP")

    return [
        "certbot", "certonly", "--non-interactive", "--agree-tos",
        "--register-unsafely-without-email", "--server", directory,
        "--cert-name", "sigmabank-ip", "--ip-address", str(address),
        "--webroot", "--webroot-path", "/var/www/acme",
        "--preferred-challenges", "http-01", "--required-profile", "shortlived",
        "--keep-until-expiring", "--renew-with-new-domains",
    ]


def maintain(command):
    # Keep the retry window across releases that restart the container on an invalid challenge.
    # Changes to the IP or directory get a fresh first attempt.
    request_id = hashlib.sha256("\0".join(command).encode()).hexdigest()[:16]
    retry_file = Path("/etc/letsencrypt") / f".sigma-retry-{request_id}"
    delay = 0
    wait = 0
    if retry_file.exists():
        delay = min(int(retry_file.read_text()), MAX_RETRY)
        retry_at = retry_file.stat().st_mtime + delay
        wait = max(0, min(delay, retry_at - time.time()))
    stopped = Event()
    active = None

    def shutdown(_signal, _frame):
        stopped.set()
        if active is not None and active.poll() is None:
            active.terminate()

    signal.signal(signal.SIGTERM, shutdown)
    signal.signal(signal.SIGINT, shutdown)
    while not stopped.wait(wait):
        with subprocess.Popen(command) as active:
            if stopped.is_set():
                active.terminate()
            result = active.wait()
        active = None
        if stopped.is_set():
            return
        if result == 0:
            retry_file.unlink(missing_ok=True)
            delay = 0
            wait = CHECK_INTERVAL
        else:
            delay = min(delay * 2, MAX_RETRY) if delay else FIRST_RETRY
            pending = retry_file.with_suffix(".tmp")
            pending.write_text(str(delay))
            pending.replace(retry_file)
            wait = delay
            print(f"Certificate request failed; retrying in {delay // 60} minutes.", flush=True)


if __name__ == "__main__":
    os.umask(0o077)
    try:
        maintain(certificate_request())
    except ValueError as error:
        sys.exit(str(error))
