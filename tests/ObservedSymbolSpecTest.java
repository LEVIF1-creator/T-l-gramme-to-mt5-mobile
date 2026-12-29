package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;

public final class ObservedSymbolSpecTest{
 static int n;
 static BigDecimal d(String x){return new BigDecimal(x);}
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static OrderDraft draft(String v,String sl,String tp){
  var s=SignalEngine.parse("XAUUSD BUY 3500\nSL "+sl+"\nTP "+tp,Set.of("XAUUSD"));
  if(!s.ok())throw new AssertionError(s.reason());
  return new OrderDraft(s.signal(),d(v),System.currentTimeMillis());
 }
 public static void main(String[] args){
  var r=ObservedSymbolSpec.forSymbol("PUPrime-Live 6","XAUUSD.s").orElseThrow();
  check(r.volumeAllowed(d("0.01")));
  check(r.volumeAllowed(d("100")));
  check(!r.volumeAllowed(d("0.001")));
  check(!r.volumeAllowed(d("0.015")));
  check(!r.volumeAllowed(d("100.01")));
  check(r.stopDistance().compareTo(d("0.20"))==0);
  check(r.matchesVolumeRules(d(".01"),d("100.0"),d(".010")));
  check(!r.matchesVolumeRules(d(".1"),d("100"),d(".01")));
  check(ObservedSymbolSpec.forSymbol("Other","XAUUSD.s").isEmpty());
  check(ObservedSymbolSpec.forSymbol("PUPrime-Live 6","XAUUSD").isEmpty());
  check(ObservedSymbolSpec.simulationRefusal(r,draft(".01","3499","3501"),d("3500"),d("3500.05")).isEmpty());
  check(ObservedSymbolSpec.simulationRefusal(r,draft(".015","3499","3501"),d("3500"),d("3500.05")).isPresent());
  check(ObservedSymbolSpec.simulationRefusal(r,draft(".01","3499.81","3501"),d("3500"),d("3500.05")).isPresent());
  check(ObservedSymbolSpec.simulationRefusal(r,draft(".01","3499.999","3501"),d("3500"),d("3500.05")).isPresent());
  System.out.println("ObservedSymbolSpec: "+n+" checks passed");
 }
}
