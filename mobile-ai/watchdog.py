"""Local component health report. No trading actions or restart."""
import argparse
import json
import os
import tempfile
import time
from pathlib import Path
import memory
import learning

def heartbeat(root,state,now=None):
    root.mkdir(parents=True,exist_ok=True)
    fd,path=tempfile.mkstemp(dir=root,prefix=".heartbeat-")
    try:
        with os.fdopen(fd,"w") as f:
            json.dump({"state":state,"time":time.time() if now is None else now},f)
        os.replace(path,root/"collector-health.json")
    finally:
        if os.path.exists(path):os.unlink(path)

def collector(root,now):
    try:
        d=json.loads((root/"collector-health.json").read_text())
        age=now-float(d["time"])
        if not 0<=age<=7500:return "STALE_OR_CLOCK_CHANGED"
        return {"OK":"LAST_READ_OK","FAIL":"LAST_READ_FAILED","STOPPED":"STOPPED","STARTING":"STARTING"}.get(d["state"],"UNKNOWN")
    except (OSError,ValueError,KeyError,TypeError):return "UNKNOWN"

def report():
    try:
        ai="RESPONDING" if learning.ask("Écris uniquement RIKO_OK.",system="Réponds exactement avec le texte demandé.").strip()=="RIKO_OK" else "RESPONSE_MISMATCH"
    except Exception:ai="UNAVAILABLE"
    return {"collector":collector(memory.ROOT,time.time()),"ai":ai,"copier":"NOT_OBSERVABLE_FROM_TERMUX","mode":"OBSERVATION_ONLY","note":"Last read is not proof of continuous connectivity. Check copier status in Android."}

def selftest():
    with tempfile.TemporaryDirectory() as d:
        p=Path(d)
        assert collector(p,100)=="UNKNOWN"
        heartbeat(p,"OK",100)
        assert collector(p,200)=="LAST_READ_OK"
        assert collector(p,8000)=="STALE_OR_CLOCK_CHANGED"
        heartbeat(p,"FAIL",200)
        assert collector(p,201)=="LAST_READ_FAILED"
        heartbeat(p,"STOPPED",201)
        assert collector(p,202)=="STOPPED"
    print("RIKO_WATCHDOG_SELFTEST=PASS")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=["selftest","report"])
    if p.parse_args().command=="selftest":selftest()
    else:print(json.dumps(report(),indent=2))
