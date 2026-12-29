#!/usr/bin/env python3
"""Read-only, conservative history reconciliation. No broker or order access."""
import argparse
import json
import re
import sqlite3
import tempfile
from collections import Counter
from datetime import datetime
from decimal import Decimal
from pathlib import Path
import memory
import history_capture

def load_references(path):
    if path.stat().st_size>10000000: raise ValueError("Reference file too large")
    obj=json.loads(path.read_text())
    if obj.get("schema")!="RIKO_OPENING_REFERENCES_V1" or not isinstance(obj.get("rows"),list) or len(obj["rows"])>20000:
        raise ValueError("Invalid reference export")
    return obj["rows"]

def reconcile(db,refs):
    tables={r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    result=[]
    if not {"broker_raw","account_links","opening_tags"}.issubset(tables):
        return {"mode":"OBSERVATION_ONLY","status":"CAPTURE_UPDATE_REQUIRED","counts":{},"positions":[]}
    refs_by_ticket=Counter((r["account"],r["ticket"]) for r in refs)
    refs_by_tag=Counter((r["account"],r["source"][:20]) for r in refs)
    records={}
    for acct,currency,raw in db.execute("SELECT account,currency,payload FROM broker_raw"):
        d=json.loads(raw)
        records.setdefault((acct,d["position"]),[]).append((currency,d))
    links=dict(db.execute("SELECT journal_account,account FROM account_links"))
    tags={(a,t):v for a,t,v in db.execute("SELECT account,ticket,tag FROM opening_tags")}
    counts=Counter()
    for r in refs:
        try:
            if not all(re.fullmatch(r"[a-f0-9]{64}",r[k]) for k in ("account","source")) or not re.fullmatch(r"[1-9][0-9]{0,18}",r["ticket"]) or r["symbol"]!="XAUUSD.s" or r["state"] not in ("OPEN","CLOSED") or r["side"] not in ("BUY","SELL"):
                raise ValueError("Invalid reference")
            if refs_by_ticket[(r["account"],r["ticket"])]!=1 or refs_by_tag[(r["account"],r["source"][:20])]!=1:
                counts["AMBIGUOUS_REFERENCE"]+=1; continue
            acct=links.get(r["account"])
            if not acct: counts["ACCOUNT_LINK_MISSING"]+=1; continue
            # Only exact position-ID equality is accepted as a candidate.
            rows=records.get((acct,r["ticket"]),[])
            if not rows: counts["HISTORY_NOT_FOUND"]+=1; continue
            currencies={c for c,d in rows}
            deals=[d for c,d in rows]
            opens=[d for d in deals if d["entry"]==0]
            closes=[d for d in deals if d["entry"]==1]
            if len(currencies)!=1 or len(opens)!=1 or len(opens)+len(closes)!=len(deals):
                counts["COMPLEX_OR_INCOMPLETE_POSITION"]+=1; continue
            op=opens[0]
            side=0 if r["side"]=="BUY" else 1
            if tags.get((acct,op["ticket"]))!="RIKO-"+r["source"][:20] or op["type"]!=side or any(d["symbol"]!=r["symbol"] for d in deals):
                counts["OWNERSHIP_UNVERIFIED"]+=1; continue
            opened=datetime.fromisoformat(op["time"]).timestamp()
            delay=opened-r["received"]/1000
            volume=Decimal(r["volume"])
            if not volume.is_finite() or volume<=0 or Decimal(str(op["volume"]))!=volume or not -5<=delay<=300 or any(d["type"]!=1-side or datetime.fromisoformat(d["time"]).timestamp()<opened for d in closes):
                counts["CONTEXT_MISMATCH"]+=1; continue
            closed=sum((Decimal(str(d["volume"])) for d in closes),Decimal(0))
            if closed!=volume:
                counts["OPEN_PARTIAL_OR_INCOMPLETE"]+=1; continue
            if any(not Decimal(str(d[k])).is_finite() for d in deals for k in ("profit","commission","swap","volume")):
                counts["INVALID_AMOUNTS"]+=1; continue
            net=sum((Decimal(str(d[k])) for d in deals for k in ("profit","commission","swap")),Decimal(0))
            result.append({"source":r["source"],"account":r["account"],"currency":next(iter(currencies)),"symbol":r["symbol"],"side":r["side"],"opened_at":op["time"],"closed_at":max((d["time"] for d in closes),key=lambda s:datetime.fromisoformat(s).timestamp()),"volume":str(volume),"signal_received_ms":r["received"],"entry_delay_seconds":delay,"closing_deals":len(closes),"recorded_result_excluding_unavailable_fees":str(net),"status":"MATCHED_CLOSED_CANDIDATE"})
            counts["MATCHED_CLOSED_CANDIDATE"]+=1
        except (ValueError,TypeError,KeyError,ArithmeticError,OverflowError):
            counts["INVALID_RECORD"]+=1
    return {"mode":"OBSERVATION_ONLY","status":"REVIEW_REQUIRED" if result else "NO_MATCHED_CLOSED_CANDIDATES","counts":dict(counts),"positions":result,"limitations":"Candidates only; completeness, extra fees and who initiated closure unverified. No automatic import into learning ledger, no trading decisions."}

def selftest():
    with tempfile.TemporaryDirectory() as d:
        with sqlite3.connect(Path(d)/"raw.db") as db:
            acct="a"*64; journal="b"*64; source="c"*64
            stamp="2026-01-01T10:00:00+00:00"
            op=dict(ticket="11",position="10",entry=0,type=0,symbol="XAUUSD.s",time=stamp,volume=.01,price=100,profit=0,commission=-.2,swap=0)
            cl=dict(op,ticket="12",entry=1,type=1,profit=3,commission=-.2)
            unrelated=dict(op,ticket="21",position="20")
            payload=dict(account=acct,journal_account=journal,currency="USD",all_count=3,deals=[op,cl,unrelated],opening_tags={"11":"RIKO-"+source[:20]})
            history_capture.archive(db,payload)
            ref=dict(account=journal,source=source,ticket="10",volume="0.01",state="OPEN",symbol="XAUUSD.s",side="BUY",received=int(datetime.fromisoformat(stamp).timestamp()*1000))
            report=reconcile(db,[ref])
            assert report["counts"]=={"MATCHED_CLOSED_CANDIDATE":1}
            assert report["positions"][0]["recorded_result_excluding_unavailable_fees"]=="2.6"
            assert not reconcile(db,[dict(ref,ticket="20")])["positions"]
            assert not reconcile(db,[dict(ref,source="d"*64)])["positions"]
            assert not reconcile(db,[dict(ref,account="e"*64)])["positions"]
            assert not reconcile(db,[dict(ref,volume="0.02")])["positions"]
            assert not reconcile(db,[ref,ref])["positions"]
    print("RIKO_RECONCILIATION_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("selftest","report"))
    p.add_argument("references",nargs="?")
    a=p.parse_args()
    if a.command=="selftest": selftest(); return
    if not a.references:p.error("Exported references JSON required")
    dbpath=memory.ROOT/"broker_raw.sqlite3"
    with sqlite3.connect(dbpath.as_uri()+"?mode=ro",uri=True) as db:
        print(json.dumps(reconcile(db,load_references(Path(a.references))),ensure_ascii=False,indent=2))
if __name__=="__main__":main()
