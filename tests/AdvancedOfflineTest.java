package fr.levif.rikomobile;
import java.math.*;
import java.util.*;
import static fr.levif.rikomobile.HistoricalTradeReplay.*;
public final class AdvancedOfflineTest{
 static int n;
 static BigDecimal d(String x){return new BigDecimal(x);}
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static void reject(Runnable r){try{r.run();throw new AssertionError("expected refusal");}catch(IllegalArgumentException expected){n++;}}
 static Quote q(long t,String bid,String ask){return new Quote(t,d(bid),d(ask));}
 static OrderDraft draft(String kind,String side,String entry,String sl,String tp){
  return new OrderDraft(SignalEngine.parse(side+" "+kind+" XAUUSD "+entry+"\nSL "+sl+"\nTP "+tp,Set.of("XAUUSD")).signal(),d(".03"),100);
 }
 public static void main(String[] args){
  var rules=new RiskBudget.Rules(d(".01"),d("10"),d(".01"),d("100"),d("10"));
  var size=RiskBudget.size(d("1000"),d(".01"),d("20"),d("-5"),d("0"),d("3000"),d("2990"),rules);
  check(!size.allowed());
  size=RiskBudget.size(d("10000"),d(".01"),d("200"),d("-5"),d("0"),d("3000"),d("2990"),rules);
  check(size.allowed()&&size.lots().compareTo(d(".09"))==0&&size.estimatedLoss().compareTo(d("100"))<=0);
  check(!RiskBudget.size(d("10000"),d(".01"),d("200"),d("-200"),d("0"),d("3000"),d("2990"),rules).allowed());
  var legs=List.of(new TargetAllocation.Leg(d("3010"),d(".5")),new TargetAllocation.Leg(d("3020"),d(".5")));
  var alloc=TargetAllocation.plan("BUY",d("3000"),d(".03"),d(".01"),d(".01"),legs);
  check(alloc.get(0).lots().compareTo(d(".01"))==0&&alloc.get(1).lots().compareTo(d(".02"))==0);
  reject(()->TargetAllocation.plan("BUY",d("3000"),d(".01"),d(".01"),d(".01"),legs));
  reject(()->TargetAllocation.plan("SELL",d("3000"),d(".03"),d(".01"),d(".01"),legs));
  var buy=draft("","BUY","3000","2990","3010");
  var r=run(buy,List.of(q(99,"2999","3000"),q(100,"3000","3001"),q(101,"3010","3011")),d("100"),d("10"),d("2"),d("2"),200);
  check(r.state()==State.TAKE_PROFIT&&r.entryTime()==100&&r.net().compareTo(d("26.7"))==0);
  r=run(buy,List.of(q(100,"3000","3001"),q(101,"2980","2981")),d("100"),d("10"),d("2"),d("2"),200);
  check(r.state()==State.STOP_LOSS&&r.exit().compareTo(d("2980"))==0);
  var limit=draft("LIMIT","BUY","2990","2980","3010");
  r=run(limit,List.of(q(100,"3000","3001"),q(101,"2988","2989"),q(102,"3010","3011")),d("100"),d("10"),d("2"),d("2"),200);
  check(r.state()==State.TAKE_PROFIT&&r.entryTime()==101&&r.entry().compareTo(d("2990"))==0);
  var stop=draft("STOP","SELL","2990","3000","2980");
  r=run(stop,List.of(q(100,"3000","3001"),q(101,"2988","2989"),q(102,"2979","2980")),d("100"),d("10"),d("2"),d("2"),200);
  check(r.state()==State.TAKE_PROFIT&&r.entry().compareTo(d("2988"))==0);
  r=run(limit,List.of(q(201,"2988","2989")),d("100"),d("10"),d("2"),d("2"),200);
  check(r.state()==State.EXPIRED);
  reject(()->run(buy,List.of(q(101,"3000","3001"),q(100,"3000","3001")),d("100"),d("10"),d("2"),d("2"),200));
  System.out.println("AdvancedOffline: "+n+" checks passed — no broker access");
 }
}
