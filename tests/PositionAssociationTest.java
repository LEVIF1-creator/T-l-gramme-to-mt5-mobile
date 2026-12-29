package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.*;
import static fr.levif.rikomobile.PositionAssociation.*;

public final class PositionAssociationTest{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static BigDecimal d(String x){return new BigDecimal(x);}
 static Position p(String a,long c,long m,long ticket,String vol,boolean verified){return new Position(a,c,m,ticket,"XAUUSD",d("3000"),d(vol),d("3010"),d("2950"),verified);}
 public static void main(String[] args){
  String a=SignalEngine.hash("a"),b=SignalEngine.hash("b");
  var first=p(a,-100,1,123,"0.03",true);
  var second=p(a,-100,2,124,"0.01",true);
  var other=p(b,-100,1,125,"0.03",true);
  var cross=p(a,-101,1,126,"0.03",true);
  var unverified=p(a,-100,3,127,"0.03",false);
  var all=List.of(first,second,other,cross,unverified);
  check(resolve(a,-100,1,all,false).position().equals(first));
  check(resolve(a,-100,2,all,false).position().equals(second));
  check(!resolve(a,-100,3,all,false).ok());
  check(!resolve(a,-100,0,all,true).ok());
  check(!resolve(a,-100,0,List.of(first),false).ok());
  check(resolve(a,-100,0,List.of(first,other,cross,unverified),true).position().equals(first));
  check(!resolve(a,-100,99,List.of(first),true).ok());
  check(!resolve(a,-100,1,List.of(first,first),false).ok());
  check(!resolve(a,-100,1,List.of(other,cross),false).ok());
  check(breakEven(first).compareTo(d("3000"))==0);
  check(partialVolume(first,d("0.5"),d("0.01"),d("0.01")).orElseThrow().compareTo(d("0.01"))==0);
  check(partialVolume(second,d("0.5"),d("0.01"),d("0.01")).isEmpty());
  check(partialVolume(first,null,d("0.01"),d("0.01")).isEmpty());
  check(partialVolume(first,d("1"),d("0.01"),d("0.01")).isEmpty());
  check(partialVolume(first,d("0.1"),d("0.01"),d("0.01")).isEmpty());
  check(partialVolume(first,d("0.9"),d("0.02"),d("0.01")).isEmpty());
  System.out.println("PositionAssociation: "+n+" checks passed");
 }
}
