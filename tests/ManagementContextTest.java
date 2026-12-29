package fr.levif.rikomobile;
import java.util.Set;

public final class ManagementContextTest{
 static int n;
 static long call(ManagementContext c,long chat,long id,long time,long target,String raw){
  long rc=target==0?0:chat;
  var d=ChannelFilter.classify(chat,id,rc,target,raw,Set.of("XAUUSD"));
  return c.observe(chat,id,time,rc,target,raw,d);
 }
 static void check(boolean yes){if(!yes)throw new AssertionError("case "+(n+1));n++;}
 public static void main(String[] args){
  var c=new ManagementContext();long chat=-100,t=100000;
  c.accepted(chat,1,t);
  check(call(c,chat,2,t+1000,1,"+100 pips ✅ RR:1")==0);
  check(call(c,chat,3,t+2000,0,"SL be")==1);
  check(call(c,chat,4,t+3000,0,"SL be")==0);
  check(call(c,chat,5,t+4000,1,"+200 pips, RR:2 👑")==0);
  check(call(c,chat,6,t+5000,0,"Take partial profits now !")==1);
  call(c,chat,7,t+6000,1,"+100 pips ✅");
  check(call(c,chat,8,t+100000,0,"SL be")==0);
  call(c,chat,9,t+110000,1,"+100 pips ✅");
  check(call(c,chat,10,t+111000,0,"RR:3✅ then be")==0);
  call(c,chat,11,t+112000,1,"+100 pips ✅");
  check(call(c,chat,12,t+113000,0,"analyse du marché")==0);
  check(call(c,chat,13,t+114000,0,"SL be")==0);
  call(c,chat,14,t+115000,99,"+100 pips ✅");
  check(call(c,chat,15,t+116000,0,"SL be")==0);
  call(c,chat,16,t+117000,1,"+100 pips ✅");
  check(call(c,-101,17,t+118000,0,"SL be")==0);
  c.accepted(chat,18,t+119000);
  check(call(c,chat,19,t+120000,0,"SL be")==0);
  call(c,chat,20,t+121000,18,"+100 pips ✅");
  c.clear();check(call(c,chat,21,t+122000,0,"SL be")==0);
  System.out.println("ManagementContext: "+n+" checks passed");
 }
}
