package mt5bridge

import (
 "context"
 "errors"
 "time"

 "github.com/voorz/mtapi"
)

// Bind closing operations to the historical identifier before transmission.
// The pinned transport continues to address positions by opening order ticket.
func managementHistoryID(ctx context.Context,c managementClient,i tradeIntent,original string,before openingEvidence)(int64,error){
 now:=time.Now();from:=i.originalTimestamp.Add(-time.Minute)
 if i.originalTimestamp.UnixMilli()<=0||i.originalTimestamp.After(now)||now.Sub(from)>30*24*time.Hour{return 0,errors.New("opening history interval unavailable")}
 r,ok:=c.(strictClosureReader);if !ok{return 0,errors.New("strict history unavailable")}
 deals,e:=r.RikoReadDealEvidence(ctx,from,now);if e!=nil||ctx.Err()!=nil{return 0,errors.New("opening history unavailable")}
 return managementHistoryVolume(deals,i,original,before,from,now)
}
func managementHistoryVolume(deals []mtapi.Deal,i tradeIntent,original string,before openingEvidence,from,to time.Time)(int64,error){
 id,ok:=openingHistoryIdentity(deals,original,i.symbol,i.side,i.ticket,from,to)
 if !ok{return 0,errors.New("historical identity unconfirmed")}
 expected,ok:=volumeUnits(before.Volume);if !ok{return 0,errors.New("invalid live volume")}
 typ:=mtapi.TypeBuy;if i.side=="SELL"{typ=mtapi.TypeSell}
 var in,out int64;seen:=map[int64]bool{}
 for _,d:=range deals{
  if d.Position!=id{continue}
  v,ok:=volumeUnits(d.Volume)
  if !ok||d.Ticket<=0||seen[d.Ticket]||d.Symbol!=i.symbol||d.Time.Before(from)||d.Time.After(to){return 0,errors.New("invalid historical deal")}
  seen[d.Ticket]=true
  switch d.Entry{
  case mtapi.DealEntryIn:
   if d.Type!=typ||d.Order!=i.ticket||in>1<<60-v{return 0,errors.New("unexpected entry")}
   in+=v
  case mtapi.DealEntryOut:
   if d.Type==typ||(d.Type!=mtapi.TypeBuy&&d.Type!=mtapi.TypeSell)||out>1<<60-v{return 0,errors.New("unexpected exit")}
   out+=v
  default:return 0,errors.New("unsupported deal entry")
  }
 }
 if in-out!=expected{return 0,errors.New("history and position volumes differ")}
 return id,nil
}
func confirmHistoricalClose(deals []mtapi.Deal,i tradeIntent,positionID,order int64,expected float64,from,to time.Time)bool{
 units,ok:=volumeUnits(expected)
 if !ok||positionID<=0||order<=0||order==i.ticket||to.Before(from){return false}
 opposite:=mtapi.TypeSell;if i.side=="SELL"{opposite=mtapi.TypeBuy}else if i.side!="BUY"{return false}
 seen:=map[int64]bool{};var total int64
 for _,d:=range deals{
  if d.Order!=order{continue}
  v,ok:=volumeUnits(d.Volume)
  if !ok||d.Ticket<=0||seen[d.Ticket]||d.Position!=positionID||d.Symbol!=i.symbol||d.Type!=opposite||d.Entry!=mtapi.DealEntryOut||d.Time.Before(from)||d.Time.After(to)||v>units-total{return false}
  seen[d.Ticket]=true;total+=v
 }
 return total==units
}
