package fr.levif.rikomobile;
import java.math.*;
import java.util.*;

/** Deterministic single-trade historical simulation using ordered bid/ask quotes.
 * Market fills at first eligible quote, limits conservatively at requested price,
 * stops at the observed quote (including gaps). No broker or future data access.
 * Caller must supply contract/currency conversion and estimated costs.
 */
final class HistoricalTradeReplay {
 record Quote(long time,BigDecimal bid,BigDecimal ask){}
 enum State { NOT_FILLED, EXPIRED, OPEN, STOP_LOSS, TAKE_PROFIT }
 record Result(State state,long entryTime,long exitTime,BigDecimal entry,BigDecimal exit,BigDecimal net){}
 static Result run(OrderDraft draft,List<Quote> quotes,BigDecimal cashPerPriceUnitPerLot,BigDecimal roundTripCostPerLot,BigDecimal maxSpread,BigDecimal maxDeviation,long expiry){
  if(draft==null||quotes==null||quotes.size()>1000000||!RiskBudget.positive(cashPerPriceUnitPerLot)||!RiskBudget.nonnegative(roundTripCostPerLot)||!RiskBudget.nonnegative(maxSpread)||!RiskBudget.nonnegative(maxDeviation)||expiry<draft.receivedAt())throw new IllegalArgumentException("Invalid simulation inputs");
  long last=0;
  for(Quote q:quotes){
   if(q==null||q.time()<=last||!RiskBudget.positive(q.bid())||!RiskBudget.positive(q.ask())||q.ask().compareTo(q.bid())<0)throw new IllegalArgumentException("Invalid chronological bid/ask data");
   last=q.time();
  }
  var s=draft.signal();boolean buy=s.side().equals("BUY");
  BigDecimal fill=null;long entered=0;
  for(Quote q:quotes){
   if(q.time()<draft.receivedAt())continue;
   BigDecimal entryQuote=buy?q.ask():q.bid(),exitQuote=buy?q.bid():q.ask();
   if(fill==null){
    if(q.time()>expiry)return new Result(State.EXPIRED,0,0,null,null,null);
    if(q.ask().subtract(q.bid()).compareTo(maxSpread)>0)continue;
    int cmp=entryQuote.compareTo(s.entry());
    boolean trigger=switch(s.type()){case "MARKET" -> entryQuote.subtract(s.entry()).abs().compareTo(maxDeviation)<=0;case "LIMIT" -> buy?cmp<=0:cmp>=0;case "STOP" -> buy?cmp>=0:cmp<=0;default -> false;};
    if(!trigger)continue;
    fill=s.type().equals("LIMIT")?s.entry():entryQuote;entered=q.time();
   }
   boolean sl=buy?exitQuote.compareTo(s.sl())<=0:exitQuote.compareTo(s.sl())>=0;
   boolean tp=buy?exitQuote.compareTo(s.tp())>=0:exitQuote.compareTo(s.tp())<=0;
   if(sl||tp){
    BigDecimal price=sl?exitQuote:s.tp();
    BigDecimal change=buy?price.subtract(fill):fill.subtract(price);
    BigDecimal net=change.multiply(cashPerPriceUnitPerLot).subtract(roundTripCostPerLot).multiply(draft.volume());
    return new Result(sl?State.STOP_LOSS:State.TAKE_PROFIT,entered,q.time(),fill,price,net);
   }
  }
  return new Result(fill==null?State.NOT_FILLED:State.OPEN,entered,0,fill,null,null);
 }
 private HistoricalTradeReplay(){}
}
