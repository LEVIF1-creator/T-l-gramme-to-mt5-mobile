package mt5bridge

import (
 "context"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Only positive evidence can mark a previously identified position closed.
// A missing position, an empty history, or a duplicate deal is not proof.
func closedPositionEvidence(positions []mtapi.Position,deals []mtapi.Deal,sourceID,symbol,side string,ticket int64,since,until time.Time)bool{
 if !regexp.MustCompile("^[a-f0-9]{64}$").MatchString(sourceID)||symbol==""||ticket<=0||since.IsZero()||until.Before(since)||(side!="BUY"&&side!="SELL"){return false}
 tag:="RIKO-"+sourceID[:20]
 // The pinned client exposes the opening ORDER ticket as Position.Ticket.
 // Deals expose a separate historical position ID. Resolve it from the
 // exact opening order and ownership tag, never from a matching symbol.
 positionID,ok:=openingHistoryIdentity(deals,sourceID,symbol,side,ticket,since,until)
 if !ok{return false}
 for _,p:=range positions{if p.Ticket==ticket||p.Ticket==positionID||p.Comment==tag{return false}}
 inType,outType:=mtapi.TypeBuy,mtapi.TypeSell
 if side=="SELL"{inType,outType=outType,inType}
 var opened,closed int64
 seen:=map[int64]bool{}
 for _,d:=range deals{
  if d.Position!=positionID{continue}
  if d.Ticket<=0||seen[d.Ticket]||d.Symbol!=symbol||d.Time.Before(since)||d.Time.After(until){return false}
  seen[d.Ticket]=true
  units,ok:=volumeUnits(d.Volume);if !ok{return false}
  switch d.Entry{
   case mtapi.DealEntryIn:
    if d.Order!=ticket||d.Comment!=tag||d.Type!=inType||opened>1<<60-units{return false}
    opened+=units
   case mtapi.DealEntryOut:
    if d.Type!=outType||closed>1<<60-units{return false}
    closed+=units
   default:return false
  }
 }
 return opened>0&&opened==closed
}

// Resolve the historical position ID from an owned opening order.
 // Reject multiple IDs, conflicting ownership and additional entries into
 // the same historical position (including netting into a manual trade).
func openingHistoryIdentity(deals []mtapi.Deal,source,symbol,side string,ticket int64,since,until time.Time)(int64,bool){
 if !regexp.MustCompile("^[a-f0-9]{64}$").MatchString(source)||ticket<=0||symbol==""||(side!="BUY"&&side!="SELL")||since.IsZero()||until.Before(since){return 0,false}
 tag:="RIKO-"+source[:20];typ:=mtapi.TypeBuy;if side=="SELL"{typ=mtapi.TypeSell}
 var positionID int64
 seen:=map[int64]bool{}
 for _,d:=range deals{
  if d.Order!=ticket{continue}
  if d.Ticket<=0||seen[d.Ticket]||d.Position<=0||d.Comment!=tag||d.Symbol!=symbol||d.Type!=typ||d.Entry!=mtapi.DealEntryIn||d.Time.Before(since)||d.Time.After(until){return 0,false}
  if _,ok:=volumeUnits(d.Volume);!ok{return 0,false}
  seen[d.Ticket]=true
  if positionID!=0&&positionID!=d.Position{return 0,false}
  positionID=d.Position
 }
 if positionID<=0{return 0,false}
 for _,d:=range deals{
  if d.Position==positionID&&d.Entry!=mtapi.DealEntryOut&&d.Order!=ticket{return 0,false}
 }
 return positionID,true
}
type strictClosureReader interface{
 RikoReadPositionEvidence(context.Context)([]mtapi.Position,error)
 RikoReadDealEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,error)
}
func(s *executionSession) reconcileClosed(sourceID,symbol,side string,ticket,receivedAt int64)(bool,error){
 since:=time.UnixMilli(receivedAt).Add(-time.Minute)
 now:=time.Now()
 if receivedAt<=0||since.After(now)||now.Sub(since)>30*24*time.Hour{return false,errors.New("closure history interval not qualified")}
 s.mu.Lock()
 if s.stopped||s.busy||s.freshManage==nil{s.mu.Unlock();return false,errors.New("closure evidence unavailable")}
 s.busy=true;reader:=s.freshManage
 ctx,cancel:=context.WithTimeout(s.ctx,30*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,done,e:=reader(ctx);if e!=nil{return false,e};defer done()
 a,e:=c.Account(ctx);if e!=nil||!accountMatches(a,s.binding){return false,errors.New("account mismatch")}
 strict,ok:=c.(strictClosureReader);if !ok{return false,errors.New("strict history or position evidence unavailable")}
 positions,e:=strict.RikoReadPositionEvidence(ctx);if e!=nil{return false,e}
 deals,e:=strict.RikoReadDealEvidence(ctx,since,now);if e!=nil||ctx.Err()!=nil{return false,errors.New("closure history unavailable")}
 return closedPositionEvidence(positions,deals,sourceID,symbol,side,ticket,since,now),nil
}

// Read only: no order submission, no retry of an uncertain order.
func ReconcileClosed(token,sourceID,symbol,side string,ticket,receivedAt int64)(bool,error){
 s,e:=activeSession(token);if e!=nil{return false,e}
 return s.reconcileClosed(sourceID,symbol,side,ticket,receivedAt)
}
