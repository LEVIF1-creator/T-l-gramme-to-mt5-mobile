package mt5bridge
import(
 "testing"
 "time"
 "strings"
 "github.com/voorz/mtapi"
)
func TestClosedPositionEvidence(t *testing.T){
 id:=strings.Repeat("a",64);tag:="RIKO-"+id[:20]
 start:=time.Now().Add(-time.Minute);end:=time.Now()
 opening:=mtapi.Deal{Ticket:1,Order:23,Position:23,Symbol:"XAUUSD",Type:mtapi.TypeBuy,Entry:mtapi.DealEntryIn,Volume:.03,Comment:tag,Time:start}
 partial:=mtapi.Deal{Ticket:2,Order:24,Position:23,Symbol:"XAUUSD",Type:mtapi.TypeSell,Entry:mtapi.DealEntryOut,Volume:.01,Time:start.Add(time.Second)}
 final:=partial;final.Ticket=3;final.Order=25;final.Volume=.02
 good:=[]mtapi.Deal{opening,partial,final}
 prove:=func(p []mtapi.Position,d []mtapi.Deal)bool{return closedPositionEvidence(p,d,id,"XAUUSD","BUY",23,start,end)}
 if !prove(nil,good){t.Fatal("complete close not proven")}
 if prove(nil,nil)||prove(nil,good[:2])||prove(nil,append(append([]mtapi.Deal{},good...),partial)){t.Fatal("incomplete or duplicate history accepted")}
 if prove([]mtapi.Position{{Ticket:23}},good)||prove([]mtapi.Position{{Ticket:42,Comment:tag}},good){t.Fatal("position still exists")}
 bad:=append([]mtapi.Deal{},good...);bad[0].Comment="manual"
 if prove(nil,bad){t.Fatal("wrong ownership")}
 bad=append([]mtapi.Deal{},good...);bad[2].Type=mtapi.TypeBuy
 if prove(nil,bad){t.Fatal("wrong close direction")}
 bad=append([]mtapi.Deal{},good...);bad[2].Time=end.Add(time.Second)
 if prove(nil,bad){t.Fatal("future deal")}
}

func TestDistinctHistoricalPositionID(t *testing.T){
 id:=strings.Repeat("b",64);from:=time.Unix(100,0);to:=time.Unix(200,0)
 open:=mtapi.Deal{Ticket:1,Order:77,Position:88,Symbol:"XAUUSD.s",Type:mtapi.TypeBuy,Entry:mtapi.DealEntryIn,Comment:"RIKO-"+id[:20],Volume:.01,Time:time.Unix(110,0)}
 close:=mtapi.Deal{Ticket:2,Order:99,Position:88,Symbol:open.Symbol,Type:mtapi.TypeSell,Entry:mtapi.DealEntryOut,Volume:.01,Time:time.Unix(120,0)}
 good:=[]mtapi.Deal{open,close}
 prove:=func(p []mtapi.Position,d []mtapi.Deal)bool{return closedPositionEvidence(p,d,id,open.Symbol,"BUY",77,from,to)}
 if !prove(nil,good){t.Fatal("distinct history identifier not reconciled")}
 if prove([]mtapi.Position{{Ticket:88}},good){t.Fatal("still-open position accepted")}
 other:=open;other.Ticket=3;other.Position=89
 if prove(nil,append(append([]mtapi.Deal{},good...),other)){t.Fatal("multiple position ids accepted")}
 other=open;other.Ticket=3;other.Order=66;other.Comment="manual"
 if prove(nil,append(append([]mtapi.Deal{},good...),other)){t.Fatal("netted entry accepted")}
 bad:=close;bad.Position=77
 if prove(nil,[]mtapi.Deal{open,bad}){t.Fatal("wrong close id accepted")}
}
