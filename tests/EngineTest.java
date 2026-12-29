package fr.levif.rikomobile;
import java.util.Set;
public class EngineTest {
 static int count; static Set<String> sy=Set.of("EURUSD","XAUUSD","BTCUSD");
 static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;System.out.println("PASS "+label);}
 static void ok(String s){check(SignalEngine.parse(s,sy).ok(),s.replace('\n',' '));}
 static void no(String s){check(!SignalEngine.parse(s,sy).ok(),"reject "+String.valueOf(s).replace('\n',' '));}
 public static void main(String[] args){
 ok("BUY EURUSD @ 1.1000\nSL: 1.0950\nTP: 1.1100");ok("XAUUSD SELL 2000\nSL 2010\nTP 1990");ok("ACHAT EURUSD\nENTRÉE 1,1\nSL 1,09\nTP1 1,12");ok("BUY LIMIT XAUUSD 2000\nSL 1990\nTP 2010");ok("EURUSD SELL STOP 1.1\nSL 1.2\nTP 1.0");
 no("BUY LIMIT EURUSD MARKET 1.1\nSL 1.0\nTP 1.2");no("EURUSD SELL STOP NOW 1.1\nSL 1.2\nTP 1.0");no(null);no("");no("BUY EURUSD\nSL 1.09\nTP 1.2");no("BUY EURUSD 1.1\nTP 1.2");no("BUY EURUSD 1.1\nSL 1.2\nTP 1.3");no("SELL EURUSD 1.1\nSL 1.2\nTP 1.3");no("BUY XXX 1.1\nSL 1.0\nTP 1.2");no("BUY EURUSD 1.1-1.2\nSL 1.0\nTP 1.3");no("BUY EURUSD 1.1\nSL 1.0\nTP 1.2\nTP2 1.3");no("BUY EURUSD 1.1\nSL 1.0\nTP 1.2\nSELL EURUSD 1.3");no("CLOSE EURUSD");no("BUY EURUSD 1.1\nSL 0\nTP 1.2");no("BUY EURUSD 1.1\nSL 1.0\nTP 1.2\nSL 1.01");no("ENTRY 1.2\nBUY EURUSD 1.1\nSL 1.0\nTP 1.3");no("BUY EURUSD 1.1\nSL 1.0\nTP 1.2\nprofit guarantee");no("BUY EURUSD 1.1\nSL 1.0\nTP 1.2\nLOT 50");
 var a=SignalEngine.parse("BUY EURUSD 1.100\nSL 1.00\nTP 1.20",sy).signal();var b=SignalEngine.parse("EURUSD BUY 1.1\nSL 1\nTP 1.2",sy).signal();check(SignalEngine.hash(a.canonical()).equals(SignalEngine.hash(b.canonical())),"canonical dedup");check(a.ticket(SignalEngine.lot("0,01")).contains("0.01"),"volume decimal");check(SignalEngine.fresh(1000,999,100),"fresh");check(!SignalEngine.fresh(1000,899,100),"expired");check(!SignalEngine.fresh(1000,1001,100),"future timestamp");for(String lot:new String[]{"0","-1","101","0.00001","text"}){try{SignalEngine.lot(lot);throw new AssertionError(lot);}catch(IllegalArgumentException ex){check(true,"reject lot "+lot);}}System.out.println(count+" tests passed");
 }
}
