package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

final class ManagementDispatch {
 enum Result { DUPLICATE, NOT_SENT, REJECTED, SUBMISSION_UNKNOWN, MANAGEMENT_CONFIRMED }
 record Receipt(Result result,String ticket){}
 interface Sender {Receipt send(String id)throws Exception;}
 static Result dispatch(ExecutionDispatcher.Journal journal,String account,long chat,long message,long target,long stamp,ManagementPlan.Plan plan,BigDecimal positionVolume,BooleanSupplier active,Sender sender){
  Objects.requireNonNull(journal);Objects.requireNonNull(active);Objects.requireNonNull(sender);
  if(chat==0||message<=0||target<=0||message==target||plan==null||!plan.allowed()||plan.ticket()<=0||!active.getAsBoolean()||!SignalEngine.fresh(System.currentTimeMillis(),stamp,OrderDraft.TTL_MS))return Result.NOT_SENT;
  String id=SignalEngine.hash(account+"|"+chat+"|"+message);
  Entry e=new Entry(id,account,State.VALIDATED,"",positionVolume);
  if(!journal.insertValidated(e))return Result.DUPLICATE;
  journal.advance(id,account,Evidence.RESERVE,"");
  if(!active.getAsBoolean()||!SignalEngine.fresh(System.currentTimeMillis(),stamp,OrderDraft.TTL_MS)){
   journal.advance(id,account,Evidence.LOCAL_REFUSED,"");return Result.NOT_SENT;
  }
  Receipt r;
  try{r=sender.send(id);}catch(Exception|LinkageError ex){r=null;}
  Result result=r==null||r.result()==null?Result.SUBMISSION_UNKNOWN:r.result();
  String expected=Long.toString(plan.ticket());
  if(result==Result.MANAGEMENT_CONFIRMED&&(r.ticket()==null||!expected.equals(r.ticket())))result=Result.SUBMISSION_UNKNOWN;
  if(result==Result.DUPLICATE)result=Result.SUBMISSION_UNKNOWN;
  Evidence evidence=switch(result){
   case MANAGEMENT_CONFIRMED -> Evidence.BROKER_MANAGED;
   case NOT_SENT -> Evidence.LOCAL_REFUSED;
   case REJECTED -> Evidence.BROKER_REJECT;
   default -> Evidence.REQUEST_INTERRUPTED;
  };
  journal.advance(id,account,evidence,result==Result.MANAGEMENT_CONFIRMED?expected:"");
  return result;
 }
}
