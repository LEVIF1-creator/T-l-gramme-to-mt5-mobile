# MT5 direct connector (experimental)

Upstream: https://github.com/voorz/mtapi/tree/5fa9cb411aadaeac2e5d049c11291dd76518e762 — MIT. Source is fetched at this exact revision by CI; preserve upstream license when distributing.
Unofficial reverse-engineered web terminal protocol, not an official MetaQuotes retail API. The upstream default TLS verification is unsafe for this application; our connector always sets verified TLS, a broker-provided hostname and port, and no directory fallback. If the broker cannot provide a verifiable endpoint, connection is refused. No certificate bypass.
Snapshot exports no trading methods. Demo and real read-only labels are distinct, but user-selected profile labels are not proof of account type. Before demo trading, independently verify account/server type and broker compatibility; never infer it from server name. Credentials are input locally and must never be placed in GitHub or chat. No live trading enabled.
