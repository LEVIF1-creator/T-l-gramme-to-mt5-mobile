package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import static fr.levif.rikomobile.ExecutionDispatcher.*;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

public final class StopRegressionTest{
 public static void main(String[] args)throws Exception{
  long now=System.currentTimeMillis();String account=SignalEngine.hash("a");
  var signal=SignalEngine.parse("BUY EURUSD 1.1000\nSL 1.0950\nTP 1.1100",Set.of("EURUSD")).signal();
  var draft=new OrderDraft(signal,new BigDecimal("0.01"),now);
  var journal=new ExecutionDispatcherTest.MemoryJournal();
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
  var dispatcher=new ExecutionDispatcher(journal,(e,d)->{entered.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException();return new Receipt(Result.SUBMISSION_UNKNOWN,"");});
  dispatcher.arm();var pool=Executors.newFixedThreadPool(2);
  try{
   var task=pool.submit(()->dispatcher.submit(account,-100,1,draft,now));
   if(!entered.await(2,TimeUnit.SECONDS))throw new AssertionError("sender not entered");
   pool.submit(dispatcher::stop).get(1,TimeUnit.SECONDS);
   if(dispatcher.submit(account,-100,2,draft,now)!=Result.NOT_ARMED)throw new AssertionError("STOP failed");
   release.countDown();if(task.get(2,TimeUnit.SECONDS)!=Result.SUBMISSION_UNKNOWN)throw new AssertionError("unknown not recorded");
   if(journal.entries.get(create(account,-100,1,draft).id()).state()!=State.SUBMISSION_UNKNOWN)throw new AssertionError("missing journal");
   System.out.println("StopRegression: 4 checks passed");
  }finally{release.countDown();pool.shutdownNow();}
 }
}
