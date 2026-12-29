package fr.levif.rikomobile;
import java.util.Set;
import static fr.levif.rikomobile.ChannelFilter.Kind.*;

public final class ChannelFilterTest{
 static int n=0;static final Set<String> SYMBOLS=Set.of("XAUUSD","EURUSD");
 static ChannelFilter.Decision check(String raw,long rc,long rm,ChannelFilter.Kind expected){
  var d=ChannelFilter.classify(-100,55,rc,rm,raw,SYMBOLS);
  if(d.kind()!=expected)throw new AssertionError(raw+" : "+d.kind()+" != "+expected);n++;return d;
 }
 public static void main(String[] args){
  // Synthetic prices and anonymized channel ID; reproduce message structures only.
  String sell="XAUUSD sell 3000\nSL 3010\nTP 2950";
  check(sell,0,0,OPEN);check("XAUUSD BUY 3000\nSL 2990\nTP 3050",0,0,OPEN);
  check("XAUUSD sell 3000 SL 3010 TP 2950",0,0,OPEN);
  check(sell,-100,41,REVIEW);
  check("+60 pips ✅",-100,41,IGNORE);
  check("+200 pips, RR:2 👑",-100,41,IGNORE);
  check("+100 pips 👑 RR:1",-100,41,IGNORE);
  check("+260 pips ce matin ✅",0,0,IGNORE);
  check("-1RR",0,0,IGNORE);
  check("SL be",0,0,REVIEW);
  check("SL be",-100,41,BREAK_EVEN);
  check("+100 pips ✅ SL ==> BE📌",0,0,REVIEW);
  check("+100 pips ✅ SL ==> BE📌",-100,41,BREAK_EVEN);
  check("SL be",-101,41,REVIEW);
  check("RR:3✅ then be",0,0,REVIEW);
  check("Take partial profits now !",0,0,PARTIAL);
  check("Take partial profits now !",-100,41,PARTIAL);
  check("Live annonce économique ! Go !!",0,0,IGNORE);
  check("RISQUE PAR POSITION ?\n10%\n7.5%\n1%\n5%",0,0,IGNORE);
  check("Joyeux Noël à tous ! Offre de -50%",0,0,IGNORE);
  check("Rejet haussier sur le gold : le prix a pris la liquidité au-dessus de 3000.",0,0,IGNORE);
  check("https://example.org/live",0,0,IGNORE);
  check("CLOSE",-100,41,MANAGEMENT);
  check("CLOSE",0,0,REVIEW);
  check("CANCEL ORDER",0,0,REVIEW);
  check("SL 3010\nTP 2950",-100,41,MANAGEMENT);
  check("XAUUSD sell 3000\nSL 3010",0,0,IGNORE);
  check("Exemple historique :\n"+sell,0,0,IGNORE);
  check("Ne pas prendre ce trade :\n"+sell,0,0,IGNORE);
  check("XAUUSD sell 3000\nSL 2990\nTP 2950",0,0,IGNORE);
  check("XAUUSD sell 3000\nSL 3010\nTP 2950\n"+sell,0,0,IGNORE);
  check("SL BE demain",0,0,IGNORE);
  System.out.println("ChannelFilter: "+n+" checks passed");
 }
}
