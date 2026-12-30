package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Objects;

/** Pure lifecycle for future broker reconciliation. No broker methods or network.
 * An uncertain submission is never automatically repeated.
 */
public final class ExecutionLifecycle {
 public enum State { VALIDATED, RESERVED, SUBMISSION_UNKNOWN, ACKNOWLEDGED, PENDING, EXPIRED, FILLED_UNRECONCILED, NOT_SENT, REJECTED, OPEN, CLOSED, CANCELLED, MANAGEMENT_CONFIRMED }
 public enum Evidence { RESERVE, LOCAL_REFUSED, REQUEST_INTERRUPTED, BROKER_ACK, BROKER_REJECT, BROKER_OPEN, BROKER_CLOSED, BROKER_CANCEL, BROKER_PENDING, BROKER_EXPIRE, BROKER_FILLED_HISTORY, BROKER_MANAGED }
 public record Entry(String id,String accountKey,State state,String brokerTicket,BigDecimal volume) {
  public Entry {
   Objects.requireNonNull(id);Objects.requireNonNull(accountKey);Objects.requireNonNull(state);Objects.requireNonNull(brokerTicket);Objects.requireNonNull(volume);
   if(!id.matches("[a-f0-9]{64}")||!accountKey.matches("[a-f0-9]{64}")||volume.signum()<=0)throw new IllegalArgumentException("Invalid entry");
   boolean needsTicket=state==State.ACKNOWLEDGED||state==State.PENDING||state==State.EXPIRED||state==State.FILLED_UNRECONCILED||state==State.OPEN||state==State.CLOSED||state==State.CANCELLED||state==State.MANAGEMENT_CONFIRMED;
   if(needsTicket&&!brokerTicket.matches("[1-9][0-9]{0,18}"))throw new IllegalArgumentException("Broker ticket required");
   if(!needsTicket&&!brokerTicket.isEmpty())throw new IllegalArgumentException("Unexpected broker ticket");
  }
 }
 public static Entry create(String accountKey,long chat,long message,OrderDraft draft){
  if(chat==0||message<=0||draft==null)throw new IllegalArgumentException("Invalid source identity");
  return new Entry(SignalEngine.hash(accountKey+"|"+chat+"|"+message),accountKey,State.VALIDATED,"",draft.volume());
 }
 public static Entry advance(Entry e,Evidence event,String accountKey,String ticket){
  Objects.requireNonNull(e);Objects.requireNonNull(event);Objects.requireNonNull(ticket);
  if(!e.accountKey().equals(accountKey))throw new IllegalArgumentException("Account mismatch");
  State next=switch(e.state()){
   case VALIDATED -> event==Evidence.RESERVE?State.RESERVED:null;
   case RESERVED -> switch(event){case BROKER_MANAGED -> State.MANAGEMENT_CONFIRMED;case LOCAL_REFUSED -> State.NOT_SENT;case REQUEST_INTERRUPTED -> State.SUBMISSION_UNKNOWN;case BROKER_ACK -> State.ACKNOWLEDGED;case BROKER_REJECT -> State.REJECTED;default -> null;};
   case SUBMISSION_UNKNOWN -> switch(event){case BROKER_ACK -> State.ACKNOWLEDGED;case BROKER_OPEN -> State.OPEN;case BROKER_CLOSED -> State.CLOSED;case BROKER_REJECT -> State.REJECTED;default -> null;};
   case ACKNOWLEDGED -> switch(event){case BROKER_OPEN -> State.OPEN;case BROKER_CLOSED -> State.CLOSED;case BROKER_CANCEL -> State.CANCELLED;case BROKER_PENDING -> State.PENDING;case BROKER_EXPIRE -> State.EXPIRED;case BROKER_FILLED_HISTORY -> State.FILLED_UNRECONCILED;default -> null;};
   case PENDING -> switch(event){case BROKER_OPEN -> State.OPEN;case BROKER_CANCEL -> State.CANCELLED;case BROKER_EXPIRE -> State.EXPIRED;case BROKER_FILLED_HISTORY -> State.FILLED_UNRECONCILED;default -> null;};
   case FILLED_UNRECONCILED -> event==Evidence.BROKER_OPEN?State.OPEN:null;
   case OPEN -> event==Evidence.BROKER_CLOSED?State.CLOSED:null;
   default -> null;
  };
  if(next==null)throw new IllegalStateException("Forbidden transition");
  if(!e.brokerTicket().isEmpty()&&!e.brokerTicket().equals(ticket))throw new IllegalArgumentException("Ticket mismatch");
  return new Entry(e.id(),accountKey,next,ticket,e.volume());
 }
 public static boolean maySubmit(Entry e){return e.state()==State.RESERVED;}
 public static boolean requiresReconciliation(Entry e){return e.state()==State.RESERVED||e.state()==State.SUBMISSION_UNKNOWN||e.state()==State.ACKNOWLEDGED||e.state()==State.PENDING||e.state()==State.FILLED_UNRECONCILED;}
 /** On restart, even a reserved request might already have reached the broker. */
 public static Entry afterRestart(Entry e){return e.state()==State.RESERVED?new Entry(e.id(),e.accountKey(),State.SUBMISSION_UNKNOWN,"",e.volume()):e;}
 private ExecutionLifecycle(){}
}
