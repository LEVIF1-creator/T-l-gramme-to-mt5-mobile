package mt5bridge
import(
 "context"
 "testing"
 "time"
 "github.com/voorz/mtapi"
)
type strictManagementFake struct{*managementFake; historyErr error}
func(f *strictManagementFake) RikoReadPositionEvidence(context.Context)([]mtapi.Position,error){return f.positions,f.historyErr}
func(f *strictManagementFake) RikoReadDealEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,error){return f.deals,f.historyErr}
func TestLiveManagementDistinctHistory(t *testing.T){
 for _,name:=range []string{"close","partial","missing origin","wrong id","wrong direction","duplicate","extra entry"}{t.Run(name,func(t *testing.T){
  action:="CLOSE";if name=="partial"{action="PARTIAL"}
  s,a,z,i,original:=managementFixture(action)
  s.binding.livePilot=true
  i.originalTimestamp=time.Now().Add(-time.Hour)
  a.result.Order=99
  a.spec=mtapi.Symbol{Name:i.symbol,MinVolume:1000000,MaxVolume:100000000,VolumeStep:1000000}
  opening:=mtapi.Deal{Ticket:1,Order:i.ticket,Position:88,Symbol:i.symbol,Type:mtapi.TypeBuy,Entry:mtapi.DealEntryIn,Comment:"RIKO-"+original[:20],Volume:.03,Time:i.originalTimestamp}
  a.deals=[]mtapi.Deal{opening}
  close:=mtapi.Deal{Ticket:2,Order:99,Position:88,Symbol:i.symbol,Type:mtapi.TypeSell,Entry:mtapi.DealEntryOut,Volume:.03,Time:time.Now()}
  z.positions=nil
  if action=="PARTIAL"{close.Volume=.01;z.positions=append([]mtapi.Position(nil),a.positions...);z.positions[0].Volume=.02}
  switch name{
  case "missing origin":a.deals=nil
  case "wrong id":close.Position=i.ticket
  case "wrong direction":close.Type=mtapi.TypeBuy
  case "extra entry":extra:=opening;extra.Order=44;extra.Ticket=3;extra.Comment="manual";a.deals=append(a.deals,extra)
  }
  z.deals=[]mtapi.Deal{close};if name=="duplicate"{z.deals=append(z.deals,close)}
  first,second:=&strictManagementFake{managementFake:a},&strictManagementFake{managementFake:z}
  reads:=0;s.freshManage=func(context.Context)(managementClient,func(),error){reads++;if reads==1{return first,func(){},nil};return second,func(){},nil}
  o,_:=s.manage(original,i)
  want,calls:="SUBMISSION_UNKNOWN",1
  if name=="close"||name=="partial"{want="MANAGEMENT_CONFIRMED"}
  if name=="missing origin"||name=="extra entry"{want="NOT_SENT";calls=0}
  if o.state!=want||a.calls!=calls{t.Fatalf("%+v calls=%d want %s/%d",o,a.calls,want,calls)}
 })}
}
