#!/usr/bin/env bash
# Permanent Android signature. Key must be provisioned by the repository owner
# in encrypted CI secrets, never committed to the public repository.
set -euo pipefail
umask 077
: "${RIKO_SIGNING_KEY_B64:?Missing permanent key}"
: "${RIKO_STORE_PASSWORD:?Missing store password}"
: "${RIKO_KEY_PASSWORD:?Missing key password}"
: "${RIKO_KEY_ALIAS:?Missing key alias}"
: "${RIKO_CERT_SHA256:?Missing pinned certificate fingerprint}"
test "$#" -eq 2
input="$1"; output="$2"
key=$(mktemp)
trap 'rm -f "$key"' EXIT
[[ "$input" != "$output" ]] || { echo "Input and output must differ" >&2; exit 1; }
rm -f "$output"
printf '%s' "$RIKO_SIGNING_KEY_B64" | base64 --decode > "$key"
signer="$ANDROID_HOME/build-tools/35.0.0/apksigner"
"$signer" sign --ks "$key" --ks-key-alias "$RIKO_KEY_ALIAS" --ks-pass env:RIKO_STORE_PASSWORD --key-pass env:RIKO_KEY_PASSWORD --out "$output" "$input"
actual=$("$signer" verify --verbose --print-certs "$output" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
expected=$(printf '%s' "$RIKO_CERT_SHA256" | tr '[:upper:]' '[:lower:]' | tr -d ':')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] && test -n "$actual" && test "$actual" = "$expected" || { rm -f "$output"; echo "Certificate fingerprint mismatch" >&2; exit 1; }
echo "Permanent Android certificate verified."
