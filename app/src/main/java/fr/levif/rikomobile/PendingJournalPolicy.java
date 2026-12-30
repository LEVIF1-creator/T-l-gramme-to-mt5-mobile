package fr.levif.rikomobile;

import java.math.BigDecimal;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

/** Exact, account-bound interpretation of read-only pending evidence.
 * History of a fill does not by itself identify a manageable position.
 */
final class PendingJournalPolicy {
 record Expected(String kind,String side,BigDecimal entry,BigDecimal sl,BigDecimal tp,BigDecimal volume){}
 static Expected expected(String canonical,BigDecimal volume){
  if(canonical==null||volume==null||volume.signum()<=0)return null;
  String[] f=canonical.split("\\|",-1);
  if(f.length!=6||!java.util.Set.of("LIMIT","STOP").contains(f[2]))return null;
  try{
   var parsed=SignalEngine.parse(f[1]+" "+f[2]+" "+f[0]+" "+f[3]+"\nSL "+f[4]+"\nTP "+f[5],java.util.Set.of(f[0]));
   if(!parsed.ok()||!canonical.equals(parsed.signal().canonical()))return null;
   var signal=parsed.signal();
   return new Expected(signal.type(),signal.side(),signal.entry(),signal.sl(),signal.tp(),volume);
  }catch(RuntimeException e){return null;}
 }
 static Evidence transition(Entry entry,long ticket,String observation){
  if(entry==null||ticket<=0||!Long.toString(ticket).equals(entry.brokerTicket())||observation==null)return null;
  if(entry.state()==State.FILLED_UNRECONCILED)return ("FILLED_POSITION_CONFIRMED".equals(observation)||"FILLED_DISTINCT_HISTORY_ID_CONFIRMED".equals(observation))?Evidence.BROKER_OPEN:null;
  if(!(entry.state()==State.ACKNOWLEDGED||entry.state()==State.PENDING))return null;
  return switch(observation){
   case "PENDING_PROTECTED" -> entry.state()==State.ACKNOWLEDGED?Evidence.BROKER_PENDING:null;
   case "CANCELLED_CONFIRMED" -> Evidence.BROKER_CANCEL;
   case "EXPIRED_CONFIRMED" -> Evidence.BROKER_EXPIRE;
   case "FILLED_HISTORY_CONFIRMED" -> Evidence.BROKER_FILLED_HISTORY;
   case "FILLED_POSITION_CONFIRMED","FILLED_DISTINCT_HISTORY_ID_CONFIRMED" -> Evidence.BROKER_OPEN;
   default -> null;
  };
 }
 private PendingJournalPolicy(){}
}
