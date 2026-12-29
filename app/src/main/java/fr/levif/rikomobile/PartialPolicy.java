package fr.levif.rikomobile;
import java.math.BigDecimal;

final class PartialPolicy {
 static BigDecimal fraction(String raw){
  if(raw==null||raw.isBlank())return null;
  String s=raw.strip().replace(',','.');
  if(!s.matches("[0-9]{1,2}(?:\\.[0-9]{1,4})?"))throw new IllegalArgumentException("Pourcentage invalide");
  BigDecimal n=new BigDecimal(s);
  if(n.signum()<=0||n.compareTo(new BigDecimal("100"))>=0)throw new IllegalArgumentException("Pourcentage strictement entre 0 et 100");
  return n.movePointLeft(2);
 }
 private PartialPolicy(){}
}
