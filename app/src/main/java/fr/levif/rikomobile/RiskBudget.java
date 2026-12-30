package fr.levif.rikomobile;
import java.math.*;
import java.util.Objects;

/** Offline calculation only. All monetary inputs must share one account currency.
 * Stop loss is an estimate, never a guaranteed maximum loss. No live dispatch.
 */
final class RiskBudget {
 record Rules(BigDecimal minimum,BigDecimal maximum,BigDecimal step,BigDecimal cashPerPriceUnitPerLot,BigDecimal costPerLot){}
 record Result(BigDecimal lots,BigDecimal estimatedLoss,String reason){boolean allowed(){return lots.signum()>0;}}
 static boolean positive(BigDecimal n){return n!=null&&n.signum()>0;}
 static boolean nonnegative(BigDecimal n){return n!=null&&n.signum()>=0;}
 static Result refused(String reason){return new Result(BigDecimal.ZERO,BigDecimal.ZERO,reason);}
 static Result size(BigDecimal equity,BigDecimal fraction,BigDecimal dailyLossLimit,BigDecimal realizedNet,BigDecimal reservedRisk,BigDecimal entry,BigDecimal stop,Rules r){
  if(!positive(equity)||!positive(fraction)||fraction.compareTo(BigDecimal.ONE)>0||!positive(dailyLossLimit)||realizedNet==null||!nonnegative(reservedRisk)||!positive(entry)||!positive(stop)||entry.compareTo(stop)==0||r==null||!positive(r.minimum())||!positive(r.maximum())||r.maximum().compareTo(r.minimum())<0||!positive(r.step())||!positive(r.cashPerPriceUnitPerLot())||!nonnegative(r.costPerLot()))return refused("Invalid or missing risk inputs");
  BigDecimal dailyRemaining=dailyLossLimit.subtract(realizedNet.min(BigDecimal.ZERO).negate()).subtract(reservedRisk);
  BigDecimal budget=equity.multiply(fraction).min(dailyRemaining);
  if(budget.signum()<=0)return refused("Daily loss budget exhausted");
  BigDecimal perLot=entry.subtract(stop).abs().multiply(r.cashPerPriceUnitPerLot()).add(r.costPerLot());
  BigDecimal units=budget.divide(perLot.multiply(r.step()),0,RoundingMode.DOWN).min(r.maximum().divide(r.step(),0,RoundingMode.DOWN));
  BigDecimal lots=units.multiply(r.step());
  if(lots.compareTo(r.minimum())<0)return refused("Minimum lot exceeds risk budget");
  return new Result(lots,lots.multiply(perLot),"Estimated stop-loss exposure; gap and slippage may exceed this amount");
 }
 private RiskBudget(){}
}
