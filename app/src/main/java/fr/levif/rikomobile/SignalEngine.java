package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Strict, deterministic parser; no network, no orders, no guessed values. */
public final class SignalEngine {
    private static final String NUM="[0-9]{1,10}(?:[.,][0-9]{1,8})?";
    private static final String SYMBOL="[A-Z][A-Z0-9._-]{2,19}";
    private static final String SIDE="BUY|SELL|ACHAT|VENTE";
    private static final String TYPE="LIMIT|STOP";
    private static final Pattern HEADER1=Pattern.compile("^(?:#)?("+SYMBOL+")\\s+("+SIDE+")(?:\\s+("+TYPE+"))?(?:\\s+(?:NOW|MARKET))?(?:\\s*[@:]?\\s*("+NUM+"))?$");
    private static final Pattern HEADER2=Pattern.compile("^("+SIDE+")(?:\\s+("+TYPE+"))?\\s+#?("+SYMBOL+")(?:\\s+(?:NOW|MARKET))?(?:\\s*[@:]?\\s*("+NUM+"))?$");
    private static final Pattern ENTRY=Pattern.compile("^(?:ENTRY|ENTREE|PRIX|PRICE)\\s*[:=@]?\\s*("+NUM+")$");
    private static final Pattern SL=Pattern.compile("^(?:SL|STOP LOSS|STOPLOSS)\\s*[:=@]?\\s*("+NUM+")$");
    private static final Pattern TP=Pattern.compile("^(?:TP|TP1|TAKE PROFIT)\\s*[:=@]?\\s*("+NUM+")$");
    private static final Pattern ACTION=Pattern.compile("\\b(?:CLOSE|FERMER|FERMETURE|UPDATE|MODIFY|MODIFIER|BREAK EVEN|BREAKEVEN|CANCEL|ANNULER|TRAILING|PARTIAL)\\b");
    public record Signal(String symbol,String side,String type,BigDecimal entry,BigDecimal sl,BigDecimal tp) {
        public String canonical(){return symbol+"|"+side+"|"+type+"|"+fmt(entry)+"|"+fmt(sl)+"|"+fmt(tp);}
        public String ticket(BigDecimal lot){return symbol+" "+side+" "+type+"\nEntrée indicative : "+fmt(entry)+"\nSL : "+fmt(sl)+"\nTP : "+fmt(tp)+"\nVolume configuré : "+fmt(lot);}
    }
    public record Result(Signal signal,String reason){public boolean ok(){return signal!=null;}}
    public static String fmt(BigDecimal n){return n.stripTrailingZeros().toPlainString();}
    private static BigDecimal num(String s){return new BigDecimal(s.replace(',','.'));}
    private static Result reject(String s){return new Result(null,s);}
    public static Result parse(String raw,Set<String> allowed){
        if(raw==null||raw.length()>3000||raw.isBlank()) return reject("Message vide ou trop long");
        String s=Normalizer.normalize(raw,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replace('\u00a0',' ').replace("\r","");
        if(Pattern.compile("\\b(?:LIMIT|STOP)\\b[^\\n]*\\b(?:NOW|MARKET)\\b").matcher(s).find())return reject("Type d’ordre contradictoire");
        if(ACTION.matcher(s).find()) return reject("Modification / fermeture non prise en charge");
        String symbol=null,side=null,type="MARKET"; BigDecimal entry=null,sl=null,tp=null;
        for(String rawLine:s.split("\n")){
            String line=rawLine.strip().replaceAll("[\\t ]+"," "); if(line.isEmpty()) continue;
            Matcher a=HEADER1.matcher(line),b=HEADER2.matcher(line),e=ENTRY.matcher(line),l=SL.matcher(line),t=TP.matcher(line);
            if(a.matches()||b.matches()){
                if(symbol!=null) return reject("Plusieurs instructions dans un message");
                if(a.matches()){symbol=a.group(1);side=a.group(2);type=a.group(3)==null?"MARKET":a.group(3);if(a.group(4)!=null){if(entry!=null)return reject("Entrée répétée");entry=num(a.group(4));}}
                else {symbol=b.group(3);side=b.group(1);type=b.group(2)==null?"MARKET":b.group(2);if(b.group(4)!=null){if(entry!=null)return reject("Entrée répétée");entry=num(b.group(4));}}
            } else if(e.matches()){if(entry!=null)return reject("Entrée répétée");entry=num(e.group(1));}
            else if(l.matches()){if(sl!=null)return reject("SL répété");sl=num(l.group(1));}
            else if(t.matches()){if(tp!=null)return reject("TP répété");tp=num(t.group(1));}
            else return reject("Ligne inconnue ou ambiguë : format strict requis");
        }
        if(symbol==null||entry==null||sl==null||tp==null)return reject("Symbole, sens, entrée, SL et TP obligatoires");
        if(!allowed.contains(symbol))return reject("Instrument non autorisé");
        if(entry.signum()<=0||sl.signum()<=0||tp.signum()<=0)return reject("Prix non positif");
        side=side.equals("ACHAT")?"BUY":side.equals("VENTE")?"SELL":side;
        if(side.equals("BUY") ? !(sl.compareTo(entry)<0&&entry.compareTo(tp)<0) : !(tp.compareTo(entry)<0&&entry.compareTo(sl)<0))return reject("SL / entrée / TP incohérents");
        return new Result(new Signal(symbol,side,type,entry,sl,tp),"");
    }
    public static boolean fresh(long now,long sent,long maxAgeMs){return sent>0&&sent<=now&&now-sent<=maxAgeMs;}
    public static String hash(String data){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8));StringBuilder b=new StringBuilder();for(byte v:bytes)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}catch(Exception e){throw new IllegalStateException(e);}}
    public static BigDecimal lot(String input){BigDecimal n=num(input.strip());if(n.signum()<=0||n.compareTo(new BigDecimal("100"))>0||n.stripTrailingZeros().scale()>4)throw new IllegalArgumentException("Volume invalide");return n;}
}
