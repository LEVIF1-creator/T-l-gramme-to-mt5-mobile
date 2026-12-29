package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

public final class ExecutionLifecycleTest {
 static int count=0;
 static void check(boolean yes){if(!yes)throw new AssertionError("case "+(count+1));count++;}
 static void rejects(Runnable r){boolean thrown=false;try{r.run();}catch(IllegalArgumentException|IllegalStateException e){thrown=true;}check(thrown);}
 public static void main(String[] args){
  String a=SignalEngine.hash("demo/account/a"),b=SignalEngine.hash("demo/account/b");
  var sig=SignalEngine.parse("BUY EURUSD 1.1000\nSL 1.0950\nTP 1.1100",Set.of("EURUSD")).signal();
  var draft=new OrderDraft(sig,new BigDecimal("0.01"),1000L);
  var e=create(a,-1001,99,draft);
  check(e.state()==State.VALIDATED);check(!maySubmit(e));check(e.id().equals(create(a,-1001,99,draft).id()));check(!e.id().equals(create(b,-1001,99,draft).id()));check(!e.id().equals(create(a,-1001,100,draft).id()));
  rejects(()->advance(e,Evidence.RESERVE,b,""));rejects(()->advance(e,Evidence.BROKER_ACK,a,"123"));
  var reserved=advance(e,Evidence.RESERVE,a,"");check(maySubmit(reserved));check(requiresReconciliation(reserved));
  rejects(()->advance(reserved,Evidence.RESERVE,a,""));rejects(()->advance(reserved,Evidence.BROKER_ACK,a,""));
  var unknown=afterRestart(reserved);check(unknown.state()==State.SUBMISSION_UNKNOWN);check(!maySubmit(unknown));check(requiresReconciliation(unknown));check(unknown.equals(advance(reserved,Evidence.REQUEST_INTERRUPTED,a,"")));
  rejects(()->advance(unknown,Evidence.RESERVE,a,""));rejects(()->advance(unknown,Evidence.BROKER_OPEN,b,"123"));
  var ack=advance(unknown,Evidence.BROKER_ACK,a,"123");check(ack.state()==State.ACKNOWLEDGED);check(!maySubmit(ack));
  rejects(()->advance(ack,Evidence.BROKER_OPEN,a,"124"));var open=advance(ack,Evidence.BROKER_OPEN,a,"123");check(open.state()==State.OPEN);
  var closed=advance(open,Evidence.BROKER_CLOSED,a,"123");check(closed.state()==State.CLOSED);check(!maySubmit(closed));rejects(()->advance(closed,Evidence.RESERVE,a,""));
  check(advance(unknown,Evidence.BROKER_REJECT,a,"").state()==State.REJECTED);
  check(advance(ack,Evidence.BROKER_CANCEL,a,"123").state()==State.CANCELLED);
  System.out.println("ExecutionLifecycle: "+count+" checks passed");
 }
}
