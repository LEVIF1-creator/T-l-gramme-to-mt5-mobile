package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Terminal evidence is separate from pending placement and from execution.
// No negative inference from absent orders, empty deals or incomplete history.
func pendingTerminal(positions []mtapi.Position,pending []mtapi.RikoPendingEvidence,deals []mtapi.Deal,history []mtapi.RikoHistoryOrderEvidence,source,symbol,side,kind string,ticket int64,entry,volume float64,from,to time.Time)string{
 const unknown="UNCONFIRMED"
 typ,ok:=pendingType(side,kind);units,valid:=volumeUnits(volume)
 if !ok||!valid||ticket<=0||!positive(entry)||from.IsZero()||to.Before(from)||!regexp.MustCompile("^[a-f0-9]{64}$").MatchString(source)||!regexp.MustCompile("^[A-Za-z0-9._-]{3,32}$").MatchString(symbol){return unknown}
 tag:="RIKO-"+source[:20]
 for _,o:=range pending{if o.Ticket==ticket||o.Comment==tag{return unknown}}
 var order mtapi.RikoHistoryOrderEvidence;matches:=0
 for _,o:=range history{if o.Ticket==ticket||o.Comment==tag{matches++;order=o}}
 if matches!=1||order.Ticket!=ticket||order.Comment!=tag||order.Symbol!=symbol||order.Type!=typ||order.VolumeRaw!=uint64(units)||!sameLevel(order.Price,entry)||order.Setup<from.Unix()||order.Done<order.Setup||order.Done>to.Unix(){return unknown}
 switch order.State{
 case 2,6: // MT5 CANCELED or EXPIRED. Require no fill and no owned position.
  if order.PositionID!=0||order.RemainingRaw!=uint64(units){return unknown}
  for _,p:=range positions{if p.Ticket==ticket||p.Comment==tag{return unknown}}
  for _,d:=range deals{if d.Order==ticket||d.Comment==tag||d.Position==ticket{return unknown}}
  if order.State==2{return "CANCELLED_CONFIRMED"};return "EXPIRED_CONFIRMED"
 case 4: // FILLED. The order and position identifiers can differ.
  if order.RemainingRaw!=0||order.PositionID<=0{return unknown}
  var filled int64;seen:=map[int64]bool{}
  expected:=mtapi.TypeBuy;if side=="SELL"{expected=mtapi.TypeSell}
  for _,d:=range deals{
   if d.Order!=ticket{continue}
   v,ok:=volumeUnits(d.Volume)
   if !ok||d.Ticket<=0||seen[d.Ticket]||d.Position!=order.PositionID||d.Symbol!=symbol||d.Type!=expected||d.Entry!=mtapi.DealEntryIn||d.Time.Before(from)||d.Time.After(to)||v>units-filled{return unknown}
   seen[d.Ticket]=true;filled+=v
  }
  if filled==units{
   if id,ok:=openingHistoryIdentity(deals,source,symbol,side,ticket,from,to);ok&&id==order.PositionID{return "FILLED_HISTORY_CONFIRMED"}
  }
 }
 return unknown
}
// A historic fill does not necessarily mean a currently open position.
// Keep the opening order ticket as the management identifier, according to
// the pinned connector contract. A distinct history ID is not a new order ticket.
func pendingFilledPosition(positions []mtapi.Position,history []mtapi.RikoHistoryOrderEvidence,source,symbol,side string,ticket int64,volume,sl,tp float64)(openingEvidence,int64){
 absent:=openingEvidence{State:"UNCONFIRMED"}
 var positionID int64
 for _,o:=range history{if o.Ticket==ticket{positionID=o.PositionID}}
 if positionID<=0{return absent,positionID}
 // Do not infer ownership of netted or competing exposure.
 for _,p:=range positions{if p.Symbol==symbol&&p.Ticket!=ticket{return absent,positionID}}
 proof,e:=findOwnedPosition(positions,source,symbol,side,ticket)
 if e!=nil||proof.State!="OPEN_CONFIRMED"||!sameLevel(proof.Volume,volume)||!sameLevel(proof.SL,sl)||!sameLevel(proof.TP,tp){return absent,positionID}
 return proof,positionID
}
type strictTerminalHistory interface{
 RikoReadHistoryOrderEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,[]mtapi.RikoHistoryOrderEvidence,error)
}
func ReconcilePendingTerminal(token,source,symbol,side,kind string,ticket int64,entry,volume,sl,tp float64,receivedAt int64)(string,error){
 s,e:=activeSession(token);if e!=nil{return "",e}
 from:=time.UnixMilli(receivedAt).Add(-time.Minute);now:=time.Now()
 if receivedAt<=0||from.After(now)||now.Sub(from)>30*24*time.Hour{return "",errors.New("historical interval not qualified")}
 s.mu.Lock()
 if s.stopped||s.busy||s.freshRead==nil{s.mu.Unlock();return "",errors.New("terminal evidence unavailable")}
 s.busy=true;reader:=s.freshRead;ctx,cancel:=context.WithTimeout(s.ctx,30*time.Second);s.mu.Unlock()
 defer cancel();defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,done,e:=reader(ctx);if e!=nil{return "",e};defer done()
 a,e:=c.Account(ctx);if e!=nil||!accountMatches(a,s.binding){return "",errors.New("account mismatch")}
 book,ok:=c.(strictPendingSnapshot);if !ok{return "",errors.New("trading snapshot unavailable")}
 hist,ok:=c.(strictTerminalHistory);if !ok{return "",errors.New("historical orders unavailable")}
 pos,orders,e:=book.RikoReadTradingEvidence(ctx);if e!=nil{return "",e}
 deals,history,e:=hist.RikoReadHistoryOrderEvidence(ctx,from,now);if e!=nil||ctx.Err()!=nil{return "",errors.New("history unavailable")}
 state:=pendingTerminal(pos,orders,deals,history,source,symbol,side,kind,ticket,entry,volume,from,now)
 var positionID int64
 var proof openingEvidence
 if state=="FILLED_HISTORY_CONFIRMED"{
  proof,positionID=pendingFilledPosition(pos,history,source,symbol,side,ticket,volume,sl,tp)
  if proof.State=="OPEN_CONFIRMED"{
   if positionID==ticket{state="FILLED_POSITION_CONFIRMED"}else{state="FILLED_DISTINCT_HISTORY_ID_CONFIRMED"}
  }
 }
 raw,e:=json.Marshal(struct{State string `json:"state"`;Ticket int64 `json:"ticket"`;PositionID int64 `json:"position_id"`;Position openingEvidence `json:"position"`}{state,ticket,positionID,proof});return string(raw),e
}
