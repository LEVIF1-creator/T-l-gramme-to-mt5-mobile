package mt5bridge
import(
 "context"
 "math"
 "testing"
 "time"
 "github.com/voorz/mtapi"
)
func TestFixedRiskAdmission(t *testing.T){
 for _,name:=range []string{"allowed","sell","too much","costs","currency","equity","contract","unsupported","pending","disabled","conversion","nan"}{t.Run(name,func(t *testing.T){
  f,b,i:=fixture();f.positions=nil;f.orders=nil;b.livePilot=true;b.maxTotalLots=.03;b.riskPercent=10;b.riskCurrency="USD";b.riskConversion=1;b.maxSpread=.02;b.maxDeviation=.05;b.deviationPoints=5
  f.account.Currency="USD";f.account.Equity=150
  i.symbol="XAUUSD.s";i.entry=3000.01;i.sl=2990;i.tp=3010
  f.spec=mtapi.Symbol{Name:i.symbol,MinVolume:1000000,MaxVolume:100000000,VolumeStep:1000000,Point:.01,Digits:2,ContractSize:100}
  f.quote=mtapi.Quote{Symbol:i.symbol,Bid:3000,Ask:3000.01,Time:time.Now()}
  switch name{
  case "sell":i.side="SELL";i.entry=3000;i.sl=3010;i.tp=2990
  case "too much":b.riskPercent=1
  case "costs":b.riskCostPerLot=1000
  case "currency":f.account.Currency="EUR"
  case "equity":f.account.Equity=0
  case "contract":f.spec.ContractSize=0
  case "unsupported":i.symbol="OTHER";f.spec.Name=i.symbol;f.quote.Symbol=i.symbol
  case "pending":i.kind="LIMIT";i.entry=2999;b.allowPendingGTC=true
  case "disabled":b.riskPercent=0;b.riskCurrency="";b.riskConversion=0;f.account.Equity=0
  case "conversion":f.account.Currency="EUR";b.riskCurrency="EUR";b.riskConversion=2
  case "nan":b.riskConversion=math.NaN()
  }
  g:=&liveGuardFake{fakeTrade:f}
  o,e:=brokerExecute(context.Background(),g,b,i)
  allowed:=name=="allowed"||name=="sell"||name=="disabled"
  if allowed{if e!=nil||o.state!="ACKNOWLEDGED"||f.calls!=1{t.Fatalf("%+v %v",o,e)}}else if e==nil||o.state!="NOT_SENT"||f.calls!=0{t.Fatalf("risk bypass: %+v %v",o,e)}
 })}
}
