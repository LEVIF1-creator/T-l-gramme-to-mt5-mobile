#!/usr/bin/env python3
"""RIKO Adaptive: chronological, retrospective candidate-filter comparison only."""
import argparse
import json
import sqlite3
from collections import defaultdict
from datetime import datetime, timezone, timedelta
from decimal import Decimal
from pathlib import Path
import memory
import patterns
import reconcile

# Conservative engineering minima, NOT evidence of statistical significance.
MIN_TRAIN=60
MIN_TEST=30
MIN_TRAIN_GROUP=10
MIN_TEST_GROUP=5
RULES=tuple(("SIDE",s) for s in ("BUY","SELL"))+tuple(("SIGNAL_UTC",h) for h in range(0,24,4))

def eligible(rule, row):
    field,value=rule
    return row["side"]==value if field=="SIDE" else row["signal"].hour//4*4==value

def result(rows):
    amounts=[r["pnl"] for r in rows]
    return {"count":len(amounts),"recorded_result":str(sum(amounts,Decimal(0))),
            "positive":sum(v>0 for v in amounts),"negative":sum(v<0 for v in amounts)}

def evaluate(rows):
    rows=sorted(rows,key=lambda r:r["signal"])
    if len(rows)<MIN_TRAIN+MIN_TEST:
        return {"status":"INSUFFICIENT_SAMPLE","n":len(rows)}
    # Freeze the chronological split. Training positions must already have
    # closed when the first test signal arrived. Same-time signals stay together.
    cutoff=rows[len(rows)*2//3]["signal"]
    train=[r for r in rows if r["signal"]<cutoff and r["closed"]<cutoff]
    test=[r for r in rows if r["signal"]>=cutoff]
    info={"train_n":len(train),"test_n":len(test),"purged_cross_boundary":len(rows)-len(train)-len(test),
          "cutoff_utc":cutoff.isoformat()}
    if len(train)<MIN_TRAIN or len(test)<MIN_TEST:
        return dict(info,status="INSUFFICIENT_CHRONOLOGICAL_SAMPLE")
    candidates=[]
    for rule in RULES:
        group=[r for r in train if eligible(rule,r)]
        if len(group)<MIN_TRAIN_GROUP or len(train)-len(group)<MIN_TRAIN_GROUP:continue
        pnl=sum((r["pnl"] for r in group),Decimal(0))
        if pnl<0:candidates.append((pnl/len(group),rule,len(group)))
    if not candidates:return dict(info,status="NO_NEGATIVE_TRAINING_GROUP")
    # Select exactly one hypothesis using training data alone. No test tuning.
    _,rule,n=min(candidates)
    excluded=[r for r in test if eligible(rule,r)]
    kept=[r for r in test if not eligible(rule,r)]
    info.update(hypothesis={"dimension":rule[0],"label":rule[1],"train_group_n":n},
                baseline=result(test),hypothetical_kept=result(kept),hypothetical_excluded=result(excluded))
    if len(excluded)<MIN_TEST_GROUP or len(kept)<MIN_TEST_GROUP:
        return dict(info,status="INSUFFICIENT_HOLDOUT_GROUP")
    delta=-sum((r["pnl"] for r in excluded),Decimal(0))
    return dict(info,status="HISTORICAL_COMPARISON_ONLY",recorded_difference=str(delta),
                hypothetical_result_direction="HIGHER" if delta>0 else "LOWER" if delta<0 else "UNCHANGED")

def analyze(report):
    if report.get("mode")!="OBSERVATION_ONLY":raise ValueError("Invalid mode")
    groups=defaultdict(list)
    seen=set()
    for r in report["positions"]:
        if r["status"]!="MATCHED_CLOSED_CANDIDATE":raise ValueError("Invalid candidate")
        key=(r["account"],r["source"])
        if key in seen:raise ValueError("Duplicate candidate")
        seen.add(key)
        if type(r["signal_received_ms"]) is not int:raise ValueError("Missing signal timestamp")
        sig=datetime.fromtimestamp(r["signal_received_ms"]/1000,timezone.utc)
        opened=patterns.dt(r["opened_at"]);closed=patterns.dt(r["closed_at"])
        if not sig<=closed or opened>closed or not -5<=(opened-sig).total_seconds()<=300:raise ValueError("Invalid chronology")
        pnl=Decimal(r["recorded_result_excluding_unavailable_fees"])
        vol=Decimal(r["volume"])
        if not pnl.is_finite() or not vol.is_finite() or vol<=0 or r["side"] not in ("BUY","SELL"):
            raise ValueError("Invalid candidate amount or side")
        groups[(r["account"],r["currency"],r["symbol"],str(vol.normalize()))].append(dict(signal=sig,closed=closed,side=r["side"],pnl=pnl))
    out=[dict(account_group=i,currency=k[1],symbol=k[2],volume=k[3],**evaluate(v)) for i,(k,v) in enumerate(sorted(groups.items()),1)]
    return dict(mode="OBSERVATION_ONLY",status="NO_DATA" if not out else "RESEARCH_ONLY",groups=out,
        reconciliation_counts=report.get("counts",{}),
        limitations="Retrospective matched candidates only, not a market replay. Missing fees, unobserved/skipped signals, changing exposure and selection bias are unmodelled. Fixed holdout may be reused across reports and is not prospective validation. No statistical significance or execution permission. Duration and realized outcomes are never entry features.")

def selftest():
    t=datetime(2026,1,1,tzinfo=timezone.utc)
    rows=[]
    for i in range(120):
        sig=t+timedelta(hours=i)
        rows.append(dict(signal=sig,closed=sig+timedelta(minutes=20),side="BUY" if i%2==0 else "SELL",
                         pnl=Decimal("-2" if i%2==0 else "3")))
    report=evaluate(rows)
    assert report["train_n"]==80 and report["test_n"]==40
    assert report["status"]=="HISTORICAL_COMPARISON_ONLY"
    assert report["hypothesis"]["dimension"]=="SIDE" and report["hypothesis"]["label"]=="BUY"
    assert report["recorded_difference"]=="40"
    # Change holdout outcomes: selected hypothesis must not change.
    changed=[dict(r,pnl=-r["pnl"]) if i>=80 else r for i,r in enumerate(rows)]
    other=evaluate(changed)
    assert other["hypothesis"]==report["hypothesis"] and other["recorded_difference"]=="-40"
    cross=[dict(r,closed=t+timedelta(hours=81)) if i==79 else r for i,r in enumerate(rows)]
    assert evaluate(cross)["purged_cross_boundary"]==1
    assert evaluate(rows[:5])["status"]=="INSUFFICIENT_SAMPLE"
    assert analyze({"mode":"OBSERVATION_ONLY","positions":[]})["status"]=="NO_DATA"
    print("RIKO_ADAPTIVE_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("selftest","report"))
    p.add_argument("references",nargs="?")
    a=p.parse_args()
    if a.command=="selftest":selftest();return
    if not a.references:p.error("Exported references JSON required")
    with sqlite3.connect((memory.ROOT/"broker_raw.sqlite3").as_uri()+"?mode=ro",uri=True) as db:
        data=reconcile.reconcile(db,reconcile.load_references(Path(a.references)))
    print(json.dumps(analyze(data),ensure_ascii=False,indent=2))
if __name__=="__main__":main()
