package mt5bridge

import (
 "context"
 "errors"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)
type fakeTrade struct {
 tradeClient
 account mtapi.Account
 quote mtapi.Quote
 positions []mtapi.Position
 orders []mtapi.Order
 result mtapi.TradeResult
 fail error
 calls int
 method string
 spec mtapi.Symbol
 tradeMode uint32
 specErr error
}
func (f *fakeTrade) RikoReadSymbolSpec(_ context.Context,name string)(mtapi.Symbol,uint32,error){return f.spec,f.tradeMode,f.specErr}
func (f *fakeTrade) Account(context.Context)(mtapi.Account,error){return f.account,nil}
func (f *fakeTrade) SubscribeQuote(context.Context,string)(mtapi.Quote,error){return f.quote,nil}
func (f *fakeTrade) Positions(context.Context)([]mtapi.Position,error){return f.positions,nil}
func (f *fakeTrade) Orders(context.Context)([]mtapi.Order,error){return f.orders,nil}
func (f *fakeTrade) call(s string)(mtapi.TradeResult,error){f.calls++;f.method=s;return f.result,f.fail}
func (f *fakeTrade) Buy(context.Context,string,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("BUY")}
func (f *fakeTrade) Sell(context.Context,string,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("SELL")}
func (f *fakeTrade) BuyLimit(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("BUY_LIMIT")}
func (f *fakeTrade) SellLimit(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("SELL_LIMIT")}
func (f *fakeTrade) BuyStop(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("BUY_STOP")}
func (f *fakeTrade) SellStop(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("SELL_STOP")}
func (f *fakeTrade) PartialClose(context.Context,int64,float64,*mtapi.PositionRef,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("PARTIAL")}
func (f *fakeTrade) ClosePosition(context.Context,int64,*mtapi.PositionRef,mtapi.TradeOptions)(mtapi.TradeResult,error){return f.call("CLOSE")}
func (f *fakeTrade) ModifyPosition(context.Context,int64,*float64,*float64,*mtapi.PositionRef)(mtapi.TradeResult,error){return f.call("MODIFY")}
func (f *fakeTrade) CancelOrder(context.Context,int64,*mtapi.OrderRef)(mtapi.TradeResult,error){return f.call("CANCEL")}

func fixture()(*fakeTrade,demoBinding,tradeIntent){
 a:=mtapi.Account{Login:123,Server:"example-demo",Group:"confirmed-demo"}
 return &fakeTrade{spec:mtapi.Symbol{Name:"EURUSD",MinVolume:1000000,MaxVolume:100000000,VolumeStep:1000000},tradeMode:4,account:a,quote:mtapi.Quote{Symbol:"EURUSD",Bid:1.1000,Ask:1.1001,Time:time.Now()},positions:[]mtapi.Position{{Ticket:23,Symbol:"EURUSD",Type:mtapi.TypeBuy,Volume:0.03,Price:1.099,SL:1.095,TP:1.11}},orders:[]mtapi.Order{{Ticket:24,Symbol:"EURUSD"}},result:mtapi.TradeResult{Retcode:10009,Order:23}},demoBinding{login:123,server:a.Server,group:a.Group,maxLots:0.02,maxSpread:0.001,maxDeviation:0.001,deviationPoints:10,verified:true},tradeIntent{action:"OPEN",side:"BUY",kind:"MARKET",symbol:"EURUSD",sourceID:strings.Repeat("a",64),volume:0.01,entry:1.1001,sl:1.095,tp:1.11,timestamp:time.Now()}
}
func TestBrokerDispatch(t *testing.T){
 for _,x:=range []struct{kind,side,method string;entry,sl,tp float64}{
 {"MARKET","BUY","BUY",1.1001,1.095,1.11},
 {"MARKET","SELL","SELL",1.1000,1.11,1.095},
 {"LIMIT","BUY","BUY_LIMIT",1.099,1.095,1.11},
 {"LIMIT","SELL","SELL_LIMIT",1.101,1.11,1.095},
 {"STOP","BUY","BUY_STOP",1.101,1.095,1.11},
 {"STOP","SELL","SELL_STOP",1.099,1.11,1.095},
 }{t.Run(x.method,func(t *testing.T){f,b,i:=fixture();i.kind=x.kind;i.side=x.side;i.entry=x.entry;i.sl=x.sl;i.tp=x.tp;o,e:=brokerExecute(context.Background(),f,b,i);if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1||f.method!=x.method{t.Fatalf("dispatch failed: %v %v %s",o,e,f.method)}})}
 for _,action:=range []string{"CLOSE","MODIFY","CANCEL"}{t.Run(action,func(t *testing.T){f,b,i:=fixture();i.action=action;i.ticket=23;if action=="CANCEL"{i.ticket=24};o,e:=brokerExecute(context.Background(),f,b,i);if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1||f.method!=action{t.Fatalf("management dispatch failed: %v %v",o,e)}})}
}
func TestBrokerFailsClosed(t *testing.T){
 cases:=map[string]func(*fakeTrade,*demoBinding,*tradeIntent){
 "unverified":func(f *fakeTrade,b *demoBinding,i *tradeIntent){b.verified=false},
 "wrong account":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.account.Login++},
 "wrong group":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.account.Group="real"},
 "wrong server":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.account.Server="other"},
 "stale command":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.timestamp=time.Now().Add(-time.Hour)},
 "stale quote":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.quote.Time=time.Now().Add(-time.Minute)},
 "missing rules":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.specErr=errors.New("read unavailable")},
 "wrong spec symbol":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.spec.Name="GBPUSD"},
 "invalid increment":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.volume=.015},
 "close only":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.tradeMode=3},
 "short only buy":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.tradeMode=2},
 "excess volume":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.volume=1},
 "no SL":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.sl=0},
 "wide spread":func(f *fakeTrade,b *demoBinding,i *tradeIntent){f.quote.Ask=1.2},
 "price drift":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.entry=1.09;i.sl=1.08},
 "unknown ticket":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.action="CLOSE";i.ticket=42},
 "wrong symbol":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.action="CLOSE";i.ticket=23;i.symbol="GBPUSD"},
 "partial protection":func(f *fakeTrade,b *demoBinding,i *tradeIntent){i.action="MODIFY";i.ticket=23;i.tp=0},
 }
 for name,change:=range cases{t.Run(name,func(t *testing.T){f,b,i:=fixture();change(f,&b,&i);o,e:=brokerExecute(context.Background(),f,b,i);if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatal("unsafe request reached transport")}})}
}
func TestBreakEvenAndPartial(t *testing.T){
 for _,action:=range []string{"BREAK_EVEN","PARTIAL"}{
  f,b,i:=fixture();i.action=action;i.ticket=23
  o,e:=brokerExecute(context.Background(),f,b,i)
  if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1{t.Fatalf("%s %v %v",action,o,e)}
 }
 f,b,i:=fixture();i.action="PARTIAL";i.ticket=23;i.volume=0.03
 o,e:=brokerExecute(context.Background(),f,b,i)
 if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatal("full close disguised as partial")}
 f,b,i=fixture();i.action="BREAK_EVEN";i.ticket=23;f.positions[0].SL=1.0995
 o,e=brokerExecute(context.Background(),f,b,i)
 if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatal("break-even would worsen SL")}
 f,b,i=fixture();ctx,cancel:=context.WithCancel(context.Background());cancel()
 o,e=brokerExecute(ctx,f,b,i)
 if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatal("stopped request sent")}
}
func TestUncertainSubmission(t *testing.T){
 f,b,i:=fixture();f.fail=errors.New("connection dropped");o,e:=brokerExecute(context.Background(),f,b,i);if e!=nil||o.state!="SUBMISSION_UNKNOWN"||f.calls!=1{t.Fatal("uncertain request not classified")}
 f,b,i=fixture();f.result.Order=0;o,e=brokerExecute(context.Background(),f,b,i);if e!=nil||o.state!="SUBMISSION_UNKNOWN"||f.calls!=1{t.Fatal("missing ticket not classified")}
}

type liveGuardFake struct{ *fakeTrade; pending []mtapi.RikoPendingEvidence; pendingErr error }
func(f *liveGuardFake) RikoReadPendingEvidence(context.Context)([]mtapi.RikoPendingEvidence,error){return f.pending,f.pendingErr}
func(f *liveGuardFake) RikoReadTradingEvidence(context.Context)([]mtapi.Position,[]mtapi.RikoPendingEvidence,error){return f.positions,f.pending,f.pendingErr}
func TestLivePilotAdmission(t *testing.T){
 if _,e:=StartExecution("","","","","","{}");e==nil{t.Fatal("missing explicit consent accepted")}
 if _,e:=SubmitExecution("unarmed","{}");e==nil{t.Fatal("unarmed order admitted")}
 for _,name:=range []string{"valid","same symbol","pending symbol","cap","unknown pending","pending intent"}{
  t.Run(name,func(t *testing.T){
   f,b,i:=fixture();f.positions=nil;f.orders=nil;b.livePilot=true;b.maxTotalLots=.03;b.fillingIOC=true
   g:=&liveGuardFake{fakeTrade:f}
   switch name{case "same symbol":f.positions=[]mtapi.Position{{Symbol:i.symbol,Volume:.01}}
   case "pending symbol":g.pending=[]mtapi.RikoPendingEvidence{{Symbol:i.symbol,RemainingRaw:1000000}}
   case "cap":f.positions=[]mtapi.Position{{Symbol:"OTHER",Volume:.03}}
   case "unknown pending":g.pendingErr=errors.New("unavailable")
   case "pending intent":i.kind="LIMIT";i.entry=1.099}
   o,e:=brokerExecute(context.Background(),g,b,i)
   if name=="valid"{if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1{t.Fatal("valid live pilot refused")}}else if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatal("unsafe live pilot admitted")}
  })
 }
}

func TestExplicitPendingAdmission(t *testing.T){
 for _,x:=range []struct{kind,side,method string;entry,sl,tp float64}{
 {"LIMIT","BUY","BUY_LIMIT",1.099,1.095,1.11},
 {"LIMIT","SELL","SELL_LIMIT",1.101,1.11,1.095},
 {"STOP","BUY","BUY_STOP",1.101,1.095,1.11},
 {"STOP","SELL","SELL_STOP",1.099,1.11,1.095},
 }{t.Run(x.method,func(t *testing.T){
  for _,scenario:=range []string{"authorized","not authorized","invalid precision","missing book","existing pending","wrong quote side","expired"}{
   f,b,i:=fixture();f.positions=nil;f.orders=nil;f.spec.Point=.0001;f.spec.Digits=4
   b.livePilot=true;b.maxTotalLots=.03;b.allowPendingGTC=true
   i.kind=x.kind;i.side=x.side;i.entry=x.entry;i.sl=x.sl;i.tp=x.tp
   g:=&liveGuardFake{fakeTrade:f}
   switch scenario{
    case "not authorized":b.allowPendingGTC=false
    case "invalid precision":i.sl+=.00001
    case "missing book":g.pendingErr=errors.New("missing")
    case "existing pending":g.pending=[]mtapi.RikoPendingEvidence{{Symbol:i.symbol,RemainingRaw:1000000}}
    case "wrong quote side":if i.kind=="LIMIT"{if i.side=="BUY"{i.entry=1.102}else{i.entry=1.098}}else{if i.side=="BUY"{i.entry=1.098}else{i.entry=1.102}}
    case "expired":i.timestamp=time.Now().Add(-time.Hour)
   }
   o,e:=brokerExecute(context.Background(),g,b,i)
   if scenario=="authorized"{if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1||f.method!=x.method{t.Fatalf("%+v %v %s",o,e,f.method)}}else if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatalf("unsafe pending admitted: %s %+v %v",scenario,o,e)}
  }
 })}
}
