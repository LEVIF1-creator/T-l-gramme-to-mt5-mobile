package mt5bridge

import (
 "context"
 "encoding/json"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

// Entirely synthetic broker ledger. Each read/management connection is
// a distinct view of the same ledger. No network or real funds.
type lifecycleLedger struct {
 *fakeTrade
 deals []mtapi.Deal
 connections, closed int
}
type lifecycleView struct{ *lifecycleLedger }

func (v *lifecycleView) Positions(context.Context)([]mtapi.Position,error){
 return append([]mtapi.Position(nil),v.positions...),nil
}
func (v *lifecycleView) Deals(context.Context,time.Time,time.Time)([]mtapi.Deal,error){
 return append([]mtapi.Deal(nil),v.deals...),nil
}
func(v *lifecycleView) open(symbol string,vol float64,opt mtapi.TradeOptions,typ int,price float64)(mtapi.TradeResult,error){
 v.calls++
 v.positions=append(v.positions,mtapi.Position{Ticket:23,Symbol:symbol,Type:typ,Volume:vol,Price:price,SL:opt.SL,TP:opt.TP,Comment:opt.Comment})
 return mtapi.TradeResult{Retcode:10009,Order:23},nil
}
func(v *lifecycleView) Buy(_ context.Context,s string,vol float64,o mtapi.TradeOptions)(mtapi.TradeResult,error){
 return v.open(s,vol,o,mtapi.TypeBuy,v.quote.Ask)
}
func(v *lifecycleView) Sell(_ context.Context,s string,vol float64,o mtapi.TradeOptions)(mtapi.TradeResult,error){
 return v.open(s,vol,o,mtapi.TypeSell,v.quote.Bid)
}
func(v *lifecycleView) ModifyPosition(_ context.Context,t int64,sl,tp *float64,_ *mtapi.PositionRef)(mtapi.TradeResult,error){
 v.calls++
 for j:=range v.positions{
  if v.positions[j].Ticket==t{v.positions[j].SL=*sl;v.positions[j].TP=*tp;return mtapi.TradeResult{Retcode:10009,Order:int64(100+v.calls)},nil}
 }
 return mtapi.TradeResult{Retcode:10013},nil
}
func(v *lifecycleView) close(t int64,vol float64,all bool)(mtapi.TradeResult,error){
 v.calls++
 for j,p:=range v.positions{
  if p.Ticket!=t{continue}
  if all{vol=p.Volume}
  order:=int64(100+v.calls)
  v.deals=append(v.deals,mtapi.Deal{Ticket:order+1000,Order:order,Position:t,Symbol:p.Symbol,Entry:mtapi.DealEntryOut,Volume:vol,Time:time.Now()})
  if all{v.positions=append(v.positions[:j],v.positions[j+1:]...)}else{v.positions[j].Volume-=vol}
  return mtapi.TradeResult{Retcode:10009,Order:order},nil
 }
 return mtapi.TradeResult{Retcode:10013},nil
}
func(v *lifecycleView) PartialClose(_ context.Context,t int64,vol float64,_ *mtapi.PositionRef,_ mtapi.TradeOptions)(mtapi.TradeResult,error){return v.close(t,vol,false)}
func(v *lifecycleView) ClosePosition(_ context.Context,t int64,_ *mtapi.PositionRef,_ mtapi.TradeOptions)(mtapi.TradeResult,error){return v.close(t,0,true)}

func TestRikoContinuousOfflineLifecycle(t *testing.T){
 for _,side:=range []string{"BUY","SELL"}{t.Run(side,func(t *testing.T){
  f,b,i:=fixture()
  // Test fixtures only; not a user account or suggested trading parameters.
  manual:=mtapi.Position{Ticket:999,Symbol:i.symbol,Type:mtapi.TypeBuy,Volume:.01,Price:1.1000,SL:1.09,TP:1.12}
  f.positions=[]mtapi.Position{manual}
  f.orders=nil
  i.side=side;i.volume=.03;b.maxLots=.04
  if side=="SELL"{i.entry=f.quote.Bid;i.sl=1.11;i.tp=1.095}
  original:=i.sourceID
  l:=&lifecycleLedger{fakeTrade:f}
  s:=newExecutionSession(&lifecycleView{l},b)
  defer s.stop()
  s.freshRead=func(context.Context)(positionReader,func(),error){l.connections++;return &lifecycleView{l},func(){l.closed++},nil}
  s.freshManage=func(context.Context)(managementClient,func(),error){l.connections++;return &lifecycleView{l},func(){l.closed++},nil}
  opened,e:=s.submit(i)
  if e!=nil||opened.state!="ACKNOWLEDGED"||opened.ticket!=23||l.calls!=1{t.Fatalf("open: %+v %v",opened,e)}
  if o,_:=s.submit(i);o.state!="NOT_SENT"||l.calls!=1{t.Fatal("duplicate opening reached broker")}
  proof:=func()openingEvidence{
   raw,e:=s.reconcileOpening(original,i.symbol,side,23)
   var p openingEvidence
   if e!=nil||json.Unmarshal([]byte(raw),&p)!=nil||p.State!="OPEN_CONFIRMED"{t.Fatalf("reconcile: %s %v",raw,e)}
   return p
  }
  p:=proof()
  if !sameLevel(p.Volume,.03)||!sameLevel(p.MinVolume,.01)||!sameLevel(p.VolumeStep,.01)||!sameLevel(p.SL,i.sl)||!sameLevel(p.TP,i.tp){t.Fatalf("opening evidence: %+v",p)}
  if side=="BUY"{f.quote.Bid=1.105;f.quote.Ask=1.1051}else{f.quote.Bid=1.098;f.quote.Ask=1.0981}
  f.quote.Time=time.Now()
  step:=func(action,id string,volume,sl,tp float64){
   m:=i;m.action=action;m.sourceID=strings.Repeat(id,64);m.ticket=23;m.volume=volume;m.sl=sl;m.tp=tp;m.timestamp=time.Now()
   before:=l.calls
   o,e:=s.manage(original,m)
   if e!=nil||o.state!="MANAGEMENT_CONFIRMED"||l.calls!=before+1{t.Fatalf("%s: %+v %v",action,o,e)}
   if o,_:=s.manage(original,m);o.state!="NOT_SENT"||l.calls!=before+1{t.Fatalf("duplicate %s reached broker",action)}
  }
  tp:=1.115
  if side=="SELL"{tp=1.09}
  step("MODIFY","b",0,i.sl,tp)
  p=proof();if !sameLevel(p.TP,tp){t.Fatal("TP not independently confirmed")}
  step("BREAK_EVEN","c",0,0,0)
  p=proof();if !sameLevel(p.SL,p.Entry){t.Fatal("break-even not independently confirmed")}
  step("PARTIAL","d",.01,0,0)
  p=proof();if !sameLevel(p.Volume,.02)||!sameLevel(p.SL,p.Entry){t.Fatal("remaining volume/protection mismatch")}
  step("CLOSE","e",0,0,0)
  if len(l.positions)!=1||l.positions[0]!=manual||len(l.deals)!=2||l.calls!=5{t.Fatal("manual position changed or lifecycle incomplete")}
  if l.connections!=l.closed{t.Fatal("fresh connection leak")}
  s.stop();i.sourceID=strings.Repeat("f",64)
  if o,_:=s.submit(i);o.state!="NOT_SENT"||l.calls!=5{t.Fatal("order admitted after STOP")}
  if ExecutionCapability()!="LOCKED_PENDING_BROKER_AND_DEVICE_QUALIFICATION"{t.Fatal("real trading gate changed")}
 })}
}
