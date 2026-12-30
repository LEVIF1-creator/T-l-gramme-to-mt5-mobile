package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;
import static fr.levif.rikomobile.ExecutionLifecycle.*;
public final class PendingJournalPolicyTest{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 public static void main(String[] args){
  var signal=SignalEngine.parse("BUY LIMIT XAUUSD 3000\nSL 2990\nTP 3010",Set.of("XAUUSD")).signal();
  var draft=new OrderDraft(signal,new BigDecimal(".01"),100);
  String account=SignalEngine.hash("account");
  var e=create(account,-100,1,draft);
  e=advance(e,Evidence.RESERVE,account,"");
  e=advance(e,Evidence.BROKER_ACK,account,"77");
  var spec=PendingJournalPolicy.expected(signal.canonical(),e.volume());
  check(spec!=null&&spec.kind().equals("LIMIT")&&spec.volume().compareTo(new BigDecimal(".01"))==0);
  check(PendingJournalPolicy.expected(null,e.volume())==null);
  check(PendingJournalPolicy.transition(e,78,"PENDING_PROTECTED")==null);
  check(PendingJournalPolicy.transition(e,77,"UNCONFIRMED")==null);
  e=advance(e,PendingJournalPolicy.transition(e,77,"PENDING_PROTECTED"),account,"77");
  check(e.state()==State.PENDING&&!maySubmit(e)&&requiresReconciliation(e));
  check(PendingJournalPolicy.transition(e,77,"PENDING_PROTECTED")==null);
  var cancelled=advance(e,PendingJournalPolicy.transition(e,77,"CANCELLED_CONFIRMED"),account,"77");
  check(cancelled.state()==State.CANCELLED&&!maySubmit(cancelled));
  var expired=advance(e,PendingJournalPolicy.transition(e,77,"EXPIRED_CONFIRMED"),account,"77");
  check(expired.state()==State.EXPIRED&&!maySubmit(expired));
  var filled=advance(e,PendingJournalPolicy.transition(e,77,"FILLED_HISTORY_CONFIRMED"),account,"77");
  check(filled.state()==State.FILLED_UNRECONCILED&&!maySubmit(filled)&&requiresReconciliation(filled));
  check(PendingJournalPolicy.transition(filled,77,"PENDING_PROTECTED")==null);
  check(PendingJournalPolicy.transition(filled,88,"FILLED_POSITION_CONFIRMED")==null);
  var opened=advance(filled,PendingJournalPolicy.transition(filled,77,"FILLED_POSITION_CONFIRMED"),account,"77");
  check(opened.state()==State.OPEN&&!maySubmit(opened));
  check(PendingJournalPolicy.transition(filled,77,"FILLED_DISTINCT_HISTORY_ID_CONFIRMED")==Evidence.BROKER_OPEN);
  check(PendingJournalPolicy.transition(filled,88,"FILLED_DISTINCT_HISTORY_ID_CONFIRMED")==null);
  try{advance(filled,Evidence.BROKER_OPEN,account,"88");throw new AssertionError("wrong position identity accepted");}catch(IllegalArgumentException expected){n++;}
  System.out.println("PendingJournalPolicy: "+n+" checks passed — no broker access");
 }
}
