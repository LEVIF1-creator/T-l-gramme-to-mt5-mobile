package mt5bridge

import (
 "context"
 "errors"
 "math"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Optional per-order estimate. USD P/L for the explicitly supported gold
// contract, converted using the owner's declared account-currency factor.
// This is NOT a guaranteed stop-loss or an account-wide exposure limit.
func validFixedRiskPolicy(b demoBinding)bool{
 if b.riskPercent==0{return b.riskCurrency==""&&b.riskConversion==0&&b.riskCostPerLot==0}
 return positive(b.riskPercent)&&b.riskPercent<=100&&regexp.MustCompile("^[A-Z]{3}$").MatchString(b.riskCurrency)&&positive(b.riskConversion)&&
  (b.riskCurrency!="USD"||b.riskConversion==1)&&b.riskCostPerLot>=0&&!math.IsNaN(b.riskCostPerLot)&&!math.IsInf(b.riskCostPerLot,0)
}
func estimatedFixedRisk(b demoBinding,a mtapi.Account,spec mtapi.Symbol,i tradeIntent,q mtapi.Quote)(float64,float64,error){
 if !validFixedRiskPolicy(b)||!positive(b.riskPercent)||a.Currency!=b.riskCurrency||!positive(a.Equity){return 0,0,errors.New("risk equity or currency unavailable")}
 if i.symbol!="XAUUSD.s"||spec.Name!=i.symbol||!positive(spec.ContractSize)||!positive(spec.Point)||!volumeAllowed(spec,i.volume)||i.kind!="MARKET"{return 0,0,errors.New("risk calculation restricted to supported gold market orders")}
 if !validLevels(i.side,i.entry,i.sl,i.tp)||!positive(q.Bid)||!positive(q.Ask)||q.Ask<q.Bid||q.Symbol!=i.symbol{return 0,0,errors.New("risk quote or protections invalid")}
 // Allow for the larger of the two configured price deviation bounds.
 // Execution gaps and slippage may exceed this estimate.
 buffer:=math.Max(b.maxDeviation,float64(b.deviationPoints)*spec.Point)
 var distance float64
 if i.side=="BUY"{distance=math.Max(i.entry,q.Ask)+buffer-i.sl}else{distance=i.sl-(math.Min(i.entry,q.Bid)-buffer)}
 loss:=i.volume*(distance*spec.ContractSize*b.riskConversion+b.riskCostPerLot)
 budget:=a.Equity*(b.riskPercent/100)
 if !positive(distance)||!positive(loss)||!positive(budget){return 0,0,errors.New("invalid risk estimate")}
 return loss,budget,nil
}
func fixedRiskAdmission(ctx context.Context,c tradeClient,b demoBinding,i tradeIntent,q mtapi.Quote)error{
 if b.riskPercent==0{return nil}
 if i.kind!="MARKET"{return errors.New("proportional risk guard: pending fill risk not qualified")}
 spec,_,ok:=readVolumeRules(ctx,c,i.symbol)
 if !ok{return errors.New("risk contract specification unavailable")}
 a,e:=c.Account(ctx)
 if e!=nil||!accountMatches(a,b)||ctx.Err()!=nil||!fresh(q.Time,5*time.Second){return errors.New("fresh account or quote unavailable for risk check")}
 loss,budget,e:=estimatedFixedRisk(b,a,spec,i,q)
 if e!=nil{return e}
 if loss>budget{return errors.New("fixed lot exceeds configured estimated risk cap")}
 return nil
}
