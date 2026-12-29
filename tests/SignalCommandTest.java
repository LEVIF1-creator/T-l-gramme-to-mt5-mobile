package fr.levif.rikomobile;
import java.util.Set;
import static fr.levif.rikomobile.SignalCommand.*;
public final class SignalCommandTest {
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static Result p(long rc,long r,String t){return parse(-100,55,rc,r,t,Set.of("EURUSD"));}
 public static void main(String[] args){
  var o=p(0,0,"BUY EURUSD 1.1000\nSL 1.0950\nTP 1.1100");check(o.ok()&&o.command().kind()==Kind.OPEN);check(o.command().target()==55);
  var c=p(-100,42,"CLOSE");check(c.ok()&&c.command().kind()==Kind.CLOSE);check(c.command().target()==42);
  check(p(-100,42,"Clôturer").ok());check(p(-100,42,"CANCEL").command().kind()==Kind.CANCEL);
  var m=p(-100,42,"MODIFY\nSL: 1.0980\nTP: 1.1200");check(m.ok());check(m.command().sl().toPlainString().equals("1.0980"));check(m.command().tp().toPlainString().equals("1.1200"));
  check(!p(0,0,"CLOSE").ok());check(!p(-200,42,"CLOSE").ok());check(!p(-100,55,"CLOSE").ok());check(!p(-100,42,"CLOSE ALL").ok());check(!p(-100,42,"CLOSE 50%").ok());check(!p(-100,42,"SL: 0").ok());check(!p(-100,42,"SL: 1.2\nSL: 1.3").ok());check(!p(-100,42,"BE").ok());check(!p(-100,42,"UPDATE").ok());check(!p(-100,42,"TP: 1.12\nCLOSE").ok());check(!p(-100,42,"BUY XAUUSD 2000\nSL 1900\nTP 2100").ok());
  check(!sourceOrderId("a",c.command()).equals(sourceOrderId("b",c.command())));
  check(sourceOrderId("a",c.command()).equals(sourceOrderId("a",m.command())));
  System.out.println("SignalCommand: "+n+" checks passed");
 }
}
