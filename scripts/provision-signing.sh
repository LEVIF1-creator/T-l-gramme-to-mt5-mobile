#!/usr/bin/env bash
# Run ONCE in a trusted, owner-controlled terminal with JDK 17+ and gh.
# This script never prints the password or private key and never commits files.
set -euo pipefail
umask 077
REPO=LEVIF1-creator/T-l-gramme-to-mt5-mobile
ALIAS=riko-mobile
DIR="${RIKO_KEY_DIR:-$HOME/.riko-signing}"
KEY="$DIR/riko-mobile.p12"
command -v gh >/dev/null
command -v keytool >/dev/null
command -v openssl >/dev/null
gh auth status >/dev/null
mkdir -p "$DIR"; chmod 700 "$DIR"
existing=$(gh variable list --repo "$REPO" --json name,value --jq '.[] | select(.name=="RIKO_CERT_SHA256") | .value')
# Do not create a replacement key for an already provisioned certificate.
if [[ -n "$existing" && ! -f "$KEY" ]]; then
 echo "A permanent certificate already exists. Restore its original local key backup; do not generate a replacement." >&2; exit 1
fi
read -r -s -p "Password for permanent PKCS12 key (at least 16 characters): " RIKO_STORE_PASSWORD; echo
[[ ${#RIKO_STORE_PASSWORD} -ge 16 ]] || { echo "Password too short" >&2; exit 1; }
export RIKO_STORE_PASSWORD
if [[ ! -f "$KEY" ]]; then
 read -r -s -p "Repeat password: " again; echo
 [[ "$again" == "$RIKO_STORE_PASSWORD" ]] || { echo "Passwords differ" >&2; exit 1; }
 unset again
 keytool -genkeypair -storetype PKCS12 -keystore "$KEY" -alias "$ALIAS" -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=RIKO Mobile Bridge,O=LEVIF" -storepass:env RIKO_STORE_PASSWORD -keypass:env RIKO_STORE_PASSWORD >/dev/null
fi
chmod 600 "$KEY"
fingerprint=$(keytool -exportcert -storetype PKCS12 -keystore "$KEY" -alias "$ALIAS" -storepass:env RIKO_STORE_PASSWORD | openssl dgst -sha256 -r | awk '{print $1}')
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]]
if [[ -n "$existing" && "$existing" != "$fingerprint" ]]; then
 echo "Certificate mismatch. Restore the original key; no secrets changed." >&2; exit 1
fi
# If secrets are present without a pinned certificate, refuse to overwrite.
names=$(gh secret list --repo "$REPO" --json name --jq '.[].name')
if [[ -z "$existing" ]] && grep -q '^RIKO_\(SIGNING_KEY_B64\|STORE_PASSWORD\|KEY_PASSWORD\|KEY_ALIAS\)$' <<<"$names"; then
 echo "Unpinned signing secrets already exist. Review them before continuing." >&2; exit 1
fi
echo "Certificate SHA-256: $fingerprint"
echo "Keep an encrypted backup of $KEY and the password separately."
read -r -p "Type PROVISION to upload encrypted GitHub signing secrets: " approval
[[ "$approval" == PROVISION ]] || exit 1
# Pin first; an interrupted provisioning can be resumed with the same key.
gh variable set RIKO_CERT_SHA256 --repo "$REPO" --body "$fingerprint"
base64 -w0 "$KEY" | gh secret set RIKO_SIGNING_KEY_B64 --repo "$REPO"
printf '%s' "$RIKO_STORE_PASSWORD" | gh secret set RIKO_STORE_PASSWORD --repo "$REPO"
printf '%s' "$RIKO_STORE_PASSWORD" | gh secret set RIKO_KEY_PASSWORD --repo "$REPO"
printf '%s' "$ALIAS" | gh secret set RIKO_KEY_ALIAS --repo "$REPO"
unset RIKO_STORE_PASSWORD
echo "Permanent signing configured. No key or password has been committed."
