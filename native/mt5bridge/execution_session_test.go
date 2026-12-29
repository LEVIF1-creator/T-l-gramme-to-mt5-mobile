package mt5bridge
import (
 "context"
 "encoding/json"
 "errors"
 "strings"
 "testing"
)
func TestExecutionSession(t *testing.T){
 f,b,i:=fixture();s:=newExecutionSession(f,b)
 w:=wireIntent{Action:i.action,Side:i.side,Kind:i.kind,Symbol:i.symbol,SourceID:i.sourceID,Volume:i.volume,Entry:i.entry,SL:i.sl,TP:i.tp,Timestamp:i.timestamp.UnixMilli()}
 raw,_:=json.Marshal(w)
 got,e:=s.submitJSON(string(raw))
 if e!=nil||!strings.Contains(got,"\"state\":\"ACKNOWLEDGED\"")||f.calls!=1{t.Fatalf("dispatch failed: %s %v",got,e)}
 got,e=s.submitJSON(string(raw))
 if e!=nil||!strings.Contains(got,"\"state\":\"NOT_SENT\"")||f.calls!=1{t.Fatal("duplicate sent")}
 s.stop();i.sourceID=strings.Repeat("b",64)
 if o,e:=s.submit(i);e==nil||o.state!="NOT_SENT"||f.calls!=1{t.Fatal("stop failed")}
}
func TestExecutionSessionUnknownStops(t *testing.T){
 f,b,i:=fixture();f.fail=errors.New("disconnect")
 s:=newExecutionSession(f,b)
 o,_:=s.submit(i);if o.state!="SUBMISSION_UNKNOWN"{t.Fatal(o)}
 i.sourceID=strings.Repeat("c",64)
 if o,e:=s.submit(i);e==nil||o.state!="NOT_SENT"||f.calls!=1{t.Fatal("uncertain request did not stop session")}
}
func TestExecutionSessionCancellation(t *testing.T){
 f,b,i:=fixture();s:=newExecutionSession(f,b);s.stop()
 if s.ctx.Err()!=context.Canceled{t.Fatal("context not canceled")}
 if _,err:=s.submit(i);err==nil||f.calls!=0{t.Fatal("sent after stop")}
 if ExecutionCapability()!="LOCKED_PENDING_BROKER_AND_DEVICE_QUALIFICATION"{t.Fatal("live mode unexpectedly enabled")}
}
