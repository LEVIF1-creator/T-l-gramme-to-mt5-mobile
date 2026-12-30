package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Cancellation is not a market close. A fresh exact pending order identity
// is mandatory; a fill during cancellation is never treated as cancelled.
func(s *executionSession) cancelPending(original string,i tradeIntent)(tradeOutcome,error){
 refused:=tradeOutcome{state:"NOT_SENT"}
 valid:=regexp.MustCompile("^[a-f0-9]{64}$")
 now:=time.Now();from:=i.originalTimestamp.Add(-time.Minute)
 if !s.binding.livePilot||!valid.MatchString(original)||!valid.MatchString(i.sourceID)||original==i.sourceID||i.action!="CANCEL"||i.ticket<=0||!fresh(i.timestamp,5*time.Minute)||i.originalTimestamp.UnixMilli()<=0||i.originalTimestamp.After(now)||now.Sub(from)>30*24*time.Hour{return refused,errors.New("invalid cancellation identity")}
 s.mu.Lock()
 if s.stopped||s.busy||s.seen[i.sourceID]||len(s.seen)>=20000||s.freshManage==nil{s.mu.Unlock();return refused,errors.New("cancellation unavailable")}
 s.seen[i.sourceID]=true;s.busy=true
 reader:=s.freshManage
 ctx,cancel:=context.WithTimeout(s.ctx,45*time.Second)
 s.mu.Unlock()
 defer cancel();defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,done,e:=reader(ctx);if e!=nil{return refused,e}
 proof,e:=readPendingIdentity(ctx,c,s.binding,original,i.symbol,i.side,i.kind,i.ticket,i.entry,i.volume)
 if e!=nil||proof.State!="PENDING_IDENTITY_CONFIRMED"||proof.OrderState!=1||ctx.Err()!=nil||!fresh(i.timestamp,5*time.Minute){done();return refused,errors.New("pending ownership not confirmed")}
 typ,_:=pendingType(i.side,i.kind)
 // Use the freshly validated fields; no fallback to cached order identity.
 ref:=&mtapi.OrderRef{Symbol:proof.Symbol,Type:int(typ),Volume:proof.Remaining,Price:proof.Entry}
 result,e:=c.CancelOrder(ctx,i.ticket,ref);done()
 o:=classify(result,e)
 if o.state=="REJECTED"{return o,nil}
 // Cancel acknowledgement may name a management request rather than the
 // original order. Only strict history can prove the intended outcome.
 if o.state!="ACKNOWLEDGED"{s.stop();return unknown(),nil}
 after,closeAfter,e:=reader(ctx)
 if e!=nil{s.stop();return unknown(),nil}
 defer closeAfter()
 a,e:=after.Account(ctx);if e!=nil||!accountMatches(a,s.binding){s.stop();return unknown(),nil}
 book,ok:=after.(strictPendingSnapshot);hist,ok2:=after.(strictTerminalHistory)
 if !ok||!ok2{s.stop();return unknown(),nil}
 pos,orders,e:=book.RikoReadTradingEvidence(ctx);if e!=nil{s.stop();return unknown(),nil}
 end:=time.Now()
 deals,history,e:=hist.RikoReadHistoryOrderEvidence(ctx,from,end)
 if e!=nil||ctx.Err()!=nil||pendingTerminal(pos,orders,deals,history,original,i.symbol,i.side,i.kind,i.ticket,i.entry,i.volume,from,end)!="CANCELLED_CONFIRMED"{s.stop();return unknown(),nil}
 return tradeOutcome{state:"MANAGEMENT_CONFIRMED",ticket:i.ticket,retcode:o.retcode},nil
}

// Separate entrypoint to avoid interpreting CANCEL as a position operation.
func CancelPendingExecution(token,original,raw string)(string,error){
 var w wireIntent
 if len(raw)>4096||json.Unmarshal([]byte(raw),&w)!=nil{return "",errors.New("invalid cancellation request")}
 s,e:=activeSession(token);if e!=nil{return "",e}
 o,_:=s.cancelPending(original,w.intent())
 b,e:=json.Marshal(executionReceipt{State:o.state,Ticket:o.ticket,Retcode:o.retcode})
 return string(b),e
}
