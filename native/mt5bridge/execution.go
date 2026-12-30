package mt5bridge

// Internal execution adapter. Not exposed to Android or called by the
// read-only connector until a broker-supported endpoint/account has been
// independently verified. CI exercises only fake clients.
import (
 "context"
 "errors"
 "math"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

type tradeClient interface {
 Account(context.Context)(mtapi.Account,error)
 Positions(context.Context)([]mtapi.Position,error)
 Orders(context.Context)([]mtapi.Order,error)
 SubscribeQuote(context.Context,string)(mtapi.Quote,error)
 Buy(context.Context,string,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 Sell(context.Context,string,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 BuyLimit(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 SellLimit(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 BuyStop(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 SellStop(context.Context,string,float64,float64,mtapi.TradeOptions)(mtapi.TradeResult,error)
 ClosePosition(context.Context,int64,*mtapi.PositionRef,mtapi.TradeOptions)(mtapi.TradeResult,error)
 PartialClose(context.Context,int64,float64,*mtapi.PositionRef,mtapi.TradeOptions)(mtapi.TradeResult,error)
 ModifyPosition(context.Context,int64,*float64,*float64,*mtapi.PositionRef)(mtapi.TradeResult,error)
 CancelOrder(context.Context,int64,*mtapi.OrderRef)(mtapi.TradeResult,error)
}

var _ tradeClient=(*mtapi.Client)(nil)

type demoBinding struct {
 login int64
 server,group string // exact broker-confirmed account group; not inferred from its name
 maxLots,maxSpread,maxDeviation float64
 deviationPoints uint32
 // Only a future verified broker provisioning step can enable this.
 verified bool
 livePilot bool
 maxTotalLots float64
 fillingIOC bool
 dailyLossCap float64
 dailyLossCurrency string
 allowPendingGTC bool
 riskPercent,riskConversion,riskCostPerLot float64
 riskCurrency string
}

type tradeIntent struct {
 action,side,kind,symbol,sourceID string
 ticket int64 // for management: must come from the account-bound journal
 volume,entry,sl,tp float64
 timestamp time.Time
 originalTimestamp time.Time
}
type tradeOutcome struct {
 state string
 ticket int64
 retcode int
}

func positive(n float64)bool{return n>0&&!math.IsNaN(n)&&!math.IsInf(n,0)}
func fresh(t time.Time,age time.Duration)bool{return !t.IsZero()&&time.Since(t)>=0&&time.Since(t)<=age}
func accountMatches(a mtapi.Account,b demoBinding)bool{
 return b.verified&&b.login>0&&b.server!=""&&b.group!=""&&a.Login==b.login&&a.Server==b.server&&a.Group==b.group
}
func unknown()tradeOutcome{return tradeOutcome{state:"SUBMISSION_UNKNOWN"}}

func classify(r mtapi.TradeResult,err error)tradeOutcome{
 if err!=nil{return unknown()}
 // A successful submission is not proof of execution or full closure.
 // Require subsequent positions/orders/deals reconciliation.
 if (r.Retcode==10008||r.Retcode==10009||r.Retcode==10010)&&r.Order>0{return tradeOutcome{"ACKNOWLEDGED",r.Order,r.Retcode}}
 if r.Retcode==10013{return tradeOutcome{"REJECTED",0,r.Retcode}}
 return tradeOutcome{"SUBMISSION_UNKNOWN",0,r.Retcode}
}

func validLevels(side string,reference,sl,tp float64)bool{
 if !positive(reference)||!positive(sl)||!positive(tp){return false}
 if side=="BUY"{return sl<reference&&reference<tp}
 if side=="SELL"{return tp<reference&&reference<sl}
 return false
}

func brokerExecute(ctx context.Context,c tradeClient,b demoBinding,i tradeIntent)(tradeOutcome,error){
 refused:=tradeOutcome{state:"NOT_SENT"}
 if !b.verified||!positive(b.maxLots)||!positive(b.maxSpread)||!positive(b.maxDeviation)||b.deviationPoints==0{return refused,errors.New("verified demo policy required")}
 if !fresh(i.timestamp,5*time.Minute)||!regexp.MustCompile("^[A-Za-z0-9._-]{3,32}$").MatchString(i.symbol)||!regexp.MustCompile("^[a-f0-9]{64}$").MatchString(i.sourceID){return refused,errors.New("invalid or stale instruction")}
 a,err:=c.Account(ctx);if err!=nil||!accountMatches(a,b){return refused,errors.New("account identity mismatch")}
 opts:=mtapi.TradeOptions{Deviation:b.deviationPoints,Comment:"RIKO-"+i.sourceID[:20],FillingIOC:b.fillingIOC}
 if i.action=="OPEN"{
  if i.ticket!=0||!positive(i.volume)||i.volume>b.maxLots||!validLevels(i.side,i.entry,i.sl,i.tp){return refused,errors.New("opening parameters invalid")}
  if i.kind!="MARKET"&&i.kind!="LIMIT"&&i.kind!="STOP"{return refused,errors.New("order kind invalid")}
  if b.livePilot {
   if i.kind!="MARKET"&&!b.allowPendingGTC{return refused,errors.New("pending GTC authorization required")}
   if e:=checkLiveExposure(ctx,c,b,i);e!=nil{return refused,e}
   if e:=dailyLossAdmission(ctx,c,b,a,time.Now());e!=nil{return refused,e}
  }
  if !openingSizeAllowed(ctx,c,i.symbol,i.side,i.volume){return refused,errors.New("fresh broker volume rules or instrument trade mode unavailable or incompatible")}
  if b.livePilot&&i.kind!="MARKET"{
   spec,_,ok:=readVolumeRules(ctx,c,i.symbol)
   if !ok||!pendingPricePrecision(spec,i){return refused,errors.New("pending price precision unavailable or incompatible")}
  }
  q,err:=c.SubscribeQuote(ctx,i.symbol);if err!=nil||q.Symbol!=i.symbol||!fresh(q.Time,5*time.Second)||!positive(q.Bid)||!positive(q.Ask)||q.Ask<q.Bid||q.Ask-q.Bid>b.maxSpread{return refused,errors.New("quote invalid")}
  buy:=i.side=="BUY";price:=q.Bid;if buy{price=q.Ask}
  if i.kind=="MARKET"{
   if math.Abs(price-i.entry)>b.maxDeviation||!validLevels(i.side,price,i.sl,i.tp)||!validLevels(i.side,map[bool]float64{true:q.Bid,false:q.Ask}[buy],i.sl,i.tp){return refused,errors.New("price or protection outside limits")}
  }else if (i.kind=="LIMIT"&&((buy&&i.entry>=q.Ask)||(!buy&&i.entry<=q.Bid)))||(i.kind=="STOP"&&((buy&&i.entry<=q.Ask)||(!buy&&i.entry>=q.Bid))){return refused,errors.New("pending order on wrong side")}
  if b.livePilot{
   if e:=fixedRiskAdmission(ctx,c,b,i,q);e!=nil{return refused,e}
  }
  if ctx.Err()!=nil{return refused,ctx.Err()}
  if !fresh(i.timestamp,5*time.Minute)||!fresh(q.Time,5*time.Second){return refused,errors.New("instruction or quote expired before submission")}
  opts.SL=i.sl;opts.TP=i.tp
  var r mtapi.TradeResult
  switch i.kind+"/"+i.side {
   case "MARKET/BUY":r,err=c.Buy(ctx,i.symbol,i.volume,opts)
   case "MARKET/SELL":r,err=c.Sell(ctx,i.symbol,i.volume,opts)
   case "LIMIT/BUY":r,err=c.BuyLimit(ctx,i.symbol,i.volume,i.entry,opts)
   case "LIMIT/SELL":r,err=c.SellLimit(ctx,i.symbol,i.volume,i.entry,opts)
   case "STOP/BUY":r,err=c.BuyStop(ctx,i.symbol,i.volume,i.entry,opts)
   case "STOP/SELL":r,err=c.SellStop(ctx,i.symbol,i.volume,i.entry,opts)
  }
  return classify(r,err),nil
 }
 if i.ticket<=0{return refused,errors.New("journal ticket required")}
 if i.action=="CANCEL"{
  orders,err:=c.Orders(ctx);if err!=nil{return refused,errors.New("orders unavailable")}
  for _,o:=range orders{if o.Ticket==i.ticket&&o.Symbol==i.symbol{if ctx.Err()!=nil{return refused,ctx.Err()}
  if !fresh(i.timestamp,5*time.Minute){return refused,errors.New("instruction expired before submission")};r,e:=c.CancelOrder(ctx,i.ticket,nil);return classify(r,e),nil}}
  return refused,errors.New("matching pending order not found")
 }
 if i.action!="CLOSE"&&i.action!="MODIFY"&&i.action!="BREAK_EVEN"&&i.action!="PARTIAL"{return refused,errors.New("unsupported action")}
 positions,err:=c.Positions(ctx);if err!=nil{return refused,errors.New("positions unavailable")}
 for _,p:=range positions{
  if p.Ticket!=i.ticket||p.Symbol!=i.symbol{continue}
  q,e:=c.SubscribeQuote(ctx,i.symbol);if e!=nil||q.Symbol!=i.symbol||!fresh(q.Time,5*time.Second)||!positive(q.Bid)||!positive(q.Ask)||q.Ask<q.Bid{return refused,errors.New("quote unavailable")}
  if ctx.Err()!=nil{return refused,ctx.Err()}
  if !fresh(i.timestamp,5*time.Minute){return refused,errors.New("instruction expired before submission")}
  if i.action=="CLOSE"{r,e:=c.ClosePosition(ctx,i.ticket,nil,opts);return classify(r,e),nil}
  if i.action=="PARTIAL"{
   // Caller must supply a volume validated against the broker's
   // minimum and step; never invent a fraction or close everything.
   if !positive(i.volume)||!positive(p.Volume)||i.volume>=p.Volume{return refused,errors.New("explicit partial volume required")}
   r,e:=c.PartialClose(ctx,i.ticket,i.volume,nil,opts);return classify(r,e),nil
  }
  if i.action=="BREAK_EVEN"{
   if !positive(p.Price)||!positive(p.TP){return refused,errors.New("verified opening price and existing TP required")}
   i.sl=p.Price;i.tp=p.TP
   // Do not worsen a stop that is already beyond entry.
   if (p.Type==mtapi.TypeBuy&&p.SL>=i.sl)||(p.Type==mtapi.TypeSell&&p.SL>0&&p.SL<=i.sl){return refused,errors.New("stop already at or beyond break-even")}
  }
  // Both explicit protections required: do not infer a missing level
  // from a potentially stale or incomplete cached position.
  side:="BUY";reference:=q.Bid;if p.Type==mtapi.TypeSell{side="SELL";reference=q.Ask}else if p.Type!=mtapi.TypeBuy{return refused,errors.New("position type invalid")}
  if !validLevels(side,reference,i.sl,i.tp){return refused,errors.New("modification invalid")}
  r,e:=c.ModifyPosition(ctx,i.ticket,&i.sl,&i.tp,nil);return classify(r,e),nil
 }
 return refused,errors.New("matching position not found")
}

type strictPendingReader interface {
 RikoReadPendingEvidence(context.Context)([]mtapi.RikoPendingEvidence,error)
}

// Until account hedging/netting mode is independently established, never
// add to or net against existing same-symbol exposure. Total volume is
// an explicit user cap across account positions and pending orders.
func checkLiveExposure(ctx context.Context,c tradeClient,b demoBinding,i tradeIntent)error{
 if !positive(b.maxTotalLots){return errors.New("total volume limit absent")}
 book,ok:=c.(strictPendingSnapshot);if !ok{return errors.New("strict trading book unavailable")}
 positions,orders,e:=book.RikoReadTradingEvidence(ctx);if e!=nil||ctx.Err()!=nil{return errors.New("trading book unavailable")}
 total:=i.volume
 for _,v:=range positions {
  if v.Symbol==i.symbol{return errors.New("existing same-symbol position; netting protection")}
  if !positive(v.Volume){return errors.New("invalid position volume")}
  total+=v.Volume
 }
 for _,v:=range orders {
  if v.Symbol==i.symbol{return errors.New("existing same-symbol pending order; netting protection")}
  if v.RemainingRaw==0{return errors.New("invalid pending volume")}
  total+=float64(v.RemainingRaw)/lotUnit
 }
 if !positive(total)||total>b.maxTotalLots+1e-9{return errors.New("total volume cap exceeded")}
 return nil
}

func pendingPricePrecision(spec mtapi.Symbol,i tradeIntent)bool{
 if !positive(spec.Point)||spec.Digits<0||spec.Digits>10{return false}
 for _,price:=range []float64{i.entry,i.sl,i.tp}{
  n:=price/spec.Point
  if !positive(n)||n>1e14||math.Abs(n-math.Round(n))>1e-5{return false}
 }
 return true
}
