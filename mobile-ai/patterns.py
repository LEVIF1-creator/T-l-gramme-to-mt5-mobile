#!/usr/bin/env python3
"""Descriptive patterns of matched closed candidates; no filters, predictions or orders."""
import argparse
import json
import sqlite3
from collections import defaultdict
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path
import memory
import reconcile

def dt(s):
    t=datetime.fromisoformat(s)
    if t.utcoffset() is None: raise ValueError("Timezone required")
    return t.astimezone(timezone.utc)

def duration_bucket(seconds):
    if seconds<0: raise ValueError("Negative duration")
    if seconds<900:return "UNDER_15_MIN"
    if seconds<3600:return "15_TO_60_MIN"
    if seconds<14400:return "1_TO_4_H"
    return "4_H_OR_MORE"

def summarize(values):
    n=len(values)
    gross_gain=sum((v for v in values if v>0),Decimal(0))
    gross_loss=-sum((v for v in values if v<0),Decimal(0))
    return dict(n=n,positive=sum(v>0 for v in values),negative=sum(v<0 for v in values),
                flat=sum(v==0 for v in values),recorded_total=str(gross_gain-gross_loss),
                mean_recorded=str(((gross_gain-gross_loss)/n).quantize(Decimal("0.0001"))),
                gross_gain=str(gross_gain),gross_loss=str(gross_loss),
                evidence="INSUFFICIENT_SAMPLE" if n<30 else "DESCRIPTIVE_ONLY")

def analyze(report):
    if report.get("mode")!="OBSERVATION_ONLY":raise ValueError("Unexpected report mode")
    buckets=defaultdict(list)
    seen=set()
    accounts={}
    rows=report["positions"]
    for row in rows:
        if row.get("status")!="MATCHED_CLOSED_CANDIDATE":raise ValueError("Unmatched candidate")
        key=(row["account"],row["source"])
        if key in seen:raise ValueError("Duplicate candidate")
        seen.add(key)
        alias=accounts.setdefault(row["account"],len(accounts)+1)
        opened=dt(row["opened_at"]);closed=dt(row["closed_at"])
        duration=(closed-opened).total_seconds()
        v=Decimal(row["recorded_result_excluding_unavailable_fees"])
        vol=Decimal(row["volume"])
        if not v.is_finite() or not vol.is_finite() or vol<=0 or row["side"] not in ("BUY","SELL"):raise ValueError("Invalid candidate")
        base=(alias,row["currency"],row["symbol"],str(vol.normalize()))
        slot=opened.hour//4*4
        for dimension,label in (("ALL","ALL"),("SIDE",row["side"]),("OPEN_UTC",f"{slot:02d}:00-{slot+4:02d}:00"),("DURATION_EX_POST",duration_bucket(duration))):
            buckets[base+(dimension,label)].append(v)
    out=[]
    for (account,currency,symbol,volume,dimension,label),values in sorted(buckets.items()):
        out.append(dict(account_group=account,currency=currency,symbol=symbol,volume=volume,dimension=dimension,label=label,**summarize(values)))
    return dict(mode="OBSERVATION_ONLY",status="NO_DATA" if not rows else "DESCRIPTIVE_ONLY",
                matched_candidates=len(rows),reconciliation_status=report.get("status"),excluded_or_pending=report.get("counts",{}),groups=out,
                limitation="Matched candidates only; missing fees, unmatched signals and incomplete history may bias results. Duration is known only after closing. Sample threshold is not statistical validation. No predictions or automatic trading rules.")

def selftest():
    from copy import deepcopy
    r=dict(account="a"*64,source="b"*64,currency="USD",symbol="XAUUSD.s",side="BUY",volume="0.01",
        opened_at="2026-01-01T10:00:00+00:00",closed_at="2026-01-01T10:30:00+00:00",
        recorded_result_excluding_unavailable_fees="2.6",status="MATCHED_CLOSED_CANDIDATE")
    empty=dict(mode="OBSERVATION_ONLY",positions=[],status="NO_MATCHED_CLOSED_CANDIDATES")
    assert analyze(empty)["status"]=="NO_DATA"
    rows=[r,dict(r,source="c"*64,recorded_result_excluding_unavailable_fees="-1.1"),
        dict(r,account="d"*64,source="e"*64,recorded_result_excluding_unavailable_fees="10")]
    out=analyze(dict(empty,positions=rows))
    groups=[g for g in out["groups"] if g["dimension"]=="ALL"]
    assert len(groups)==2 and groups[0]["recorded_total"]=="1.5" and groups[0]["n"]==2
    assert groups[0]["evidence"]=="INSUFFICIENT_SAMPLE"
    assert any(g["label"]=="15_TO_60_MIN" for g in out["groups"])
    assert any(g["label"]=="08:00-12:00" for g in out["groups"])
    try:analyze(dict(empty,positions=[r,deepcopy(r)]))
    except ValueError:pass
    else:raise AssertionError("Duplicate accepted")
    assert "source" not in json.dumps(out["groups"])
    print("RIKO_PATTERNS_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("selftest","report"))
    p.add_argument("references",nargs="?")
    a=p.parse_args()
    if a.command=="selftest":selftest();return
    if not a.references:p.error("Exported references JSON required")
    dbpath=memory.ROOT/"broker_raw.sqlite3"
    with sqlite3.connect(dbpath.as_uri()+"?mode=ro",uri=True) as db:
        data=reconcile.reconcile(db,reconcile.load_references(Path(a.references)))
    print(json.dumps(analyze(data),ensure_ascii=False,indent=2))
if __name__=="__main__":main()
