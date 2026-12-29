package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Optional;

/** Dated reference from official MT5 Android properties supplied by the
 * owner on 2026-12-29. Not a current broker attestation. Not used to arm
 * real execution or substitute for native server validation.
 */
final class ObservedSymbolSpec {
 record Reference(String server,String symbol,String observedDate,BigDecimal min,BigDecimal max,BigDecimal step,int digits,int stopPoints,BigDecimal contract,String execution,String filling){
  BigDecimal stopDistance(){return BigDecimal.valueOf(stopPoints).movePointLeft(digits);}
  boolean volumeAllowed(BigDecimal volume){
   return volume!=null&&volume.compareTo(min)>=0&&volume.compareTo(max)<=0&&volume.remainder(step).signum()==0;
  }
  boolean matchesVolumeRules(BigDecimal minimum,BigDecimal maximum,BigDecimal increment){
   return minimum!=null&&maximum!=null&&increment!=null&&min.compareTo(minimum)==0&&max.compareTo(maximum)==0&&step.compareTo(increment)==0;
  }
  String report(){return "Référence MT5 du "+observedDate+" (lecture manuelle, non vérifiée automatiquement)\nVolume min. : "+min.toPlainString()+" ; max. : "+max.toPlainString()+" ; pas : "+step.toPlainString()+" lot\nContrat : "+contract.toPlainString()+" ; précision : "+digits+" ; stops : "+stopPoints+" points ("+stopDistance().toPlainString()+")\nExécution : "+execution+" ; remplissage : "+filling;}
 }
 private static final Reference GOLD=new Reference("PUPrime-Live 6","XAUUSD.s","29/12/2026",new BigDecimal("0.01"),new BigDecimal("100"),new BigDecimal("0.01"),2,20,new BigDecimal("100"),"MARKET","IOC");
 static Optional<Reference> forSymbol(String server,String brokerSymbol){
  if(server==null||brokerSymbol==null)return Optional.empty();
  return server.strip().equalsIgnoreCase(GOLD.server())&&brokerSymbol.equals(GOLD.symbol())?Optional.of(GOLD):Optional.empty();
 }
 static Optional<String> simulationRefusal(Reference ref,OrderDraft draft,BigDecimal bid,BigDecimal ask){
  if(!ref.volumeAllowed(draft.volume()))return Optional.of("Volume incompatible avec la référence MT5 datée");
  var s=draft.signal();
  if(s.entry().stripTrailingZeros().scale()>ref.digits()||s.sl().stripTrailingZeros().scale()>ref.digits()||s.tp().stripTrailingZeros().scale()>ref.digits())return Optional.of("Précision incompatible avec la référence MT5 datée");
  boolean buy=s.side().equals("BUY");
  BigDecimal price=s.type().equals("MARKET")?(buy?bid:ask):s.entry();
  BigDecimal min=ref.stopDistance();
  BigDecimal sl=buy?price.subtract(s.sl()):s.sl().subtract(price);
  BigDecimal tp=buy?s.tp().subtract(price):price.subtract(s.tp());
  if(sl.compareTo(min)<0||tp.compareTo(min)<0)return Optional.of("Stops trop proches selon la référence MT5 datée");
  return Optional.empty();
 }
 private ObservedSymbolSpec(){}
}
