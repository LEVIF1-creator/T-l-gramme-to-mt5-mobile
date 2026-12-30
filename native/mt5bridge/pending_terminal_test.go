package mt5bridge

import(
 "testing"
 "time"
 "strings"
 "github.com/voorz/mtapi"
)
func TestPendingTerminal(t *testing.T){
 source:=strings.Repeat("a",64);tag:="RIKO-"+source[:20]
 from:=time.Unix(100,0);to:=time.Unix(200,0)
 o:=mtapi.RikoHistoryOrderEvidence{Ticket:77,Symbol:"XAUUSD.s",Type:2,State:2,Setup:110,Done:150,VolumeRaw:1000000,RemainingRaw:1000000,Price:3000,Comment:tag}
 prove:=func(p []mtapi.Position,ord []mtapi.RikoPendingEvidence,d []mtapi.Deal,h []mtapi.RikoHistoryOrderEvidence)string{return pendingTerminal(p,ord,d,h,source,o.Symbol,"BUY","LIMIT",77,3000,.01,from,to)}
 if prove(nil,nil,nil,[]mtapi.RikoHistoryOrderEvidence{o})!="CANCELLED_CONFIRMED"{t.Fatal("cancellation not confirmed")}
 x:=o;x.State=6
 if prove(nil,nil,nil,[]mtapi.RikoHistoryOrderEvidence{x})!="EXPIRED_CONFIRMED"{t.Fatal("expiration not confirmed")}
 for _,bad:=range []mtapi.RikoHistoryOrderEvidence{func()mtapi.RikoHistoryOrderEvidence{v:=o;v.Comment="other";return v}(),func()mtapi.RikoHistoryOrderEvidence{v:=o;v.RemainingRaw=0;return v}(),func()mtapi.RikoHistoryOrderEvidence{v:=o;v.Done=201;return v}()}{
  if prove(nil,nil,nil,[]mtapi.RikoHistoryOrderEvidence{bad})!="UNCONFIRMED"{t.Fatal("invalid terminal accepted")}
 }
 if prove(nil,nil,nil,nil)!="UNCONFIRMED"||prove(nil,[]mtapi.RikoPendingEvidence{{Ticket:77}},nil,[]mtapi.RikoHistoryOrderEvidence{o})!="UNCONFIRMED"||prove([]mtapi.Position{{Comment:tag}},nil,nil,[]mtapi.RikoHistoryOrderEvidence{o})!="UNCONFIRMED"{t.Fatal("conflicting snapshot accepted")}
 x=o;x.State=4;x.PositionID=88;x.RemainingRaw=0
 d:=mtapi.Deal{Ticket:1,Order:77,Position:88,Symbol:o.Symbol,Entry:mtapi.DealEntryIn,Type:mtapi.TypeBuy,Volume:.01,Comment:tag,Time:time.Unix(150,0)}
 if prove(nil,nil,[]mtapi.Deal{d},[]mtapi.RikoHistoryOrderEvidence{x})!="FILLED_HISTORY_CONFIRMED"{t.Fatal("filled order history not confirmed")}
 if prove(nil,nil,nil,[]mtapi.RikoHistoryOrderEvidence{x})!="UNCONFIRMED"||prove(nil,nil,[]mtapi.Deal{d,d},[]mtapi.RikoHistoryOrderEvidence{x})!="UNCONFIRMED"{t.Fatal("missing or duplicate fill accepted")}
}

func TestPendingFilledPosition(t *testing.T){
 source:=strings.Repeat("a",64)
 pos:=mtapi.Position{Ticket:77,Symbol:"XAUUSD.s",Type:mtapi.TypeBuy,Volume:.01,Price:3000,SL:2990,TP:3010,Comment:"RIKO-"+source[:20]}
 h:=mtapi.RikoHistoryOrderEvidence{Ticket:77,PositionID:77}
 check:=func(p []mtapi.Position,o mtapi.RikoHistoryOrderEvidence)bool{
  proof,_:=pendingFilledPosition(p,[]mtapi.RikoHistoryOrderEvidence{o},source,pos.Symbol,"BUY",77,.01,2990,3010)
  return proof.State=="OPEN_CONFIRMED"
 }
 if !check([]mtapi.Position{pos},h){t.Fatal("matching position not confirmed")}
 bad:=h;bad.PositionID=88
 if !check([]mtapi.Position{pos},bad){t.Fatal("distinct history id rejected despite matching opening ticket")}
 if check(nil,h)||check([]mtapi.Position{pos,pos},h){t.Fatal("ambiguous fill promoted")}
 for _,change:=range []func(*mtapi.Position){
  func(p *mtapi.Position){p.Comment="manual"},func(p *mtapi.Position){p.Volume=.02},func(p *mtapi.Position){p.SL=0},func(p *mtapi.Position){p.TP=0},func(p *mtapi.Position){p.Type=mtapi.TypeSell},
 }{p:=pos;change(&p);if check([]mtapi.Position{p},h){t.Fatal("incorrect position promoted")}}
 if check([]mtapi.Position{pos,{Ticket:88,Symbol:pos.Symbol}},h){t.Fatal("competing position promoted")}
}
