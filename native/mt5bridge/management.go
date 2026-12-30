package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "math"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Management is deliberately a separate interface from opening. The target
// must match a fresh broker snapshot and the original source's ownership tag.
type managementClient interface {
 tradeClient
 Deals(context.Context,time.Time,time.Time)([]mtapi.Deal,error)
}
type freshManagementClient func(context.Context)(managementClient,func(),error)

func sameLevel(a,b float64)bool{return positive(a)&&positive(b)&&math.Abs(a-b)<=1e-8}
func confirmManagement(ctx context.Context,c managementClient,b demoBinding,i tradeIntent,original string,before openingEvidence,o tradeOutcome,historyID int64)(bool,error){
 a,e:=c.Account(ctx);if e!=nil||!accountMatches(a,b){return false,errors.New("account mismatch")}
 var positions []mtapi.Position
 if b.livePilot{
  strict,ok:=c.(strictClosureReader);if !ok{return false,errors.New("strict position evidence unavailable")}
  positions,e=strict.RikoReadPositionEvidence(ctx)
 }else{positions,e=c.Positions(ctx)}
 if e!=nil{return false,e}
 switch i.action{
 case "MODIFY","BREAK_EVEN":
  p,e:=findOwnedPosition(positions,original,i.symbol,i.side,i.ticket)
  if e!=nil{return false,e}
  sl,tp:=i.sl,i.tp
  if i.action=="BREAK_EVEN"{sl,tp=before.Entry,before.TP}
  return p.State=="OPEN_CONFIRMED"&&sameLevel(p.SL,sl)&&sameLevel(p.TP,tp)&&sameLevel(p.Volume,before.Volume),nil
 case "CLOSE","PARTIAL":
  if i.action=="CLOSE"{
   for _,p:=range positions{if p.Ticket==i.ticket||p.Comment=="RIKO-"+original[:20]{return false,nil}}
  }else{
   p,e:=findOwnedPosition(positions,original,i.symbol,i.side,i.ticket)
   if e!=nil||p.State!="OPEN_CONFIRMED"||!sameLevel(p.Volume,before.Volume-i.volume)||!sameLevel(p.SL,before.SL)||!sameLevel(p.TP,before.TP){return false,e}
  }
  if b.livePilot{
   strict,ok:=c.(strictClosureReader);if !ok{return false,errors.New("strict deal evidence unavailable")}
   from,to:=i.timestamp.Add(-time.Minute),time.Now()
   deals,e:=strict.RikoReadDealEvidence(ctx,from,to);if e!=nil{return false,e}
   expected:=before.Volume;if i.action=="PARTIAL"{expected=i.volume}
   return confirmHistoricalClose(deals,i,historyID,o.ticket,expected,from,to),nil
  }
  deals,e:=c.Deals(ctx,i.timestamp.Add(-time.Minute),time.Now().Add(time.Minute));if e!=nil{return false,e}
  var total float64
  seen:=map[int64]bool{}
  for _,d:=range deals{
   if d.Order==o.ticket&&d.Position==i.ticket&&d.Symbol==i.symbol&&d.Entry==mtapi.DealEntryOut&&positive(d.Volume)&&d.Ticket>0&&!seen[d.Ticket]&&!d.Time.Before(i.timestamp.Add(-time.Minute)){
    seen[d.Ticket]=true;total+=d.Volume
   }
  }
  expected:=before.Volume
  if i.action=="PARTIAL"{expected=i.volume}
  return sameLevel(total,expected),nil
 }
 return false,nil
}

func(s *executionSession) manage(original string,i tradeIntent)(tradeOutcome,error){
 refused:=tradeOutcome{state:"NOT_SENT"}
 validID:=regexp.MustCompile("^[a-f0-9]{64}$")
 if !validID.MatchString(original)||!validID.MatchString(i.sourceID)||original==i.sourceID||i.ticket<=0||!fresh(i.timestamp,5*time.Minute){return refused,errors.New("invalid management identity")}
 // Pending order provenance is handled separately.
 if i.action!="CLOSE"&&i.action!="MODIFY"&&i.action!="BREAK_EVEN"&&i.action!="PARTIAL"{return refused,errors.New("management action not qualified")}
 s.mu.Lock()
 if s.stopped||s.busy||s.seen[i.sourceID]||len(s.seen)>=20000||s.freshManage==nil{s.mu.Unlock();return refused,errors.New("management unavailable")}
 s.seen[i.sourceID]=true;s.busy=true
 reader:=s.freshManage
 ctx,cancel:=context.WithTimeout(s.ctx,45*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,closeFn,e:=reader(ctx);if e!=nil{return refused,e}
 proof,e:=readOpening(ctx,c,s.binding,original,i.symbol,i.side,i.ticket)
 if e!=nil||(proof.State!="OPEN_CONFIRMED"&&!(proof.State=="OWNED_UNPROTECTED"&&(i.action=="CLOSE"||i.action=="MODIFY"))){closeFn();return refused,errors.New("ownership unconfirmed")}
 if !fresh(i.timestamp,5*time.Minute)||ctx.Err()!=nil{closeFn();return refused,errors.New("stopped or expired")}
 if i.action=="PARTIAL"{
  spec,mode,ok:=readVolumeRules(ctx,c,i.symbol)
  if !ok||mode==0||!partialSizeAllowed(spec,proof.Volume,i.volume){closeFn();return refused,errors.New("broker volume rules unavailable or invalid partial size")}
 }
 historyID:=i.ticket
 if s.binding.livePilot&&(i.action=="CLOSE"||i.action=="PARTIAL"){
  historyID,e=managementHistoryID(ctx,c,i,original,proof)
  if e!=nil{closeFn();return refused,e}
 }
 if ctx.Err()!=nil||!fresh(i.timestamp,5*time.Minute){closeFn();return refused,errors.New("stopped or expired")}
 o,e:=brokerExecute(ctx,c,s.binding,i)
 closeFn()
 if o.state=="SUBMISSION_UNKNOWN"{s.stop();return o,e}
 if o.state!="ACKNOWLEDGED"{return o,e}
 // An acknowledged operation is not success. Verify with a new connection.
 after,done,e:=reader(ctx);if e!=nil{s.stop();return unknown(),nil}
 ok,e:=confirmManagement(ctx,after,s.binding,i,original,proof,o,historyID);done()
 if e!=nil||!ok||ctx.Err()!=nil{s.stop();return unknown(),nil}
 return tradeOutcome{state:"MANAGEMENT_CONFIRMED",ticket:i.ticket,retcode:o.retcode},nil
}

func ManageExecution(token,original,raw string)(string,error){
 var w wireIntent
 if len(raw)>4096||json.Unmarshal([]byte(raw),&w)!=nil{return "",errors.New("invalid management request")}
 s,e:=activeSession(token);if e!=nil{return "",e}
 o,_:=s.manage(original,w.intent())
 b,e:=json.Marshal(executionReceipt{State:o.state,Ticket:o.ticket,Retcode:o.retcode})
 return string(b),e
}
