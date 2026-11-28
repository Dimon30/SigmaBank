#!/bin/sh
set -eu

invalid_ip() {
    echo 'PUBLIC_IP must be a single IPv4 or IPv6 address' >&2
    exit 1
}

case "${PUBLIC_IP:-}" in
    ''|*[!0123456789abcdefABCDEF.:]*) invalid_ip ;;
    *:*)
        getent hosts "$PUBLIC_IP" >/dev/null || invalid_ip
        PUBLIC_AUTHORITY="[$PUBLIC_IP]"
        ;;
    *)
        case "$PUBLIC_IP" in *[!0123456789.]*) invalid_ip ;; esac
        [ "$(getent hosts "$PUBLIC_IP" | awk 'NR == 1 {print $1}')" = "$PUBLIC_IP" ] || invalid_ip
        PUBLIC_AUTHORITY=$PUBLIC_IP
        ;;
esac
export PUBLIC_AUTHORITY

template_dir=/opt/sigma-gateway
config_dir=/etc/nginx/conf.d
lineage=/etc/letsencrypt/live/sigmabank-ip
tls_conf="$config_dir/https.conf"
envsubst '${PUBLIC_AUTHORITY}' < "$template_dir/http.conf.template" > "$config_dir/http.conf"

# Certbot publishes a new archive generation behind the live symlinks on renewal.
# Pin the validated paths so the running generation survives a partial update.
refresh_certificate() {
    CERT_CHAIN=$(readlink -f "$lineage/fullchain.pem") || return 0
    CERT_KEY=$(readlink -f "$lineage/privkey.pem") || return 0
    [ -s "$CERT_CHAIN" ] && [ -s "$CERT_KEY" ] || return 0
    signature=$(sha256sum "$CERT_CHAIN" "$CERT_KEY") || return 0
    [ "$signature" != "$loaded_signature" ] || return 0
    now=$(date +%s)
    if [ "$signature" = "$last_candidate" ] && [ "$now" -lt "$retry_at" ]; then return 0; fi
    last_candidate=$signature
    retry_at=$((now + 300))

    for path in "$CERT_CHAIN" "$CERT_KEY"; do
        case "$path" in *[!a-zA-Z0-9_./-]*) echo 'Unsupported certificate path' >&2; return 0 ;; esac
        case "$path" in /etc/letsencrypt/*) ;; *) echo 'Certificate path outside Certbot storage' >&2; return 0 ;; esac
    done
    if ! openssl verify -partial_chain -trusted "$CERT_CHAIN" -verify_ip "$PUBLIC_IP" "$CERT_CHAIN" >/dev/null; then
        echo 'Certificate does not cover PUBLIC_IP or is outside its validity period' >&2
        return 0
    fi
    export CERT_CHAIN CERT_KEY
    envsubst '${PUBLIC_AUTHORITY} ${CERT_CHAIN} ${CERT_KEY}' < "$template_dir/https.conf.template" > "$tls_conf.next"
    if [ -f "$tls_conf" ]; then cp "$tls_conf" "$tls_conf.previous"; fi
    mv "$tls_conf.next" "$tls_conf"
    if nginx -t && { [ "$1" = 'startup' ] || nginx -s reload; }; then
        loaded_signature=$signature
        rm -f "$tls_conf.previous"
        echo 'HTTPS certificate loaded'
    elif [ -f "$tls_conf.previous" ]; then
        mv "$tls_conf.previous" "$tls_conf"
    else
        rm -f "$tls_conf"
    fi
}

# Container restart may reuse the writable layer with a now-retired generation.
rm -f "$tls_conf" "$tls_conf.previous"
loaded_signature=''
last_candidate=''
retry_at=0
refresh_certificate startup
nginx -t
(
    while sleep 10; do refresh_certificate reload; done
) &
exec nginx -g 'daemon off;'
