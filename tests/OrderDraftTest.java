package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;
public class OrderDraftTest {
 static int n; static long stamp=1000000; static BigDecimal b(String s){return new BigDecimal(s);}
 static void ck(boolean ok,String name){if(!ok)throw new AssertionError(name);n++;System.out.println("PASS "+name);}
 static OrderDraft d(String side,String type,String entry,String sl,String tp){var r=SignalEngine.parse(side+" "+(type.equals("MARKET")?"":type+" ")+"EURUSD "+entry+"\nSL "+sl+"\nTP "+tp,Set.of("EURUSD"));return new OrderDraft(r.signal(),b("0.01"),stamp);}
 static boolean assess(OrderDraft d,String bid,String ask,String spread,String dev,long now){return d.assess(b(bid),b(ask),b(spread),b(dev),now).eligible();}
 public static void main(String[] args){
 var buy=d("BUY","MARKET","1.1","1.09","1.12");var sell=d("SELL","MARKET","1.1","1.12","1.09");
 ck(buy.field(OrderDraft.Field.VOLUME).equals("0.01"),"volume snapshot");ck(buy.field(OrderDraft.Field.ENTRY).equals("1.1"),"entry field");ck(buy.field(OrderDraft.Field.SL).equals("1.09"),"SL field");ck(buy.field(OrderDraft.Field.TP).equals("1.12"),"TP field");ck(buy.field(OrderDraft.Field.SYMBOL).equals("EURUSD"),"symbol field");ck(buy.field(OrderDraft.Field.TYPE).equals("MARKET"),"type field");ck(sell.field(OrderDraft.Field.SIDE).equals("SELL"),"side field");ck(buy.id().equals(d("BUY","MARKET","1.100","1.090","1.120").id()),"stable id");ck(!buy.id().equals(sell.id()),"different id");
 ck(buy.usable(stamp+300000),"expiry boundary");ck(!buy.usable(stamp+300001),"expired");ck(!buy.usable(stamp-1),"future timestamp");
 ck(assess(buy,"1.0999","1.1001","0.0002","0.0001",stamp),"market buy");ck(assess(sell,"1.0999","1.1001","0.0002","0.0001",stamp),"market sell");ck(!assess(buy,"1.0999","1.1001","0.0001","0.0001",stamp),"spread rejected");ck(!assess(buy,"1.101","1.102","0.001","0.0001",stamp),"deviation rejected");ck(!assess(buy,"1.101","1.100","0.001","0.01",stamp),"crossed bid ask");ck(!assess(buy,"0","1.100","2","1",stamp),"zero bid");ck(!assess(buy,"1.0999","1.1001","-1","0.01",stamp),"negative tolerance");ck(!assess(buy,"1.0999","1.1001","0.001","-1",stamp),"negative deviation");ck(!assess(buy,"1.089","1.1","0.02","0.01",stamp),"buy SL already crossed");ck(!assess(sell,"1.1","1.121","0.03","0.01",stamp),"sell SL already crossed");ck(!assess(buy,"1.0999","1.1001","0.001","0.01",stamp+300001),"stale assessment");
 ck(assess(d("BUY","LIMIT","1.09","1.08","1.12"),"1.1","1.101","0.002","0",stamp),"buy limit");ck(!assess(d("BUY","LIMIT","1.11","1.08","1.12"),"1.1","1.101","0.002","0",stamp),"wrong buy limit");ck(assess(d("SELL","LIMIT","1.11","1.12","1.08"),"1.1","1.101","0.002","0",stamp),"sell limit");ck(!assess(d("SELL","LIMIT","1.09","1.12","1.08"),"1.1","1.101","0.002","0",stamp),"wrong sell limit");ck(assess(d("BUY","STOP","1.11","1.08","1.12"),"1.1","1.101","0.002","0",stamp),"buy stop");ck(!assess(d("BUY","STOP","1.09","1.08","1.12"),"1.1","1.101","0.002","0",stamp),"wrong buy stop");ck(assess(d("SELL","STOP","1.09","1.12","1.08"),"1.1","1.101","0.002","0",stamp),"sell stop");ck(!assess(d("SELL","STOP","1.11","1.12","1.08"),"1.1","1.101","0.002","0",stamp),"wrong sell stop");
 ck(!buy.assess(null,b("1"),b("1"),b("1"),stamp).eligible(),"null quote");
 try{new OrderDraft(buy.signal(),b("0"),stamp);throw new AssertionError("invalid volume");}catch(IllegalArgumentException ex){ck(true,"invalid volume blocked");}
 System.out.println(n+" order draft tests passed");
 }
}
