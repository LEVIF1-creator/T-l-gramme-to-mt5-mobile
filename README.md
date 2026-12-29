# RIKO Mobile Bridge

Independent Android Telegram-to-MT5 signal copier (development).

**Main 0.5.0:** verified Android debug build, manual share/paste simulation, no notification listener. **Branch v0.5-telegram-direct:** experimental official TDLib adapter, native build and device validation pending. No live trading.

## Architecture
- Telegram: authorized channels, TDLib (official client) or explicit manual sharing. Notification access removed. Channel IDs filter new text updates; edits, replay and H24 recovery remain unqualified.
- Deterministic parser: no guessed price, volume or intent; reject ambiguous inputs.
- Durable order lifecycle: deduplication, expiry, reconciliation, explicit source-to-position mapping.
- Risk layer: broker-specific instrument settings, quotes, spread, exposure limits, loss limits, manual emergency stop.
- Execution adapter: simulation first; independently verify a supported broker API or MT5 terminal bridge. Android MT5 does not expose a documented public retail order API. Do not equate UI prefilling with execution.
- Android dashboard: status, audit log and account isolation. Credentials stay on device or in explicitly approved secure infrastructure; never commit them.

## Acceptance gates
1. Offline tests and reproducible Android build.
2. Authorized Telegram delivery on Android, restart/reconnection and duplicate/edit replay.
3. Broker demo integration, acknowledged orders, reconciliation, stop and recovery; verify server-confirmed trades, not just clicks.
4. Observe real-world latency and errors. No live-money activation by default. No promise of profit; signal performance must be measured independently after costs.

## References
- https://core.telegram.org/tdlib/
- https://www.mql5.com/en/docs/python_metatrader5
- https://metaapi.cloud/docs/client/ (optional commercial cloud adapter, not enabled)

Original implementation; third-party code may be incorporated only after license review. No proprietary Signal Copier code or credentials in this public repository.

## Branch v0.6-mt5-demo
Independent native MTAPI connector candidate for Android, with verified TLS, explicit broker endpoint, investor-password read-only access, separate demo and real views. No order placement; no connection has been verified against a broker. The TDLib native build remains separate. Main screen permits screenshots; authentication views remain protected. See native/mt5bridge/UPSTREAM.md.
