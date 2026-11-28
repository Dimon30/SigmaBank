FROM postgres:17-alpine

RUN apk add --no-cache openssl tzdata python3 py3-pip \
 && python3 -m venv /opt/backup-venv \
 && /opt/backup-venv/bin/pip install --no-cache-dir 'psycopg[binary]'

COPY ops/document-backup/backup.py /opt/backup/backup.py
COPY ops/document-backup/restore.sh /opt/backup/restore.sh
RUN chmod 0555 /opt/backup/backup.py /opt/backup/restore.sh

ENV PATH="/opt/backup-venv/bin:$PATH"
ENTRYPOINT ["/bin/sh", "-ec", "mkdir -p /backups /run/backup-keys; if [ ! -s /run/backup-keys/backup.key ]; then umask 077; openssl rand -base64 48 > /run/backup-keys/backup.key; openssl rand -base64 48 >> /run/backup-keys/backup.key; chmod 600 /run/backup-keys/backup.key; fi; exec python3 /opt/backup/backup.py --daemon"]
