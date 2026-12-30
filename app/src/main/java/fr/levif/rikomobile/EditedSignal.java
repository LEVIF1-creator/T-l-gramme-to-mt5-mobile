package fr.levif.rikomobile;
import java.math.BigDecimal;
import java.util.Set;

/** Only explicit changes to protection on the same originally copied MARKET signal.
 * No opening, resizing, changing instrument, direction or entry. */
final class EditedSignal {
 record Change(String canonical,BigDecimal sl,BigDecimal tp){}
 static Change compare(String baseline,SignalEngine.Signal next){
  if(baseline==null||next==null)return null;
  String[] b=baseline.split("\\|",-1);
  if(b.length!=6||!b[0].equals(next.symbol())||!b[1].equals(next.side())||!b[2].equals("MARKET")||!next.type().equals("MARKET")||new BigDecimal(b[3]).compareTo(next.entry())!=0)return null;
  return new Change(next.canonical(),new BigDecimal(b[4]).compareTo(next.sl())==0?null:next.sl(),new BigDecimal(b[5]).compareTo(next.tp())==0?null:next.tp());
 }
 static String id(String account,long chat,long message,long revision){
  if(account==null||!account.matches("[a-f0-9]{64}")||chat==0||message<=0||revision<=0)throw new IllegalArgumentException("Invalid revision identity");
  return SignalEngine.hash(account+"|edit|"+chat+"|"+message+"|"+revision);
 }
 private EditedSignal(){}
}
