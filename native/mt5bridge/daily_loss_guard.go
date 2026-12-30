package mt5bridge

import (
 "context"
 "errors"
 "math"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Account-wide gross negative deal totals for the UTC calendar day.
// Profitable deals cannot refill this allowance. Negative non-trade
// records are counted conservatively, including withdrawals if present.
// This is an admission brake, not a guaranteed maximum account loss.
type strictDailyHistory interface{
 RikoReadDealEvidence(context.Context,time.Time,time.Time)([]mtapi.Deal,error)
}
func utcDayStart(now time.Time)time.Time{
 t:=now.UTC()
 return time.Date(t.Year(),t.Month(),t.Day(),0,0,0,0,time.UTC)
}
func dailyNegativeTotal(deals []mtapi.Deal,from,to time.Time)(float64,error){
 if from.IsZero()||to.Before(from){return 0,errors.New("invalid history interval")}
 seen:=map[int64]bool{}
 total:=0.0
 for _,d:=range deals{
  if d.Ticket<=0||seen[d.Ticket]||d.Time.Before(from)||d.Time.After(to){return 0,errors.New("invalid history identity or timestamp")}
  seen[d.Ticket]=true
  for _,v:=range []float64{d.Profit,d.Commission,d.Swap}{if math.IsNaN(v)||math.IsInf(v,0){return 0,errors.New("invalid history amounts")}}
  net:=d.Profit+d.Commission+d.Swap
  if math.IsNaN(net)||math.IsInf(net,0){return 0,errors.New("invalid deal total")}
  if net<0{total-=net}
  if math.IsInf(total,0){return 0,errors.New("invalid daily total")}
 }
 return total,nil
}
func dailyLossAdmission(ctx context.Context,c tradeClient,b demoBinding,a mtapi.Account,now time.Time)error{
 if b.dailyLossCap==0{return nil}
 if !positive(b.dailyLossCap)||!regexp.MustCompile("^[A-Z]{3}$").MatchString(b.dailyLossCurrency)||a.Currency!=b.dailyLossCurrency{return errors.New("daily loss policy or account currency mismatch")}
 reader,ok:=c.(strictDailyHistory);if !ok{return errors.New("strict daily history unavailable")}
 from:=utcDayStart(now)
 deals,e:=reader.RikoReadDealEvidence(ctx,from,now)
 if e!=nil||ctx.Err()!=nil{return errors.New("daily history unavailable; opening refused")}
 total,e:=dailyNegativeTotal(deals,from,now)
 if e!=nil{return e}
 if !time.Now().UTC().Truncate(24*time.Hour).Equal(from){return errors.New("UTC day changed during risk check")}
 if total>=b.dailyLossCap-1e-9{return errors.New("daily realized loss threshold reached")}
 return nil
}
