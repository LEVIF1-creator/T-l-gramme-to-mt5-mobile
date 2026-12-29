#!/usr/bin/env bash
# Read-only diagnostic. No transaction, no credential file.
set -euo pipefail
set +x
umask 077
for c in git go python3; do command -v "$c" >/dev/null || { echo "Missing $c. In Termux: pkg install git golang python"; exit 1; }; done
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'unset password; rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bridge" "$tmp/mtapi"
cp -R "$root/native/mt5bridge/." "$tmp/bridge/"
git -C "$tmp/mtapi" init -q
git -C "$tmp/mtapi" remote add origin https://github.com/voorz/mtapi.git
git -C "$tmp/mtapi" fetch -q --depth 1 origin 5fa9cb411aadaeac2e5d049c11291dd76518e762
git -C "$tmp/mtapi" checkout -q --detach FETCH_HEAD
test "$(git -C "$tmp/mtapi" rev-parse HEAD)" = 5fa9cb411aadaeac2e5d049c11291dd76518e762
python3 "$tmp/bridge/patch_mtapi.py" "$tmp/mtapi"
cp "$tmp/bridge/upstream_patch/riko_symbol_spec.go.in" "$tmp/mtapi/riko_symbol_spec.go"
cp "$tmp/bridge/upstream_patch/riko_pending.go.in" "$tmp/mtapi/riko_pending.go"
cd "$tmp/bridge"
go mod edit -replace=github.com/voorz/mtapi="$tmp/mtapi"
go mod tidy
go test -c -o "$tmp/riko-read-test" .
echo "RIKO: vérification de l'historique des 30 derniers jours en lecture seule. Aucun ordre. Utiliser uniquement le point d'accès TLS que le courtier a confirmé."
read -r -p "Numéro compte MT5 réel : " login
read -r -s -p "Mot de passe MT5 (masqué) : " password; printf '\n'
read -r -p "Serveur MT5 : " server
read -r -p "Hôte TLS confirmé (hôte:port) : " host
printf '%s\n' "$login" "$password" "$server" "$host" | RIKO_HISTORY_LOCAL=1 "$tmp/riko-read-test" -test.v -test.run '^TestMobileHistoryReadOnly$' -test.timeout=90s
