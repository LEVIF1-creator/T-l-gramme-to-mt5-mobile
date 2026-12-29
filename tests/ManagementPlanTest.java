package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;

public final class ManagementPlanTest{
 static int n;
 static BigDecimal d(String x){return new BigDecimal(x);}
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static ChannelFilter.Decision msg(String raw,long target){return ChannelFilter.classify(-100,55,target==0?0:-100,target,raw,Set.of("XAUUSD"));}
 public static void main(String[] args){
  var proof=new ManagementPlan.Evidence(23,"XAUUSD","BUY",d("3000"),d(".03"),d("2990"),d("3050"),true);
  var be=ManagementPlan.plan(msg("SL be",1),proof,null,null,null);
  check(be.allowed()&&be.action().equals("BREAK_EVEN")&&be.sl().compareTo(d("3000"))==0);
  check(!ManagementPlan.plan(msg("SL be",0),proof,null,null,null).allowed());
  check(!ManagementPlan.plan(msg("SL be",1),null,null,null,null).allowed());
  var advanced=new ManagementPlan.Evidence(23,"XAUUSD","BUY",d("3000"),d(".03"),d("3001"),d("3050"),true);
  check(!ManagementPlan.plan(msg("SL be",1),advanced,null,null,null).allowed());
  check(!ManagementPlan.plan(msg("Take partial profits now",1),proof,null,null,null).allowed());
  var partial=ManagementPlan.plan(msg("Take partial profits now",1),proof,d(".5"),d(".01"),d(".01"));
  check(partial.allowed()&&partial.volume().compareTo(d(".01"))==0);
  check(!ManagementPlan.plan(msg("Take partial profits now",1),proof,d("1"),d(".01"),d(".01")).allowed());
  check(ManagementPlan.plan(msg("CLOSE",1),proof,null,null,null).action().equals("CLOSE"));
  var modify=ManagementPlan.plan(msg("SL 3001",1),proof,null,null,null);
  check(modify.allowed()&&modify.tp().compareTo(d("3050"))==0);
  check(!ManagementPlan.plan(msg("CANCEL",1),proof,null,null,null).allowed());
  check(!ManagementPlan.plan(msg("+60 pips",1),proof,null,null,null).allowed());
  System.out.println("ManagementPlan: "+n+" checks passed");
 }
}
