#!/usr/bin/env python3
"""RIKO Guardian: local retrospective alerts. Never controls the trading copier."""
import argparse
import json
import sqlite3
from collections import defaultdict
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path
import memory
import patterns
import reconcile

def positive_limit(value):
    if value is None:
        return None
    d=Decimal(str(value))
    if not d.is_finite() or d<=0:
        raise ValueError("Threshold must be finite and positive")
    return d

def assess(report, now, currency=None, daily_loss=None, decline=None, streak=None):
    if report.get("mode")!="OBSERVATION_ONLY" or now.utcoffset() is None:
        raise ValueError("Invalid report or date")
    now=now.astimezone(timezone.utc)
    daily_loss=positive_limit(daily_loss)
    decline=positive_limit(decline)
    if streak is not None and (type(streak) is not int or streak<1):
        raise ValueError("Invalid streak threshold")
    if (daily_loss is not None or decline is not None) and not currency:
        raise ValueError("Specify the currency for monetary thresholds")
    buckets=defaultdict(list)
    seen=set()
    for r in report["positions"]:
        if r["status"]!="MATCHED_CLOSED_CANDIDATE":
            raise ValueError("Unexpected candidate")
        key=(r["account"],r["source"])
        if key in seen:raise ValueError("Duplicate candidate")
        seen.add(key)
        t=patterns.dt(r["closed_at"])
        if t>now:raise ValueError("Future close time")
        v=Decimal(r["recorded_result_excluding_unavailable_fees"])
        if not v.is_finite():raise ValueError("Invalid amount")
        buckets[(r["account"],r["currency"])].append((t,v))
    groups=[]
    for i,((account,ccy),rows) in enumerate(sorted(buckets.items()),1):
        # Aggregate identical close times: no invented ordering of simultaneous closes.
        batches=defaultdict(lambda:Decimal(0))
        for t,v in rows:batches[t]+=v
        running=peak=max_decline=Decimal(0)
        consecutive=0
        for t,v in sorted(batches.items()):
            running+=v
            peak=max(peak,running)
            max_decline=max(max_decline,peak-running)
            consecutive=consecutive+1 if v<0 else 0
        daily=sum((v for t,v in rows if t.date()==now.date()),Decimal(0))
        alerts=[]
        if ccy==currency and daily_loss is not None and daily<=-daily_loss:alerts.append("RECORDED_DAILY_LOSS_THRESHOLD")
        if ccy==currency and decline is not None and max_decline>=decline:alerts.append("RECORDED_DECLINE_THRESHOLD")
        if streak is not None and consecutive>=streak:alerts.append("CONSECUTIVE_NEGATIVE_CLOSE_BATCHES")
        groups.append(dict(account_group=i,currency=ccy,matched_candidates=len(rows),
            today_candidates=sum(t.date()==now.date() for t,v in rows),
            today_recorded_result=str(daily),recorded_total=str(running),
            max_recorded_cumulative_decline=str(max_decline),
            consecutive_negative_close_batches=consecutive,alerts=alerts))
    pending={k:v for k,v in report.get("counts",{}).items() if k!="MATCHED_CLOSED_CANDIDATE" and v}
    status="NO_DATA" if not groups else "REVIEW_REQUIRED" if pending or any(g["alerts"] for g in groups) else "OBSERVATION_ONLY"
    return dict(mode="OBSERVATION_ONLY",status=status,utc_day=now.date().isoformat(),
        reconciliation_status=report.get("status"),excluded_or_pending=pending,
        thresholds=dict(currency=currency,daily_loss=str(daily_loss) if daily_loss is not None else None,
            decline=str(decline) if decline is not None else None,streak=streak),
        groups=groups,
        limitation="Matched historical candidates only, not account equity or real-time risk. Results assigned to final closing date; missing fees, unmatched and open positions excluded. Alerts are retrospective, not stop orders or automatic protection.")

def selftest():
    from copy import deepcopy
    now=datetime(2026,1,2,12,tzinfo=timezone.utc)
    r=dict(account="a"*64,source="b"*64,currency="USD",closed_at="2026-01-02T09:00:00+00:00",
        recorded_result_excluding_unavailable_fees="4",status="MATCHED_CLOSED_CANDIDATE")
    empty=dict(mode="OBSERVATION_ONLY",status="NO_MATCHED_CLOSED_CANDIDATES",positions=[],counts={})
    assert assess(empty,now)["status"]=="NO_DATA"
    rows=[r,dict(r,source="c"*64,closed_at="2026-01-02T10:00:00+00:00",recorded_result_excluding_unavailable_fees="-3"),
        dict(r,source="d"*64,closed_at="2026-01-02T11:00:00+00:00",recorded_result_excluding_unavailable_fees="-5"),
        dict(r,source="e"*64,account="f"*64,currency="EUR",recorded_result_excluding_unavailable_fees="-100")]
    report=dict(empty,positions=rows)
    g=assess(report,now,currency="USD",daily_loss="4",decline="8",streak=2)
    assert g["status"]=="REVIEW_REQUIRED"
    usd=next(x for x in g["groups"] if x["currency"]=="USD")
    eur=next(x for x in g["groups"] if x["currency"]=="EUR")
    assert usd["today_recorded_result"]=="-4" and usd["max_recorded_cumulative_decline"]=="8"
    assert len(usd["alerts"])==3 and not eur["alerts"]
    assert assess(report,now)["status"]=="OBSERVATION_ONLY"
    assert assess(dict(report,counts={"HISTORY_NOT_FOUND":1}),now)["status"]=="REVIEW_REQUIRED"
    try:assess(dict(report,positions=[r,deepcopy(r)]),now)
    except ValueError:pass
    else:raise AssertionError("Duplicate accepted")
    try:assess(report,now,daily_loss="5")
    except ValueError:pass
    else:raise AssertionError("Unspecified currency accepted")
    print("RIKO_GUARDIAN_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("selftest","report"))
    p.add_argument("references",nargs="?")
    p.add_argument("--currency")
    p.add_argument("--daily-loss")
    p.add_argument("--decline")
    p.add_argument("--streak",type=int)
    a=p.parse_args()
    if a.command=="selftest":selftest();return
    if not a.references:p.error("Exported references JSON required")
    with sqlite3.connect((memory.ROOT/"broker_raw.sqlite3").as_uri()+"?mode=ro",uri=True) as db:
        data=reconcile.reconcile(db,reconcile.load_references(Path(a.references)))
    print(json.dumps(assess(data,datetime.now(timezone.utc),a.currency,a.daily_loss,a.decline,a.streak),ensure_ascii=False,indent=2))
if __name__=="__main__":main()
