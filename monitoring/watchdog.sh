#!/bin/sh
set -u

heartbeat_config=/run/secrets/monitoring_heartbeat
while :; do
  if [ -s "$heartbeat_config" ] \
    && curl --silent --show-error --fail http://prometheus:9090/-/ready >/dev/null \
    && curl --silent --show-error --fail http://alertmanager:9093/-/ready >/dev/null; then
    curl --silent --show-error --fail --config "$heartbeat_config" >/dev/null || true
  fi
  sleep 60
done
