package mt5bridge
import(
 "context"
 "errors"
 "strings"
 "testing"
 "time"
 "github.com/voorz/mtapi"
)
type cancelPendingFake struct{
 *managementFake
 pending []mtapi.RikoPendingEvidence
 history []mtapi.RikoHistoryOrderEvidence
 readErr error
 ref *mtapi.OrderRef
}
func(f *cancelPendingFake) RikoReadTradingEvidence(context.Context)([]mtapi.Position,[]mtapi.RikoPendingEvidence,error){return f.positions,f.pending,f.readErr}
func(f *cancelPendingFake) RikoReadHistoryOrderEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,[]mtapi.RikoHistoryOrderEvidence,error){return f.deals,f.history,f.readErr}
func(f *cancelPendingFake) CancelOrder(_ context.Context,t int64,ref *mtapi.OrderRef)(mtapi.TradeResult,error){f.ref=ref;return f.call("CANCEL")}
func TestPendingCancel(t *testing.T){
 for _,name:=range []string{"confirmed","manual","wrong account","partial fill","wrong ticket","read failure","history missing","still pending","filled","wrong history","timeout","stopped"}{t.Run(name,func(t *testing.T){
  f,b,i:=fixture();f.positions=nil;f.orders=nil;b.livePilot=true
  original:=i.sourceID;i.sourceID=strings.Repeat("b",64);i.action="CANCEL";i.kind="LIMIT";i.ticket=77;i.entry=1.099;i.originalTimestamp=time.Now().Add(-time.Minute)
  good:=mtapi.RikoPendingEvidence{Ticket:77,Symbol:i.symbol,Type:2,VolumeRaw:1000000,RemainingRaw:1000000,Price:i.entry,State:1,Comment:"RIKO-"+original[:20]}
  a:=&cancelPendingFake{managementFake:&managementFake{fakeTrade:f},pending:[]mtapi.RikoPendingEvidence{good}}
  g,_,_:=fixture();g.positions=nil;g.orders=nil
  z:=&cancelPendingFake{managementFake:&managementFake{fakeTrade:g},history:[]mtapi.RikoHistoryOrderEvidence{{Ticket:77,Symbol:i.symbol,Type:2,State:2,Setup:i.originalTimestamp.Unix(),Done:time.Now().Unix(),VolumeRaw:1000000,RemainingRaw:1000000,Price:i.entry,Comment:good.Comment}}}
  s:=newExecutionSession(a,b)
  reads:=0;s.freshManage=func(context.Context)(managementClient,func(),error){reads++;if reads==1{return a,func(){},nil};return z,func(){},nil}
  switch name{
  case "manual":a.pending[0].Comment="manual"
  case "wrong account":a.account.Login++
  case "partial fill":a.pending[0].RemainingRaw=500000
  case "wrong ticket":i.ticket=78
  case "read failure":a.readErr=errors.New("read error")
  case "history missing":z.history=nil
  case "still pending":z.pending=[]mtapi.RikoPendingEvidence{good}
  case "filled":z.history[0].State=4
  case "wrong history":z.history[0].Comment="manual"
  case "timeout":a.fail=errors.New("timeout")
  case "stopped":s.stop()
  }
  o,_:=s.cancelPending(original,i)
  want,calls:="SUBMISSION_UNKNOWN",1
  switch name{
  case "confirmed":want="MANAGEMENT_CONFIRMED"
  case "manual","wrong account","partial fill","wrong ticket","read failure","stopped":want="NOT_SENT";calls=0
  }
  if o.state!=want||a.calls!=calls{t.Fatalf("%+v calls=%d want %s/%d",o,a.calls,want,calls)}
  if calls==1&&(a.ref==nil||a.ref.Symbol!=good.Symbol||a.ref.Type!=2||a.ref.Volume!=.01){t.Fatal("unverified order ref")}
  if want=="SUBMISSION_UNKNOWN"&&!s.stopped{t.Fatal("continued after uncertain cancellation")}
  if _,_=s.cancelPending(original,i);a.calls!=calls{t.Fatal("duplicate cancellation")}
 })}
}
