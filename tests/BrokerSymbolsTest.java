package fr.levif.rikomobile;

public final class BrokerSymbolsTest{
 static int n;
 static void expect(String server,String source,String expected){
  if(!expected.equals(BrokerSymbols.resolve(server,source)))throw new AssertionError(server+" "+source);
  n++;
 }
 public static void main(String[] args){
  expect("PUPrime-Live 6","XAUUSD","XAUUSD.s");
  expect("PUPrime-Live 6","XAUUSD.S","XAUUSD.s");
  expect("PUPrime-Live 6","XAUUSD.s","XAUUSD.s");
  expect(" puprime-live 6 ","xauusd","XAUUSD.s");
  expect("PUPrime-Live 6","BTCUSD","BTCUSD");
  expect("PUPrime-Live 6","EURUSD","EURUSD");
  expect("PUPrime-Live 5","XAUUSD","XAUUSD");
  expect("PUPrime-Demo","XAUUSD","XAUUSD");
  expect("Other","XAUUSD.s","XAUUSD.s");
  var parsed=SignalEngine.parse("XAUUSD SELL 3600\nSL 3610\nTP 3550",java.util.Set.of("XAUUSD"));
  if(!parsed.ok()||!parsed.signal().symbol().equals("XAUUSD")||!BrokerSymbols.resolve("PUPrime-Live 6",parsed.signal().symbol()).equals("XAUUSD.s"))throw new AssertionError("source changed");
  n++;
  for(String bad:new String[]{"","XAU USD","XAUUSD/other"}){
   try{BrokerSymbols.resolve("PUPrime-Live 6",bad);throw new AssertionError("Accepted invalid input");}catch(IllegalArgumentException expected){n++;}
  }
  System.out.println("BrokerSymbols: "+n+" checks passed");
 }
}
