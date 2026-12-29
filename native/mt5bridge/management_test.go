package mt5bridge

import (
 "context"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)
type managementFake struct{
 *fakeTrade
 deals []mtapi.Deal
}
func(f *managementFake) Deals(context.Context,time.Time,time.Time)([]mtapi.Deal,error){return f.deals,nil}
func managementFixture(action string)(*executionSession,*managementFake,*managementFake,tradeIntent,string){
 before,b,i:=fixture()
 original:=i.sourceID
 i.sourceID=strings.Repeat("b",64);i.action=action;i.ticket=23
 before.positions[0].Comment="RIKO-"+original[:20]
 after,_,_:=fixture()
 after.positions=append([]mtapi.Position(nil),before.positions...)
 a:=&managementFake{fakeTrade:before}
 z:=&managementFake{fakeTrade:after}
 s:=newExecutionSession(a,b)
 reads:=0
 s.freshManage=func(context.Context)(managementClient,func(),error){
  reads++;if reads==1{return a,func(){},nil}
  return z,func(){},nil
 }
 return s,a,z,i,original
}
func TestManagementDispatchAndConfirmation(t *testing.T){
 for _,action:=range []string{"MODIFY","BREAK_EVEN","CLOSE"}{
  t.Run(action,func(t *testing.T){
   s,a,z,i,id:=managementFixture(action)
   switch action{
   case "MODIFY":z.positions[0].SL=i.sl;z.positions[0].TP=i.tp
   case "BREAK_EVEN":z.positions[0].SL=a.positions[0].Price
   case "CLOSE":z.positions=nil;z.deals=[]mtapi.Deal{{Ticket:99,Order:a.result.Order,Position:i.ticket,Symbol:i.symbol,Entry:mtapi.DealEntryOut,Volume:a.positions[0].Volume,Time:time.Now()}}
   }
   o,e:=s.manage(id,i)
   if e!=nil||o.state!="MANAGEMENT_CONFIRMED"||a.calls!=1{t.Fatalf("%+v %v",o,e)}
   if o,_=s.manage(id,i);o.state!="NOT_SENT"||a.calls!=1{t.Fatal("duplicate sent")}
  })
 }
}
func TestManagementFailClosed(t *testing.T){
 s,a,_,i,id:=managementFixture("CLOSE")
 a.positions[0].Comment=""
 if o,_:=s.manage(id,i);o.state!="NOT_SENT"||a.calls!=0{t.Fatal("manual position touched")}
 s,a,_,i,id=managementFixture("PARTIAL")
 if o,_:=s.manage(id,i);o.state!="NOT_SENT"||a.calls!=0{t.Fatal("unqualified partial sent")}
 s,a,_,i,id=managementFixture("CLOSE")
 if o,_:=s.manage(id,i);o.state!="SUBMISSION_UNKNOWN"||a.calls!=1||!s.stopped{t.Fatal("unconfirmed close treated as success")}
 i.sourceID=strings.Repeat("c",64)
 if o,_:=s.manage(id,i);o.state!="NOT_SENT"||a.calls!=1{t.Fatal("continued after uncertainty")}
 s,a,z,i,id:=managementFixture("CLOSE");z.positions=nil
 if o,_:=s.manage(id,i);o.state!="SUBMISSION_UNKNOWN"||a.calls!=1{t.Fatal("absence alone proved close")}
 s,a,_,i,id=managementFixture("MODIFY");s.stop()
 if o,_:=s.manage(id,i);o.state!="NOT_SENT"||a.calls!=0{t.Fatal("sent after STOP")}
}
