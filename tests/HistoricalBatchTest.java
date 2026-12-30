package fr.levif.rikomobile;
import java.io.*;
import java.math.*;
import static fr.levif.rikomobile.HistoricalBatch.*;
public final class HistoricalBatchTest {
 static int n;
 static void check(boolean ok){if(!ok)throw new AssertionError("case "+(n+1));n++;}
 interface Attempt{void run()throws Exception;}
 static void reject(Attempt a)throws Exception{try{a.run();throw new AssertionError("expected rejection");}catch(IllegalArgumentException expected){n++;}}
 static final String Q="symbol,time_ms,bid,ask\n",S="id,time_ms,expiry_ms,symbol,side,type,entry,sl,tp,lots\n";
 static String row(String id){return id+",100,200,XAUUSD,BUY,MARKET,3000,2990,3010,0.03\n";}
 static BigDecimal d(String x){return new BigDecimal(x);}
 public static void main(String[] args)throws Exception{
  var book=quotes(new StringReader(Q+"XAUUSD,100,3000,3001\nXAUUSD,101,3010,3011\n"));
  var list=signals(new StringReader(S+row("a")+row("b")),book.symbol());
  var result=run(book,list,d("100"),d("10"),d("2"),d("2"));
  check(result.closed()==2&&result.positive()==2&&result.closedNet().compareTo(d("53.4"))==0);
  reject(()->quotes(new StringReader(Q+"XAUUSD,100,3000,2999\n")));
  reject(()->quotes(new StringReader(Q+"XAUUSD,100,3000,3001\nEURUSD,101,3010,3011\n")));
  reject(()->quotes(new StringReader(Q+"XAUUSD,101,3000,3001\nXAUUSD,100,3010,3011\n")));
  reject(()->signals(new StringReader(S+row("a")+row("a")),book.symbol()));
  reject(()->signals(new StringReader(S+row("a")),"EURUSD"));
  reject(()->signals(new StringReader(S+row("a").replace(",200,",",99,")),book.symbol()));
  reject(()->signals(new StringReader(S+row("a").replace(",2990,",",3020,")),book.symbol()));
  reject(()->quotes(new StringReader(Q+"XAUUSD,100,3e3,3001\n")));
  System.out.println("HistoricalBatch: "+n+" checks passed — independent offline simulations");
 }
}
