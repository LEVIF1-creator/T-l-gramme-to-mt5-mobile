package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Read-only evidence for an acknowledged pending order. An absent ticket
// is never evidence of cancellation. Partial fills and changed tickets
// are deliberately ambiguous until separately reconciled.
type pendingEvidence struct{
 State string `json:"state"`
 Ticket int64 `json:"ticket"`
 Symbol string `json:"symbol"`
 Side string `json:"side"`
 Kind string `json:"kind"`
 Entry float64 `json:"entry"`
 Volume float64 `json:"volume"`
 Remaining float64 `json:"remaining"`
}
func pendingType(side,kind string)(uint32,bool){
 switch side+"/"+kind{
 case "BUY/LIMIT":return 2,true
 case "SELL/LIMIT":return 3,true
 case "BUY/STOP":return 4,true
 case "SELL/STOP":return 5,true
 }
 return 0,false
}
func ownedPending(orders []mtapi.RikoPendingEvidence,positions []mtapi.Position,sourceID,symbol,side,kind string,ticket int64,entry,volume float64)(pendingEvidence,error){
 absent:=pendingEvidence{State:"UNCONFIRMED"}
 typ,ok:=pendingType(side,kind)
 units,valid:=volumeUnits(volume)
 if !ok||!valid||ticket<=0||!positive(entry)||!regexp.MustCompile("^[a-f0-9]{64}$").MatchString(sourceID)||!regexp.MustCompile("^[A-Za-z0-9._-]{3,32}$").MatchString(symbol){return absent,errors.New("invalid pending identity")}
 tag:="RIKO-"+sourceID[:20]
 var match mtapi.RikoPendingEvidence
 count:=0
 for _,o:=range orders{
  if o.Ticket==ticket||o.Comment==tag{count++;match=o}
 }
 // No coexistence with a position of the same symbol: partial fill,
 // netting or another position cannot be treated as a clean pending state.
 for _,p:=range positions{
  if p.Ticket==ticket||p.Comment==tag||p.Symbol==symbol{return absent,nil}
 }
 if count!=1||match.Ticket!=ticket||match.Comment!=tag||match.Symbol!=symbol||match.Type!=typ||match.VolumeRaw!=uint64(units)||match.RemainingRaw!=uint64(units)||!sameLevel(match.Price,entry)||match.PositionID!=0{return absent,nil}
 return pendingEvidence{State:"PENDING_IDENTITY_CONFIRMED",Ticket:ticket,Symbol:symbol,Side:side,Kind:kind,Entry:match.Price,Volume:volume,Remaining:volume},nil
}

type strictPendingSnapshot interface{
 RikoReadPendingEvidence(context.Context)([]mtapi.RikoPendingEvidence,error)
 RikoReadPositionEvidence(context.Context)([]mtapi.Position,error)
}
func readPendingIdentity(ctx context.Context,c positionReader,b demoBinding,sourceID,symbol,side,kind string,ticket int64,entry,volume float64)(pendingEvidence,error){
 absent:=pendingEvidence{State:"UNCONFIRMED"}
 a,e:=c.Account(ctx)
 if e!=nil||!accountMatches(a,b){return absent,errors.New("account mismatch")}
 r,ok:=c.(strictPendingSnapshot)
 if !ok{return absent,errors.New("strict pending snapshot unavailable")}
 positions,e:=r.RikoReadPositionEvidence(ctx);if e!=nil{return absent,e}
 orders,e:=r.RikoReadPendingEvidence(ctx);if e!=nil||ctx.Err()!=nil{return absent,errors.New("pending evidence unavailable")}
 return ownedPending(orders,positions,sourceID,symbol,side,kind,ticket,entry,volume)
}
func(s *executionSession) reconcilePending(sourceID,symbol,side,kind string,ticket int64,entry,volume float64)(string,error){
 s.mu.Lock()
 if s.stopped||s.busy||s.freshRead==nil{s.mu.Unlock();return "",errors.New("pending reconciliation unavailable")}
 s.busy=true;reader:=s.freshRead
 ctx,cancel:=context.WithTimeout(s.ctx,25*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,done,e:=reader(ctx);if e!=nil{return "",e};defer done()
 p,e:=readPendingIdentity(ctx,c,s.binding,sourceID,symbol,side,kind,ticket,entry,volume)
 if e!=nil{return "",e}
 raw,e:=json.Marshal(p);return string(raw),e
}

// Diagnostic interface only. Pending submission and cancellation remain
// locked until protection fields and terminal history are qualified.
func ReconcilePending(token,sourceID,symbol,side,kind string,ticket int64,entry,volume float64)(string,error){
 s,e:=activeSession(token);if e!=nil{return "",e}
 return s.reconcilePending(sourceID,symbol,side,kind,ticket,entry,volume)
}
