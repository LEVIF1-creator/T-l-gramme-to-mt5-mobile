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
