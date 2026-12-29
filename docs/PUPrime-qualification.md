# RIKO — PUPrime-Live 6 qualification status

## On-device observations reported by the owner, 29 December 2026
- Telegram authenticated; selected channel surveillance active in simulation.
- Account read succeeds through TLS endpoint already configured on the phone.
- Gold is named XAUUSD.s in the MT5 application.
- Identity, group presence and quotation checks return true for XAUUSD.s.
- Volume rules and pending-order ownership checks return false.
- Pending-order count is zero. This does not establish cancellation support.
- Permanent Android signing was verified by CI.

## Remaining proof requirements
- Obtain exact symbol properties from the official MT5 Android Quotes > Properties screen (minimum, maximum, volume step, trade mode and execution mode when displayed).
- Compare to a documented, independently verified decoder or supported broker interface; never treat manually copied values as proof that the connector decodes the rules.
- Establish permitted write access and account execution mode using a broker-supported method. Investor credentials are read-only.
- Reconcile order/deal/position identities, verify pending-order provenance and test on-device lifecycle with controlled non-real test data before any real activation.
- No real execution enabled in this candidate. No credentials in issue reports or commits.
- Contextual management interpretation is simulation-only. An inferred target cannot send a command to the native trading transport.

Official MT5 Android symbol properties help: https://www.metatrader5.com/fr/mobile-trading/android/help/quotes

The pinned unofficial mtapi reader does not populate volume fields in its decoded symbol records; no guessed offsets or unverified default lots will be introduced.

## Reference supplied in official MT5 Android properties, 29 December 2026

| Field | Observed value |
|---|---|
| Symbol | XAUUSD.s |
| Trade mode | Full access (instrument property, not credential permission) |
| Execution | Market |
| Filling | Immediate or cancel (IOC) |
| Volume minimum / maximum / step | 0.01 / 100 / 0.01 lot |
| Contract size | 100 |
| Digits | 2 |
| Stops level | 20 points (0.20 price units) |
| Spread | Floating |
| Order types | All |
| Profit/margin currency | USD |
| Trading sessions as displayed | Mon–Thu 01:01–23:58; Fri 01:01–23:57; weekend closed (server time not independently verified) |

These are dated, user-observed properties. They constrain simulation only, are not a risk limit and do not replace fresh native validation or attest write permissions. A partial close cannot leave or close a volume below 0.01 lot. No raw screenshots or credentials are stored in the repository.

## Qualification decision — 29 December 2026

The owner has supplied the exact instrument reference. No additional screenshots or re-entry of those properties are needed for this stage. The following items remain independent:

| Requirement | Evidence / decision |
|---|---|
| Account and quote access | Owner reports positive read-only tests on device; not evidence of order permissions |
| Volume, precision, stops and filling reference | Dated MT5 Android properties; simulation checks only |
| Live specification decoding | Not verified; the pinned library does not populate volume limits |
| Trading authorization | Not established by an investor login or instrument trade mode |
| Pending order identity | Unverified; zero pending orders does not establish cancellation support |
| Real execution | Locked; do not activate based on UI metadata or mocked tests |

Public interface review: PU Prime documents MetaTrader Web and its proprietary WebTrader as interactive platforms, not a retail programmatic API contract. MetaQuotes documents algorithmic trading in the desktop MQL5 environment, and its WebTerminal as a browser trading interface. A broker-supported programmatic route for this account, operating solely on Android, has not been established. Do not silently substitute an external paid service, a desktop terminal, or a credential proxy.

Sources:
- https://helpcenter.puprime.com/hc/en-001/articles/6041990694159-How-do-I-access-PU-Web-Trader
- https://www.metatrader5.com/fr/automated-trading
- https://www.metaquotes.com/es/company/news/5341
- https://www.metatrader5.com/en/terminal/help/trading/market_watch

Release gate: do not claim readiness until verified account execution rights, complete instrument rules, exact transaction correlation, independent broker-state confirmation and safe device lifecycle have been demonstrated. No actual order has been submitted. Continue using the signed qualification candidate solely for read-only observation and simulation. The owner retains control of credentials and any future activation.

## V0.28 — independent read-only symbol decoder

The MIT-licensed mt5direct reference (`rhamaxv/mt5direct`, layout blob `e1e97d4dbac90bdc7bfbdcad9f2128546d3b433d`, parser blob `e7d1c67b615bb9adc610e3e756cb0a96c456ac94`) identifies a 3068-byte command-18 symbol record and fixed-point volume fields. RIKO's experimental decoder requests one exact symbol, checks count, length, exact name, point/digits, contract, mode and volume consistency before returning a result. The MIT notice is retained. The test vectors are synthetic; their success would not establish compatibility with PU Prime. The observed reference is compared independently on the device. An unsupported or mismatched response remains unavailable, with no fallback guess. The decoder only reads symbol data; it neither enables nor attempts order transmission. The live gate remains locked.

Device acceptance: install only the permanently signed V0.28 APK after CI succeeds, without deleting the current app. Use the existing read-only account settings and the qualification button once for XAUUSD.s. Report whether the decoded reference is concordant, or the exact diagnostic reason. Do not send credentials, balances, or account identifiers. The expected reference is already recorded above; do not enter it into the decoder.
