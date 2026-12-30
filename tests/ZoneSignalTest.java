package fr.levif.rikomobile;
import java.util.Set;
import java.math.BigDecimal;
public final class ZoneSignalTest{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static ZoneSignal.Result parse(String s){return ZoneSignal.inspect(s,Set.of("XAUUSD"));}
 public static void main(String[] args){
  String raw="🔴SELL ZONE SWING XAUUSD\nEntry : 3547/57\nTP1 + BE : 3535\nTP2 : 3500\nSTOP LOSS : 3567\nLot 0.01 par entrée";
  var z=parse(raw);
  check(z.valid()&&z.low().compareTo(new BigDecimal("3547"))==0&&z.high().compareTo(new BigDecimal("3557"))==0);
  check(z.side().equals("SELL")&&z.targets().size()==2&&z.targets().get(0).breakEven()&&!z.targets().get(1).breakEven());
  check(z.advertisedLot().compareTo(new BigDecimal(".01"))==0);
  check(parse(raw.replace("3547/57","3547/3557")).valid());
  check(parse("BUY ZONE XAUUSD\nENTRY 3500/3510\nSL 3490\nTP1 3520\nTP2 3530").valid());
  check(parse("XAUUSD SELL 3601\nSL 3611\nTP 3551")==null);
  for(String bad:new String[]{raw.replace("3547/57","3547/07"),raw.replace("3567","3550"),raw.replace("3535","3550"),raw.replace("TP2","TP3"),raw+"\nCLOSE",raw.replace("XAUUSD","EURUSD"),raw.replace("3500","3540")}){
   var r=parse(bad);check(r!=null&&!r.valid());
  }
  System.out.println("ZoneSignal: "+n+" checks passed — recognition only");
 }
}
