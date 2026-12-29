# RIKO Mobile Bridge

Independent Android Telegram-to-MT5 signal copier (development).

**Current GitHub baseline: source components only, no APK, no live trading.** Previous local prototype 0.3.0 includes notification capture, offline signal validation and experimental MT5 form prefill; it is not yet imported in full.

## Architecture
- Telegram: authorized channels, TDLib (official client) or Android notification fallback; message IDs, edit handling, recovery.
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
