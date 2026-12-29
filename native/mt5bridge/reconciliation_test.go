package mt5bridge

import(
 "context"
 "strings"
 "testing"

 "github.com/voorz/mtapi"
)
func TestOwnedPositionEvidence(t *testing.T){
 f,b,i:=fixture()
 id:=i.sourceID
 p:=mtapi.Position{Ticket:23,Symbol:i.symbol,Type:mtapi.TypeBuy,Price:1.1001,Volume:0.01,SL:1.095,TP:1.11,Comment:"RIKO-"+id[:20]}
 cases:=[]struct{name string;pos []mtapi.Position;side string;ticket int64;want string}{
  {"exact",[]mtapi.Position{p},"BUY",23,"OPEN_CONFIRMED"},
  {"missing",nil,"BUY",23,"UNCONFIRMED"},
  {"wrong ticket",[]mtapi.Position{p},"BUY",24,"UNCONFIRMED"},
  {"wrong side",[]mtapi.Position{p},"SELL",23,"UNCONFIRMED"},
  {"duplicate",[]mtapi.Position{p,p},"BUY",23,"UNCONFIRMED"},
  {"manual position",[]mtapi.Position{{Ticket:23,Symbol:i.symbol,Type:mtapi.TypeBuy,Price:1.1,Volume:0.01,SL:1.095,TP:1.11}},"BUY",23,"UNCONFIRMED"},
  {"missing protection",[]mtapi.Position{{Ticket:23,Symbol:i.symbol,Type:mtapi.TypeBuy,Price:1.1,Volume:0.01,SL:0,TP:1.11,Comment:p.Comment}},"BUY",23,"OWNED_UNPROTECTED"},
 }
 for _,c:=range cases{t.Run(c.name,func(t *testing.T){
  f.positions=c.pos
  got,e:=readOpening(context.Background(),f,b,id,i.symbol,c.side,c.ticket)
  if e!=nil||got.State!=c.want{t.Fatalf("%+v %v",got,e)}
 })}
 f.account.Login++
 if _,e:=readOpening(context.Background(),f,b,id,i.symbol,"BUY",23);e==nil{t.Fatal("cross-account evidence accepted")}
}
func TestFreshReconciliation(t *testing.T){
 f,b,i:=fixture()
 s:=newExecutionSession(f,b)
 f.positions=[]mtapi.Position{{Ticket:23,Symbol:i.symbol,Type:mtapi.TypeBuy,Price:1.1,Volume:.01,SL:1.095,TP:1.11,Comment:"RIKO-"+i.sourceID[:20]}}
 calls,closes:=0,0
 s.freshRead=func(context.Context)(positionReader,func(),error){calls++;return f,func(){closes++},nil}
 got,e:=s.reconcileOpening(i.sourceID,i.symbol,"BUY",23)
 if e!=nil||!strings.Contains(got,"\"state\":\"OPEN_CONFIRMED\"")||calls!=1||closes!=1{t.Fatalf("%s %v",got,e)}
 s.stop()
 if _,e=s.reconcileOpening(i.sourceID,i.symbol,"BUY",23);e==nil||calls!=1{t.Fatal("read after stop")}
}
