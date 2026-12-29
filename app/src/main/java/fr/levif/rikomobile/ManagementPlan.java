package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Objects;

/** Pure decision boundary for management instructions. The caller must
 * supply fresh broker evidence of the original position, not a quoted message.
 * No order transmission or inferred partial size.
 */
final class ManagementPlan {
 record Evidence(long ticket,String symbol,String side,BigDecimal entry,BigDecimal volume,BigDecimal sl,BigDecimal tp,boolean confirmed,BigDecimal minimum,BigDecimal step){
  Evidence(long ticket,String symbol,String side,BigDecimal entry,BigDecimal volume,BigDecimal sl,BigDecimal tp,boolean confirmed){this(ticket,symbol,side,entry,volume,sl,tp,confirmed,null,null);}
 }
 record Plan(String action,long ticket,String symbol,BigDecimal volume,BigDecimal sl,BigDecimal tp,String reason){
  boolean allowed(){return !action.isEmpty();}
 }
 private static Plan refuse(String reason){return new Plan("",0,"",null,null,null,reason);}
 static Plan plan(ChannelFilter.Decision decision,Evidence proof,BigDecimal partialFraction,BigDecimal minimum,BigDecimal step){
  if(decision==null||decision.target()<=0||proof==null||!proof.confirmed()||proof.ticket()<=0||proof.symbol()==null||proof.symbol().isBlank()||proof.entry()==null||proof.volume()==null||proof.sl()==null||proof.tp()==null||proof.volume().signum()<=0||proof.entry().signum()<=0)return refuse("No unambiguous broker position evidence");
  String action;
  BigDecimal volume=null,sl=null,tp=null;
  switch(decision.kind()){
   case BREAK_EVEN -> {
    if(!Objects.equals(proof.side(),"BUY")&&!Objects.equals(proof.side(),"SELL"))return refuse("Invalid direction");
    if(proof.tp().signum()<=0)return refuse("Missing take profit");
    if(proof.side().equals("BUY")&&proof.sl().compareTo(proof.entry())>=0||proof.side().equals("SELL")&&proof.sl().signum()>0&&proof.sl().compareTo(proof.entry())<=0)return refuse("Stop already at or beyond entry");
    action="BREAK_EVEN";sl=proof.entry();tp=proof.tp();
   }
   case PARTIAL -> {
    if(partialFraction==null||minimum==null||step==null||partialFraction.signum()<=0||partialFraction.compareTo(BigDecimal.ONE)>=0||minimum.signum()<=0||step.signum()<=0||proof.volume().remainder(step).signum()!=0)return refuse("Explicit partial fraction and broker volume rules required");
    volume=proof.volume().multiply(partialFraction).divide(step,0,java.math.RoundingMode.DOWN).multiply(step);
    if(volume.compareTo(minimum)<0||proof.volume().subtract(volume).compareTo(minimum)<0)return refuse("Partial volume violates broker minimum");
    action="PARTIAL";
   }
   case MANAGEMENT -> {
    var cmd=decision.command();
    if(cmd==null||cmd.target()!=decision.target())return refuse("Management identity mismatch");
    if(cmd.kind()==SignalCommand.Kind.CLOSE){action="CLOSE";}
    else if(cmd.kind()==SignalCommand.Kind.MODIFY){
     action="MODIFY";
     sl=cmd.sl()==null?proof.sl():cmd.sl();
     tp=cmd.tp()==null?proof.tp():cmd.tp();
     if(sl.signum()<=0||tp.signum()<=0)return refuse("Both protection levels must be known");
    }else return refuse("Pending cancellation requires separate order evidence");
   }
   default -> {return refuse("Not an actionable management instruction");}
  }
  return new Plan(action,proof.ticket(),proof.symbol(),volume,sl,tp,"Prepared only — no order transmitted");
 }
}
