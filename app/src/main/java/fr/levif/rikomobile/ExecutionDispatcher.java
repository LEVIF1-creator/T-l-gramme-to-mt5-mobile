package fr.levif.rikomobile;

import java.util.Objects;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

/** Transaction boundary for a single submission. Sender injected; no network or credentials here.
 * Reserve durably before invoking it. Never replay a reserved or unknown operation.
 * An ACK is not evidence that a position is open or that a close succeeded.
 */
final class ExecutionDispatcher {
 interface Journal {
  boolean insertValidated(Entry entry);
  Entry advance(String id,String account,Evidence evidence,String ticket);
 }
 interface Sender { Receipt send(Entry reserved,OrderDraft draft) throws Exception; }
 enum Result { DUPLICATE, EXPIRED, NOT_ARMED, ACKNOWLEDGED, REJECTED, SUBMISSION_UNKNOWN }
 record Receipt(Result result,String ticket) {
  Receipt {
   Objects.requireNonNull(result);Objects.requireNonNull(ticket);
   if(result!=Result.ACKNOWLEDGED&&result!=Result.REJECTED&&result!=Result.SUBMISSION_UNKNOWN)throw new IllegalArgumentException("Invalid receipt");
   if(result==Result.ACKNOWLEDGED?!ticket.matches("[1-9][0-9]{0,18}"):!ticket.isEmpty())throw new IllegalArgumentException("Invalid receipt ticket");
  }
 }
 private final Journal journal;
 private final Sender sender;
 private boolean armed;
 ExecutionDispatcher(Journal journal,Sender sender){this.journal=Objects.requireNonNull(journal);this.sender=Objects.requireNonNull(sender);}
 synchronized void arm(){armed=true;}
 synchronized void stop(){armed=false;}
 synchronized Result submit(String account,long chat,long message,OrderDraft draft,long now){
  if(!armed)return Result.NOT_ARMED;
  if(!draft.usable(now))return Result.EXPIRED;
  Entry e=ExecutionLifecycle.create(account,chat,message,draft);
  // A unique insert is the sole admission gate. Even a failed reservation
  // is never replayed automatically; investigate its persisted state.
  try{
   if(!journal.insertValidated(e))return Result.DUPLICATE;
   e=journal.advance(e.id(),account,Evidence.RESERVE,"");
   if(!e.accountKey().equals(account)||!maySubmit(e))throw new IllegalStateException("Reservation mismatch");
  }catch(RuntimeException ex){armed=false;throw ex;}
  Receipt receipt;
  try{receipt=Objects.requireNonNull(sender.send(e,draft));}
  catch(Exception ex){receipt=new Receipt(Result.SUBMISSION_UNKNOWN,"");}
  Evidence evidence=switch(receipt.result()){
   case ACKNOWLEDGED -> Evidence.BROKER_ACK;
   case REJECTED -> Evidence.BROKER_REJECT;
   default -> Evidence.REQUEST_INTERRUPTED;
  };
  if(receipt.result()==Result.SUBMISSION_UNKNOWN)armed=false;
  // If durable recording fails, stop; startup recovery marks reservations uncertain.
  try{journal.advance(e.id(),account,evidence,receipt.ticket());}
  catch(RuntimeException ex){armed=false;throw ex;}
  return receipt.result();
 }
}
