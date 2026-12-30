package mt5bridge
import(
 "context"
 "errors"
 "math"
 "testing"
 "time"
 "github.com/voorz/mtapi"
)
type lossGuardFake struct{
 *liveGuardFake
 deals []mtapi.Deal
 historyErr error
 reads int
}
func(f *lossGuardFake) RikoReadDealEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,error){f.reads++;return f.deals,f.historyErr}
func TestDailyLossAdmission(t *testing.T){
 for _,name:=range []string{"disabled","under","at limit","profits do not refill","wrong currency","read failure","duplicate","nan","old record","management unaffected"}{
  t.Run(name,func(t *testing.T){
   f,b,i:=fixture();f.account.Currency="EUR";f.positions=nil;f.orders=nil
   b.livePilot=true;b.maxTotalLots=.03;b.dailyLossCap=10;b.dailyLossCurrency="EUR"
   g:=&lossGuardFake{liveGuardFake:&liveGuardFake{fakeTrade:f}}
   now:=time.Now();when:=now
   g.deals=[]mtapi.Deal{{Ticket:1,Time:when,Profit:-5,Commission:-1}}
   switch name{
    case "disabled":b.dailyLossCap=0;g.historyErr=errors.New("unavailable")
    case "at limit":g.deals[0].Profit=-9
    case "profits do not refill":g.deals[0].Profit=-10;g.deals=append(g.deals,mtapi.Deal{Ticket:2,Time:when,Profit:100})
    case "wrong currency":b.dailyLossCurrency="USD"
    case "read failure":g.historyErr=errors.New("unavailable")
    case "duplicate":g.deals=append(g.deals,g.deals[0])
    case "nan":g.deals[0].Profit=math.NaN()
    case "old record":g.deals[0].Time=utcDayStart(now).Add(-time.Second)
    case "management unaffected":g.historyErr=errors.New("unavailable");f.positions=[]mtapi.Position{{Ticket:23,Symbol:i.symbol,Type:mtapi.TypeBuy,Volume:.01,Price:1.099,SL:1.095,TP:1.11}};i.action="CLOSE";i.ticket=23
   }
   o,e:=brokerExecute(context.Background(),g,b,i)
   allowed:=name=="under"||name=="disabled"||name=="management unaffected"
   if allowed{if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1{t.Fatalf("expected admission: %+v %v",o,e)}}else if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatalf("risk refusal failed: %+v %v",o,e)}
   if (name=="disabled"||name=="management unaffected")&&g.reads!=0{t.Fatal("unnecessary history read")}
  })
 }
}
