#!/usr/bin/env python3
"""Read-only account-wide gold deal archive, isolated from the copier and its learning ledger."""
import argparse
import getpass
import json
import os
import re
import sqlite3
import subprocess
import tempfile
import time
from pathlib import Path
import memory
import watchdog
os.umask(0o077)

def archive(db, payload):
    account=payload["account"]
    currency=payload["currency"]
    deals=payload["deals"]
    if not re.fullmatch(r"[a-f0-9]{64}",account) or not re.fullmatch(r"[A-Z]{3}",currency):
        raise ValueError("Invalid account or currency")
    if not isinstance(deals,list) or len(deals)>100000 or payload["all_count"]<len(deals):
        raise ValueError("Invalid history")
    db.execute("CREATE TABLE IF NOT EXISTS broker_raw (account TEXT NOT NULL, ticket TEXT NOT NULL, currency TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(account,ticket))")
    db.execute("CREATE TABLE IF NOT EXISTS account_links (account TEXT PRIMARY KEY, journal_account TEXT NOT NULL UNIQUE)")
    db.execute("CREATE TABLE IF NOT EXISTS opening_tags (account TEXT NOT NULL,ticket TEXT NOT NULL,tag TEXT NOT NULL,PRIMARY KEY(account,ticket))")
    journal=payload.get("journal_account")
    tags=payload.get("opening_tags",{})
    if journal is not None and not re.fullmatch(r"[a-f0-9]{64}",journal):
        raise ValueError("Invalid journal account")
    if not isinstance(tags,dict) or not set(tags).issubset({d["ticket"] for d in deals}):
        raise ValueError("Invalid opening tags")
    added=0
    with db:
        if journal is not None:
            db.execute("INSERT OR IGNORE INTO account_links VALUES (?,?)",(account,journal))
            if db.execute("SELECT journal_account FROM account_links WHERE account=?",(account,)).fetchone()!=(journal,):
                raise ValueError("Conflicting journal account")
        for ticket,tag in tags.items():
            if not re.fullmatch(r"RIKO-[a-f0-9]{20}",tag):
                raise ValueError("Invalid opening tag")
            db.execute("INSERT OR IGNORE INTO opening_tags VALUES (?,?,?)",(account,ticket,tag))
            if db.execute("SELECT tag FROM opening_tags WHERE account=? AND ticket=?",(account,ticket)).fetchone()!=(tag,):
                raise ValueError("Conflicting opening tag")
        for deal in deals:
            if not re.fullmatch(r"[1-9][0-9]*",deal["ticket"]) or deal["symbol"]!="XAUUSD.s":
                raise ValueError("Invalid deal")
            raw=json.dumps(deal,sort_keys=True,separators=(",",":"),allow_nan=False)
            old=db.execute("SELECT currency,payload FROM broker_raw WHERE account=? AND ticket=?",(account,deal["ticket"])).fetchone()
            if old:
                if old!=(currency,raw): raise ValueError("Conflicting deal; review required")
                continue
            db.execute("INSERT INTO broker_raw VALUES (?,?,?,?)",(account,deal["ticket"],currency,raw))
            added+=1
    total=db.execute("SELECT COUNT(*) FROM broker_raw").fetchone()[0]
    return {"returned_account_deals":payload["all_count"],"returned_gold_deals":len(deals),"new_raw_deals":added,"total_archived":total,"ownership":"UNATTRIBUTED","mode":"READ_ONLY","fee":"NOT_PROVIDED"}

def selftest():
    with tempfile.TemporaryDirectory() as d:
        with sqlite3.connect(Path(d)/"test.db") as db:
            p={"account":"a"*64,"currency":"USD","all_count":1,"deals":[{"ticket":"1","symbol":"XAUUSD.s","profit":1}]}
            assert archive(db,p)["new_raw_deals"]==1
            assert archive(db,p)["new_raw_deals"]==0
            try: archive(db,dict(p,deals=[dict(p["deals"][0],profit=2)]))
            except ValueError: pass
            else: raise AssertionError("conflict accepted")
            assert archive(db,p)["total_archived"]==1
    print("RIKO_CAPTURE_SELFTEST=PASS")

def capture(binary, credentials):
    env=dict(os.environ,RIKO_HISTORY_LOCAL="1")
    run=subprocess.run([binary,"-test.v","-test.run","^TestMobileHistoryCapture$","-test.timeout=90s"],input=credentials,text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE,env=env,timeout=100)
    if run.returncode:
        # Never forward broker errors or raw output to the terminal.
        raise RuntimeError("Broker history read failed")
    lines=[x[len("RIKO_CAPTURE_JSON="):] for x in run.stdout.splitlines() if x.startswith("RIKO_CAPTURE_JSON=")]
    if len(lines)!=1 or len(lines[0])>40000000: raise ValueError("Capture payload missing or oversized")
    return json.loads(lines[0])

def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=["selftest","once","watch"])
    p.add_argument("binary",nargs="?")
    a=p.parse_args()
    if a.command=="selftest": selftest(); return
    if not a.binary:p.error("capture binary required")
    login=input("Numéro du compte MT5 : ").strip()
    password=getpass.getpass("Mot de passe MT5 (masqué) : ")
    server=input("Serveur MT5 : ").strip()
    host=input("Hôte TLS confirmé : ").strip()
    if not all((login,password,server,host)) or any("\n" in x or "\r" in x for x in (login,password,server,host)):
        p.error("Invalid input")
    credentials="\n".join((login,password,server,host))+"\n"
    del password,login,server,host
    memory.ROOT.mkdir(parents=True,exist_ok=True)
    watchdog.heartbeat(memory.ROOT,"STARTING")
    try:
        while True:
            try:
                payload=capture(a.binary,credentials)
                with sqlite3.connect(memory.ROOT/"broker_raw.sqlite3") as db:
                    print("RIKO_CAPTURE="+json.dumps(archive(db,payload)),flush=True)
                watchdog.heartbeat(memory.ROOT,"OK")
            except Exception as e:
                watchdog.heartbeat(memory.ROOT,"FAIL")
                print("RIKO_CAPTURE=FAIL "+type(e).__name__,flush=True)
                if a.command=="once":raise SystemExit(1)
            if a.command=="once":return
            print("Observation uniquement. Nouvelle lecture dans 2 heures. CTRL+C pour arrêter.",flush=True)
            time.sleep(7200)
    except KeyboardInterrupt:
        watchdog.heartbeat(memory.ROOT,"STOPPED")
        print("\nRIKO_CAPTURE=STOPPED")
    finally:
        del credentials
if __name__=="__main__":main()
