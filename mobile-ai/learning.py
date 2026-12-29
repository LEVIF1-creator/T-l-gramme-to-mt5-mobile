#!/usr/bin/env python3
"""Local descriptive analytics and optional Qwen commentary; no execution path."""
import argparse
import json
import os
import tempfile
import urllib.request
from collections import defaultdict
from decimal import Decimal
from pathlib import Path
import memory

os.umask(0o077)
URL="http://127.0.0.1:8087/v1/chat/completions"
MODEL="models/qwen.gguf"

def statistics(db):
    buckets=defaultdict(list)
    for acct,currency,symbol,side,profit,commission,swap,fee in db.execute(
        "SELECT account_alias,currency,symbol,side,profit,commission,swap,fee FROM closed_deals"):
        buckets[(acct,currency,symbol,side)].append(sum(map(Decimal,(profit,commission,swap,fee))))
    result=[]
    for i,((acct,currency,symbol,side),values) in enumerate(sorted(buckets.items()),1):
        n=len(values)
        gains=sum((v for v in values if v>0),Decimal(0))
        losses=-sum((v for v in values if v<0),Decimal(0))
        result.append(dict(group=i,currency=currency,symbol=symbol,original_side=side,
            closing_deals=n,positive=sum(v>0 for v in values),negative=sum(v<0 for v in values),
            flat=sum(v==0 for v in values),recorded_net=str(gains-losses),
            average_recorded=str(((gains-losses)/n).quantize(Decimal("0.0001"))),
            gross_positive=str(gains),gross_negative=str(losses),
            evidence="INSUFFICIENT_SAMPLE" if n<30 else "DESCRIPTIVE_ONLY"))
    return dict(mode="OBSERVATION_ONLY",groups=result,
        status="NO_DATA" if not result else "DESCRIPTIVE_ONLY",
        limitation="Closing deals, not complete trades. Missing costs and non-RIKO deals may distort results. No entry context, predictions or filters.")

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None

ANALYSIS_SYSTEM="Tu expliques des statistiques descriptives. Ne donne aucun ordre, signal, recommandation de trading ou promesse de gain. N\'invente aucune donnée. Réponds en français."

def ask(prompt, system=ANALYSIS_SYSTEM):
    key=(memory.ROOT/"api.key").read_text().strip()
    if len(key)!=64 or any(c not in "0123456789abcdef" for c in key):
        raise ValueError("Invalid local API key")
    body=json.dumps(dict(model=MODEL,temperature=0,max_tokens=120,
        messages=[{"role":"system","content":system},
                  {"role":"user","content":prompt}])).encode()
    req=urllib.request.Request(URL,data=body,headers={"Authorization":"Bearer "+key,"Content-Type":"application/json"})
    opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
    with opener.open(req,timeout=30) as response:
        raw=response.read(65537)
        if len(raw)>65536: raise ValueError("Response too large")
    result=json.loads(raw)["choices"][0]["message"]["content"]
    if not isinstance(result,str) or not result.strip(): raise ValueError("Empty response")
    return result[:2000]

def explain(stats):
    if not stats["groups"]:
        return {"status":"NO_DATA","commentary":"Aucune transaction importée : apprentissage impossible."}
    if len(stats["groups"])>4:
        return {"status":"REPORT_TOO_LARGE","commentary":"Consulter les statistiques locales par groupe."}
    return {"status":"UNVERIFIED_AI_COMMENTARY","commentary":ask(
        "Explique ces chiffres, sans extrapolation. Les transactions ne sont pas forcément celles de RIKO : "+json.dumps(stats,ensure_ascii=False))}

def classify_test(response):
    return "PASS" if response.strip()=="RIKO_OK" else "FAIL"

def selftest():
    assert classify_test("RIKO_OK\n")=="PASS"
    assert classify_test("Je suis désolé, mais je ne peux pas vous aider avec ça.")=="FAIL"
    assert classify_test("RIKO_OK plus du texte")=="FAIL"
    with tempfile.TemporaryDirectory() as d:
        with memory.dbopen(Path(d)/"synthetic.db") as db:
            assert statistics(db)["status"]=="NO_DATA"
            assert explain(statistics(db))["status"]=="NO_DATA"
            row=dict(zip(memory.FIELDS,("TEST","D1","P1","XAUUSD.s","BUY","2026-01-01T10:00:00Z","USD","0.01","5","-0.2","0","0")))
            memory.ingest(db,[row,dict(row,deal_id="D2",profit="-2",commission="0"),
                dict(row,deal_id="D3",side="SELL",profit="3",commission="0"),
                dict(row,account_alias="OTHER",deal_id="D1",currency="EUR")])
            groups=statistics(db)["groups"]
            assert len(groups)==3
            group=next(g for g in groups if g["currency"]=="USD" and g["original_side"]=="BUY")
            assert group["recorded_net"]=="2.8" and group["positive"]==1 and group["negative"]==1
            assert group["evidence"]=="INSUFFICIENT_SAMPLE"
            assert "account_alias" not in group
    print("RIKO_LEARNING_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=("selftest","report","api-test","explain"))
    a=p.parse_args()
    if a.command=="selftest": selftest(); return
    if a.command=="api-test":
        try:
            response=ask("Écris uniquement RIKO_OK.", system="Test technique de communication. Réponds exactement avec le texte demandé.")
            print("RIKO_AI_API=PASS")
            print("RIKO_AI_INSTRUCTION_TEST="+classify_test(response))
            print("TEST_RESPONSE:",response)
            if classify_test(response)!="PASS": raise SystemExit(2)
        except Exception as e:
            print("RIKO_AI_API=FAIL",type(e).__name__)
            raise SystemExit(1)
        return
    with memory.dbopen(memory.ROOT/"memory.sqlite3") as db:
        stats=statistics(db)
    if a.command=="explain":
        try: print(json.dumps(explain(stats),ensure_ascii=False,indent=2))
        except Exception as e:
            print("RIKO_AI_EXPLAIN=FAIL",type(e).__name__)
            raise SystemExit(1)
    else: print(json.dumps(stats,ensure_ascii=False,indent=2))
if __name__=="__main__":main()
