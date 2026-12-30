package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;
public final class MultiTargetSignalTest {
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static MultiTargetSignal.Result parse(String raw){return MultiTargetSignal.inspect(raw,Set.of("XAUUSD"));}
 public static void main(String[] args){
  String buy="BUY XAUUSD 3000\nSL 2990\nTP1 3010\nTP2 3020\nTP3 3030";
  var r=parse(buy);
  check(r!=null&&r.valid()&&r.targets().size()==3);
  check(r.select(MultiTargetSignal.REFUSE)==null&&r.select("UNKNOWN")==null);
  var first=r.select(MultiTargetSignal.FIRST);var last=r.select(MultiTargetSignal.LAST);
  check(first.tp().compareTo(new BigDecimal("3010"))==0&&last.tp().compareTo(new BigDecimal("3030"))==0);
  check(new OrderDraft(last,new BigDecimal(".01"),100).volume().compareTo(new BigDecimal(".01"))==0);
  check(parse("SELL STOP XAUUSD 3000\nSL 3010\nTP1 2990\nTP2 2980").valid());
  check(parse("BUY XAUUSD 3000\nSL 2990\nTP1 3010")==null);
  check(!SignalEngine.parse(buy,Set.of("XAUUSD")).ok());
  for(String bad:new String[]{
   buy.replace("TP2","TP3"),buy.replace("TP2 3020","TP2 3005"),buy.replace("TP2 3020","TP2 3010"),
   buy.replace("TP2 3020","TP2 open"),buy.replace("TP1 3010\n",""),buy+"\nTP 3040",buy+"\nCLOSE",
   buy.replace("XAUUSD","EURUSD"),buy.replace("SL 2990","SL 3001")
  }){var x=parse(bad);check(x!=null&&!x.valid()&&x.select(MultiTargetSignal.FIRST)==null);}
  System.out.println("MultiTargetSignal: "+n+" checks passed — fixed lot preserved");
 }
}
