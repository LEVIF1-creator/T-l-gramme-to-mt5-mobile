package mt5bridge
import(
 "context"
 "errors"
 "strings"
 "testing"
 "github.com/voorz/mtapi"
)
type pendingReadFake struct{
 *fakeTrade
 pending []mtapi.RikoPendingEvidence
 err error
}
func(f *pendingReadFake) RikoReadPendingEvidence(context.Context)([]mtapi.RikoPendingEvidence,error){return f.pending,f.err}
func(f *pendingReadFake) RikoReadTradingEvidence(context.Context)([]mtapi.Position,[]mtapi.RikoPendingEvidence,error){return f.positions,f.pending,f.err}
func TestPendingIdentity(t *testing.T){
 id:=strings.Repeat("a",64)
 for _,x:=range []struct{side,kind string;typ uint32}{{"BUY","LIMIT",2},{"SELL","LIMIT",3},{"BUY","STOP",4},{"SELL","STOP",5}}{
  t.Run(x.side+x.kind,func(t *testing.T){
   good:=mtapi.RikoPendingEvidence{Ticket:77,Symbol:"XAUUSD.s",Type:x.typ,VolumeRaw:1000000,RemainingRaw:1000000,Price:3000,Comment:"RIKO-"+id[:20]}
   prove:=func(orders []mtapi.RikoPendingEvidence,positions []mtapi.Position)bool{
    p,e:=ownedPending(orders,positions,id,good.Symbol,x.side,x.kind,77,3000,.01)
    return e==nil&&p.State=="PENDING_IDENTITY_CONFIRMED"
   }
   if !prove([]mtapi.RikoPendingEvidence{good},nil){t.Fatal("valid pending identity refused")}
   if prove(nil,nil)||prove([]mtapi.RikoPendingEvidence{good,good},nil)||prove([]mtapi.RikoPendingEvidence{good},[]mtapi.Position{{Symbol:good.Symbol}}){t.Fatal("ambiguous pending accepted")}
   for _,change:=range []func(*mtapi.RikoPendingEvidence){
    func(o *mtapi.RikoPendingEvidence){o.Comment="manual"},func(o *mtapi.RikoPendingEvidence){o.Ticket++},
    func(o *mtapi.RikoPendingEvidence){o.Symbol="EURUSD"},func(o *mtapi.RikoPendingEvidence){o.Type=7},
    func(o *mtapi.RikoPendingEvidence){o.RemainingRaw/=2},func(o *mtapi.RikoPendingEvidence){o.VolumeRaw*=2},
    func(o *mtapi.RikoPendingEvidence){o.Price++},func(o *mtapi.RikoPendingEvidence){o.PositionID=123},
   }{bad:=good;change(&bad);if prove([]mtapi.RikoPendingEvidence{bad},nil){t.Fatal("incorrect pending evidence accepted")}}
  })
 }
}
func TestPendingReadBinding(t *testing.T){
 f,b,i:=fixture();f.positions=nil
 g:=&pendingReadFake{fakeTrade:f,pending:[]mtapi.RikoPendingEvidence{{Ticket:77,Symbol:i.symbol,Type:2,VolumeRaw:1000000,RemainingRaw:1000000,Price:1.099,Comment:"RIKO-"+i.sourceID[:20]}}}
 p,e:=readPendingIdentity(context.Background(),g,b,i.sourceID,i.symbol,"BUY","LIMIT",77,1.099,.01)
 if e!=nil||p.State!="PENDING_IDENTITY_CONFIRMED"||f.calls!=0{t.Fatal("read-only reconciliation failed")}
 g.err=errors.New("unavailable")
 if _,e=readPendingIdentity(context.Background(),g,b,i.sourceID,i.symbol,"BUY","LIMIT",77,1.099,.01);e==nil{t.Fatal("read failure ignored")}
 g.err=nil;f.account.Login++
 if _,e=readPendingIdentity(context.Background(),g,b,i.sourceID,i.symbol,"BUY","LIMIT",77,1.099,.01);e==nil{t.Fatal("wrong account accepted")}
 if f.calls!=0{t.Fatal("read-only path sent an order")}
}

func TestPendingProtection(t *testing.T){
 for _,side:=range []string{"BUY","SELL"}{
  sl,tp:=2990.0,3010.0;if side=="SELL"{sl,tp=tp,sl}
  p:=pendingEvidence{State:"PENDING_IDENTITY_CONFIRMED",Side:side,Entry:3000,SL:sl,TP:tp,OrderState:1}
  if verifyPendingProtection(p,sl,tp).State!="PENDING_PROTECTED"{t.Fatal("matching protection rejected")}
  for _,change:=range []func(*pendingEvidence){
   func(x *pendingEvidence){x.SL=0},func(x *pendingEvidence){x.TP=0},
   func(x *pendingEvidence){x.SL++},func(x *pendingEvidence){x.TP++},
   func(x *pendingEvidence){x.OrderState=3},
  }{bad:=p;change(&bad);if verifyPendingProtection(bad,sl,tp).State!="PENDING_PROTECTION_UNCONFIRMED"{t.Fatal("incorrect protection accepted")}}
  if verifyPendingProtection(p,tp,sl).State!="PENDING_PROTECTION_UNCONFIRMED"{t.Fatal("reversed protection accepted")}
 }
}
