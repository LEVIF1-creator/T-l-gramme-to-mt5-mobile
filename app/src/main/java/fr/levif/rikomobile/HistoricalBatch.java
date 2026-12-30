package fr.levif.rikomobile;

import java.io.*;
import java.math.*;
import java.util.*;

/** Bounded, strictly formatted local CSV replay. Independent trades, not portfolio simulation. */
final class HistoricalBatch {
 static final int MAX_QUOTES=100000,MAX_SIGNALS=1000;
 static final long MAX_WORK=20_000_000L;
 record QuoteBook(String symbol,List<HistoricalTradeReplay.Quote> quotes){}
 record SignalRow(String id,OrderDraft draft,long expiry){}
 record Row(String id,HistoricalTradeReplay.Result result){}
 record Report(List<Row> rows,int closed,int positive,int negative,BigDecimal closedNet){}
 private static String[] fields(String line,int n){
  if(line.length()>512)throw new IllegalArgumentException("Ligne CSV trop longue");
  String[] f=line.split(",",-1);
  if(f.length!=n)throw new IllegalArgumentException("Nombre de colonnes invalide");
  for(String s:f)if(s.isEmpty()||!s.equals(s.strip()))throw new IllegalArgumentException("Champ vide ou espaces");
  return f;
 }
 static BigDecimal number(String s){
  if(s==null||!s.matches("[0-9]{1,14}(\\.[0-9]{1,8})?"))throw new IllegalArgumentException("Nombre décimal invalide");
  return new BigDecimal(s);
 }
 static long timestamp(String s){
  if(!s.matches("[0-9]{1,15}"))throw new IllegalArgumentException("Horodatage invalide");
  long t=Long.parseLong(s);if(t<=0)throw new IllegalArgumentException("Horodatage positif requis");return t;
 }
 static QuoteBook quotes(Reader source)throws IOException{
  BufferedReader r=new BufferedReader(source);
  if(!"symbol,time_ms,bid,ask".equals(r.readLine()))throw new IllegalArgumentException("En-tête cotations invalide");
  ArrayList<HistoricalTradeReplay.Quote> out=new ArrayList<>();
  String line,symbol=null;long last=0;
  while((line=r.readLine())!=null){
   if(out.size()>=MAX_QUOTES)throw new IllegalArgumentException("Trop de cotations");
   String[] f=fields(line,4);
   if(!f[0].matches("[A-Z][A-Z0-9._-]{2,19}"))throw new IllegalArgumentException("Symbole invalide");
   if(symbol==null)symbol=f[0];else if(!symbol.equals(f[0]))throw new IllegalArgumentException("Un seul instrument par fichier");
   long t=timestamp(f[1]);BigDecimal bid=number(f[2]),ask=number(f[3]);
   if(t<=last||bid.signum()<=0||ask.compareTo(bid)<0)throw new IllegalArgumentException("Cotations non chronologiques ou spread invalide");
   out.add(new HistoricalTradeReplay.Quote(t,bid,ask));last=t;
  }
  if(out.isEmpty())throw new IllegalArgumentException("Aucune cotation");
  return new QuoteBook(symbol,List.copyOf(out));
 }
 static List<SignalRow> signals(Reader source,String symbol)throws IOException{
  BufferedReader r=new BufferedReader(source);
  if(!"id,time_ms,expiry_ms,symbol,side,type,entry,sl,tp,lots".equals(r.readLine()))throw new IllegalArgumentException("En-tête signaux invalide");
  ArrayList<SignalRow> out=new ArrayList<>();Set<String> seen=new HashSet<>();String line;long last=0;
  while((line=r.readLine())!=null){
   if(out.size()>=MAX_SIGNALS)throw new IllegalArgumentException("Trop de signaux");
   String[] f=fields(line,10);
   if(!f[0].matches("[A-Za-z0-9_-]{1,64}")||!seen.add(f[0])||!symbol.equals(f[3])||!Set.of("BUY","SELL").contains(f[4])||!Set.of("MARKET","LIMIT","STOP").contains(f[5]))throw new IllegalArgumentException("Identité, instrument ou type de signal invalide");
   long t=timestamp(f[1]),expiry=timestamp(f[2]);if(t<last||expiry<t)throw new IllegalArgumentException("Ordre chronologique ou expiration invalide");
   BigDecimal entry=number(f[6]),sl=number(f[7]),tp=number(f[8]),lots=number(f[9]);
   var parsed=SignalEngine.parse(f[4]+" "+(f[5].equals("MARKET")?"":f[5]+" ")+symbol+" "+entry.toPlainString()+"\nSL "+sl.toPlainString()+"\nTP "+tp.toPlainString(),Set.of(symbol));
   if(!parsed.ok())throw new IllegalArgumentException("Signal invalide");
   out.add(new SignalRow(f[0],new OrderDraft(parsed.signal(),lots,t),expiry));last=t;
  }
  if(out.isEmpty())throw new IllegalArgumentException("Aucun signal");
  return List.copyOf(out);
 }
 static Report run(QuoteBook book,List<SignalRow> signals,BigDecimal cash,BigDecimal cost,BigDecimal spread,BigDecimal deviation){
  if(book==null||signals==null||signals.isEmpty()||signals.size()>MAX_SIGNALS||book.quotes().size()>MAX_QUOTES||(long)signals.size()*book.quotes().size()>MAX_WORK)throw new IllegalArgumentException("Lot de simulation trop important");
  List<Row> out=new ArrayList<>();int closed=0,positive=0,negative=0;BigDecimal net=BigDecimal.ZERO;
  for(SignalRow s:signals){
   if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Simulation interrompue");
   if(!book.symbol().equals(s.draft().signal().symbol()))throw new IllegalArgumentException("Instrument différent");
   var result=HistoricalTradeReplay.run(s.draft(),book.quotes(),cash,cost,spread,deviation,s.expiry());
   out.add(new Row(s.id(),result));
   if(result.net()!=null){closed++;net=net.add(result.net());if(result.net().signum()>0)positive++;if(result.net().signum()<0)negative++;}
  }
  return new Report(List.copyOf(out),closed,positive,negative,net);
 }
 private HistoricalBatch(){}
}
