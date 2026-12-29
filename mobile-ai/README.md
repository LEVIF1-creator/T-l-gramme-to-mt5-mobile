# RIKO MOBILE — Memory (observation only)
Standalone Android Termux Python module. It cannot access the Android application's private database. No order API, no automated import, no AI calls, no trading decision.
Use `python memory.py selftest`, then `python memory.py init`. Database: ~/riko-mobile-ai/memory.sqlite3.
Import only actual broker closing-deal data manually converted to the following exact CSV header:
account_alias,deal_id,position_id,symbol,side,closed_at,currency,volume,profit,commission,swap,fee
Use a local pseudonym, not a login. side is the original position direction; timestamp must include timezone. Costs are signed account currency amounts. Import only closing deals, not opening deals, and do not duplicate fees. Entry-side fees not included in this dataset remain excluded. Reports group by account and currency and count deals, not whole positions. No synthetic data enters the real database. Identical duplicate ignored; conflicting duplicate rolls back entire import.
Automatic journal/history export and on-device AI integration are future work. Never use these descriptive reports to automatically block or open positions.