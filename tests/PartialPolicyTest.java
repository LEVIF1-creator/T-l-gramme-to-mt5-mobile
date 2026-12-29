package fr.levif.rikomobile;
import java.math.BigDecimal;
public final class PartialPolicyTest{
 public static void main(String[] args){
  if(PartialPolicy.fraction("")!=null||PartialPolicy.fraction(null)!=null)throw new AssertionError("default must be disabled");
  if(PartialPolicy.fraction("25").compareTo(new BigDecimal(".25"))!=0||PartialPolicy.fraction("12,5").compareTo(new BigDecimal(".125"))!=0)throw new AssertionError("fraction incorrect");
  for(String raw:new String[]{"0","100","-1","abc","101","1e1","NaN","0.0000"}){
   try{PartialPolicy.fraction(raw);throw new AssertionError("accepted "+raw);}catch(IllegalArgumentException expected){}
  }
  System.out.println("PartialPolicy: 12 checks passed");
 }
}
