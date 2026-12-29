package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.*;
import static fr.levif.rikomobile.ExecutionLifecycle.*;
import static fr.levif.rikomobile.ExecutionDispatcher.*;

public final class ExecutionDispatcherTest {
 static int count=0;
 static void check(boolean yes){if(!yes)throw new AssertionError("case "+(count+1));count++;}
 static final class MemoryJournal implements Journal {
  Map<String,Entry> entries=new HashMap<>();
  boolean failReserve,failResult;
  public boolean insertValidated(Entry e){return entries.putIfAbsent(e.id(),e)==null;}
  public Entry advance(String id,String account,Evidence event,String ticket){
   if(event==Evidence.RESERVE&&failReserve||event!=Evidence.RESERVE&&failResult)throw new IllegalStateException("Storage unavailable");
   var e=ExecutionLifecycle.advance(entries.get(id),event,account,ticket);
   entries.put(id,e);return e;
  }
 }
 public static void main(String[] args){
  long now=System.currentTimeMillis();
  String a=SignalEngine.hash("account/a"),b=SignalEngine.hash("account/b");
  var sig=SignalEngine.parse("BUY EURUSD 1.1000\nSL 1.0950\nTP 1.1100",Set.of("EURUSD")).signal();
  var draft=new OrderDraft(sig,new BigDecimal("0.01"),now);
  MemoryJournal j=new MemoryJournal();int[] calls={0};
  var d=new ExecutionDispatcher(j,(e,t)->{calls[0]++;check(e.state()==State.RESERVED);check(j.entries.get(e.id()).state()==State.RESERVED);return new Receipt(Result.ACKNOWLEDGED,"123");});
  check(d.submit(a,-100,1,draft,now)==Result.NOT_ARMED);check(calls[0]==0);d.arm();
  check(d.submit(a,-100,1,draft,now+300001)==Result.EXPIRED);check(calls[0]==0);
  check(d.submit(a,-100,1,draft,now)==Result.ACKNOWLEDGED);check(calls[0]==1);
  check(d.submit(a,-100,1,draft,now)==Result.DUPLICATE);check(calls[0]==1);
  check(d.submit(b,-100,1,draft,now)==Result.ACKNOWLEDGED);check(calls[0]==2);
  d.stop();check(d.submit(a,-100,2,draft,now)==Result.NOT_ARMED);
  var uncertain=new ExecutionDispatcher(j,(e,t)->{calls[0]++;throw new java.io.IOException("disconnect");});uncertain.arm();
  check(uncertain.submit(a,-100,2,draft,now)==Result.SUBMISSION_UNKNOWN);
  check(j.entries.get(create(a,-100,2,draft).id()).state()==State.SUBMISSION_UNKNOWN);
  check(uncertain.submit(a,-100,3,draft,now)==Result.NOT_ARMED);
  uncertain.arm();check(uncertain.submit(a,-100,2,draft,now)==Result.DUPLICATE);check(calls[0]==3);
  d.arm();j.failReserve=true;
  try{d.submit(a,-100,4,draft,now);throw new AssertionError("reservation must fail");}catch(IllegalStateException expected){check(calls[0]==3);}
  check(d.submit(a,-100,5,draft,now)==Result.NOT_ARMED);
  j.failReserve=false;j.failResult=true;d.arm();
  try{d.submit(a,-100,5,draft,now);throw new AssertionError("result write must fail");}catch(IllegalStateException expected){check(calls[0]==4);}
  check(j.entries.get(create(a,-100,5,draft).id()).state()==State.RESERVED);
  check(d.submit(a,-100,6,draft,now)==Result.NOT_ARMED);
  j.failResult=false;d.arm();check(d.submit(a,-100,5,draft,now)==Result.DUPLICATE);check(calls[0]==4);
  System.out.println("ExecutionDispatcher: "+count+" checks passed");
 }
}
