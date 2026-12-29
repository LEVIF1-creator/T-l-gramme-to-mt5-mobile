#!/usr/bin/env python3
"""RIKO MOBILE Memory. Local closed-deal ledger, no broker/AI network or order access."""
import argparse
import csv
import json
import os
import re
import sqlite3
import tempfile
from collections import defaultdict
from datetime import datetime
from decimal import Decimal
from pathlib import Path

os.umask(0o077)
ROOT = Path.home() / "riko-mobile-ai"
FIELDS = ("account_alias","deal_id","position_id","symbol","side","closed_at","currency","volume","profit","commission","swap","fee")
SCHEMA = """CREATE TABLE IF NOT EXISTS closed_deals (
account_alias TEXT NOT NULL, deal_id TEXT NOT NULL, position_id TEXT NOT NULL,
symbol TEXT NOT NULL, side TEXT NOT NULL, closed_at TEXT NOT NULL, currency TEXT NOT NULL,
volume TEXT NOT NULL, profit TEXT NOT NULL, commission TEXT NOT NULL, swap TEXT NOT NULL, fee TEXT NOT NULL,
PRIMARY KEY(account_alias,deal_id))"""
def dbopen(path):
    path.parent.mkdir(parents=True,exist_ok=True)
    db=sqlite3.connect(path)
    db.execute(SCHEMA)
    return db

def parse(row):
    if set(row)!=set(FIELDS) or any(row[k] is None for k in FIELDS):
        raise ValueError("CSV columns invalid")
    d={k:row[k].strip() for k in FIELDS}
    for k in ("account_alias","deal_id","position_id","symbol"):
        if not re.fullmatch(r"[A-Za-z0-9._-]{1,80}",d[k]):
            raise ValueError("Invalid identifier")
    if d["side"] not in ("BUY","SELL") or not re.fullmatch(r"[A-Z]{3}",d["currency"]):
        raise ValueError("Invalid original position side or currency")
    stamp=datetime.fromisoformat(d["closed_at"].replace("Z","+00:00"))
    if stamp.tzinfo is None or stamp.utcoffset() is None:
        raise ValueError("Timezone required")
    from datetime import timezone
    d["closed_at"]=stamp.astimezone(timezone.utc).isoformat()
    for k in ("volume","profit","commission","swap","fee"):
        v=Decimal(d[k])
        if not v.is_finite() or abs(v)>Decimal("1000000000") or v.as_tuple().exponent < -8:
            raise ValueError("Invalid decimal")
        if k=="volume" and v<=0: raise ValueError("Invalid volume")
        d[k]=format(v.normalize(),"f")
    return tuple(d[k] for k in FIELDS)

def ingest(db,rows):
    added=duplicates=0
    with db:
        for raw in rows:
            v=parse(raw)
            old=db.execute("SELECT "+",".join(FIELDS)+" FROM closed_deals WHERE account_alias=? AND deal_id=?",v[:2]).fetchone()
            if old:
                if old!=v: raise ValueError("Conflicting deal; import rolled back")
                duplicates+=1
                continue
            db.execute("INSERT INTO closed_deals VALUES ("+",".join("?" for _ in FIELDS)+")",v)
            added+=1
    return {"added":added,"duplicates":duplicates}

def report(db):
    # Closed deals are not necessarily full positions. Keep currencies and accounts separate.
    groups=defaultdict(list)
    for acct,curr,profit,commission,swap,fee in db.execute("SELECT account_alias,currency,profit,commission,swap,fee FROM closed_deals"):
        groups[(acct,curr)].append(sum(map(Decimal,(profit,commission,swap,fee))))
    out=[]
    for (acct,curr),vals in sorted(groups.items()):
        out.append({"account_alias":acct,"currency":curr,"closed_deals":len(vals),"positive_deals":sum(v>0 for v in vals),"negative_deals":sum(v<0 for v in vals),"flat_deals":sum(v==0 for v in vals),"net_recorded":str(sum(vals,Decimal(0)))})
    return {"groups":out,"mode":"OBSERVATION_ONLY","scope":"Imported closing deals only; excludes unimported fees, open exposure and other account movements; not strategy profitability"}

def selftest():
    with tempfile.TemporaryDirectory() as d:
        with dbopen(Path(d)/"synthetic.db") as db:
            row=dict(zip(FIELDS,("TEST","D1","P1","XAUUSD.s","BUY","2026-01-01T10:00:00Z","USD","0.01","5","-0.2","0","0")))
            assert ingest(db,[row])=={"added":1,"duplicates":0}
            assert ingest(db,[row])=={"added":0,"duplicates":1}
            try: ingest(db,[dict(row,deal_id="D2"),dict(row,profit="8")])
            except ValueError: pass
            else: raise AssertionError("conflict accepted")
            assert report(db)["groups"][0]["closed_deals"]==1
            assert report(db)["groups"][0]["net_recorded"]=="4.8"
            ingest(db,[dict(row,deal_id="D3",profit="-2",commission="0")])
            assert report(db)["groups"][0]["net_recorded"]=="2.8"
    print("RIKO_MEMORY_SELFTEST=PASS (synthetic isolated database)")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("init","report","import","selftest"))
    p.add_argument("csv_file",nargs="?")
    a=p.parse_args()
    if a.command=="selftest": selftest(); return
    with dbopen(ROOT/"memory.sqlite3") as db:
        if a.command=="import":
            if not a.csv_file: p.error("CSV file required")
            with open(a.csv_file,encoding="utf-8-sig",newline="") as f:
                rows=csv.DictReader(f)
                if tuple(rows.fieldnames or ())!=FIELDS: raise ValueError("Unexpected CSV header")
                print(json.dumps(ingest(db,rows)))
        else:
            print(json.dumps(report(db),ensure_ascii=False,indent=2))
if __name__=="__main__": main()
