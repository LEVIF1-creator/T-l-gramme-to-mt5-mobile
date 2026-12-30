package fr.levif.rikomobile;
import java.math.*;
import java.util.*;

/** Offline multi-target allocation. Does not split or transmit any position. */
final class TargetAllocation {
 record Leg(BigDecimal target,BigDecimal fraction){}
 record Allocation(BigDecimal target,BigDecimal lots){}
 static List<Allocation> plan(String side,BigDecimal entry,BigDecimal total,BigDecimal minimum,BigDecimal step,List<Leg> legs){
  if(!Set.of("BUY","SELL").contains(side)||!RiskBudget.positive(entry)||!RiskBudget.positive(total)||!RiskBudget.positive(minimum)||!RiskBudget.positive(step)||total.remainder(step).signum()!=0||legs==null||legs.isEmpty()||legs.size()>10)throw new IllegalArgumentException("Invalid allocation");
  BigDecimal sum=BigDecimal.ZERO,remaining=total,previous=entry;
  List<Allocation> out=new ArrayList<>();
  for(int i=0;i<legs.size();i++){
   Leg leg=legs.get(i);
   if(leg==null||!RiskBudget.positive(leg.target())||!RiskBudget.positive(leg.fraction())||(side.equals("BUY")?leg.target().compareTo(previous)<=0:leg.target().compareTo(previous)>=0))throw new IllegalArgumentException("Targets must be distinct and ordered away from entry");
   previous=leg.target();sum=sum.add(leg.fraction());
   BigDecimal lots=i==legs.size()-1?remaining:total.multiply(leg.fraction()).divide(step,0,RoundingMode.DOWN).multiply(step);
   if(lots.compareTo(minimum)<0||lots.compareTo(remaining)>0)throw new IllegalArgumentException("Target allocation below minimum or exceeds remaining volume");
   out.add(new Allocation(leg.target(),lots));remaining=remaining.subtract(lots);
  }
  if(sum.compareTo(BigDecimal.ONE)!=0||remaining.signum()!=0)throw new IllegalArgumentException("Fractions must total exactly 100 percent");
  return List.copyOf(out);
 }
 private TargetAllocation(){}
}
