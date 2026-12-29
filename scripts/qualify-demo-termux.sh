#!/usr/bin/env bash
# Local, explicit DEMO ONLY test. Never run with real credentials.
set -euo pipefail
umask 077
set +x
for c in git go python3; do command -v "$c" >/dev/null || { echo "Missing $c. In Termux install git golang python."; exit 1; }; done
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
go test ./...
go test -c -o "$tmp/riko-demo-test" .
echo "Use a dedicated EMPTY demo account only. Obtain the exact demo endpoint and account group from the broker; never use real or investor credentials for the transaction test."
read -r -p "Demo account number: " login
read -r -s -p "Demo trading password (not displayed): " password; printf '\n'
read -r -p "Exact demo server: " server
read -r -p "Broker-confirmed TLS hostname:port: " host
read -r -p "Exact demo account group: " group
read -r -p "Exact demo instrument: " symbol
read -r -p "Test side BUY or SELL: " side
read -r -p "Instrument execution MARKET or INSTANT: " execution
read -r -p "Explicit demo test lot size: " volume
read -r -p "Explicit demo partial-close lots: " partial
read -r -p "Initial SL distance in instrument points: " sl
read -r -p "Initial TP distance in instrument points: " tp
read -r -p "Modified TP distance in instrument points: " newtp
read -r -p "Maximum spread in price units: " spread
read -r -p "Maximum entry deviation in price units: " deviation
read -r -p "Deviation in instrument points: " devpoints
printf '%s\n' "$login" "$password" "$server" "$host" "$group" "$symbol" "$side" "$execution" "$volume" "$partial" "$sl" "$tp" "$newtp" "$spread" "$deviation" "$devpoints" | RIKO_DEMO_QUALIFY=1 "$tmp/riko-demo-test" -test.v -test.run '^TestOnDeviceDemoQualification$' -test.timeout=5m
