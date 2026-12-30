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
