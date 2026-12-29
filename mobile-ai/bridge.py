"""Authenticated loopback analytics bridge. No order endpoints."""
import argparse
import hmac
import json
import os
import secrets
import sqlite3
import tempfile
from http.server import HTTPServer, BaseHTTPRequestHandler
from datetime import datetime, timezone
import memory, reconcile, patterns, guardian, adaptive, watchdog, learning

def analyze(obj, root):
    if not isinstance(obj,dict) or obj.get("schema")!="RIKO_OPENING_REFERENCES_V1" or not isinstance(obj.get("rows"),list) or len(obj["rows"])>20000:
        raise ValueError("Invalid references")
    if not (root/"broker_raw.sqlite3").exists():
        return {"status":"CAPTURE_REQUIRED","mode":"OBSERVATION_ONLY"}
    with sqlite3.connect((root/"broker_raw.sqlite3").as_uri()+"?mode=ro",uri=True) as db:
        data=reconcile.reconcile(db,obj["rows"])
    summary=patterns.analyze(data)
    ai={"status":"NO_DATA"}
    if data["positions"]:
        try:
            prompt="Explique uniquement ces statistiques historiques, sans recommandation ni extrapolation : "+json.dumps(summary,ensure_ascii=False)[:1800]
            ai={"status":"UNVERIFIED_AI_COMMENTARY","text":learning.ask(prompt)}
        except Exception:
            ai={"status":"AI_UNAVAILABLE"}
    return {"status":data["status"],"mode":"OBSERVATION_ONLY","counts":data["counts"],"ai":ai,
            "patterns":summary,"guardian":guardian.assess(data,datetime.now(timezone.utc)),
            "adaptive":adaptive.analyze(data),"collector":watchdog.collector(root,datetime.now(timezone.utc).timestamp())}

def handler(key,root):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self,*args):pass
        def do_POST(self):
            self.connection.settimeout(10)
            if self.path!="/v1/report" or not hmac.compare_digest(self.headers.get("Authorization",""),"Bearer "+key):
                self.send_error(403);return
            try:
                n=int(self.headers.get("Content-Length","0"))
                if not 0<n<=10000000:raise ValueError()
                result=analyze(json.loads(self.rfile.read(n)),root)
                body=json.dumps(result,ensure_ascii=False).encode()
                if len(body)>2000000:raise ValueError()
            except Exception:
                self.send_error(422);return
            self.send_response(200);self.send_header("Content-Type","application/json")
            self.send_header("Content-Length",str(len(body)));self.end_headers();self.wfile.write(body)
    return Handler

def selftest():
    with tempfile.TemporaryDirectory() as d:
        from pathlib import Path
        assert analyze({"schema":"RIKO_OPENING_REFERENCES_V1","rows":[]},Path(d))["status"]=="CAPTURE_REQUIRED"
        try:analyze({},Path(d))
        except ValueError:pass
        else:raise AssertionError()
    print("RIKO_BRIDGE_SELFTEST=PASS")

def main():
    p=argparse.ArgumentParser();p.add_argument("command",choices=["selftest","serve"]);a=p.parse_args()
    if a.command=="selftest":selftest();return
    os.umask(0o077);memory.ROOT.mkdir(parents=True,exist_ok=True)
    path=memory.ROOT/"bridge.key"
    try:
        with path.open("x") as f:f.write(secrets.token_hex(32))
    except FileExistsError:pass
    key=path.read_text().strip()
    if len(key)!=64 or any(c not in "0123456789abcdef" for c in key):raise ValueError("Invalid key")
    print("RIKO bridge listening on 127.0.0.1:8088; key in bridge.key",flush=True)
    HTTPServer(("127.0.0.1",8088),handler(key,memory.ROOT)).serve_forever()
if __name__=="__main__":main()
