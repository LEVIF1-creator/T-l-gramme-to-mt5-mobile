package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Recognition only: a range is not a single entry or an order type.
 * No pending orders, positions, conditional triggers or volume inference.
 */
final class ZoneSignal {
 private static final String NUM="[0-9]{1,10}(?:[.,][0-9]{1,8})?";
 private static final Pattern HEAD=Pattern.compile("^(?:🔴|🟢)?\\s*(BUY|SELL|ACHAT|VENTE)\\s+ZONE(?:\\s+(SWING|SCALP|INTRADAY))?\\s+([A-Z][A-Z0-9._-]{2,19})$");
 private static final Pattern ENTRY=Pattern.compile("^(?:ENTRY|ENTREE|PRICE|PRIX)\\s*[:=]?\\s*("+NUM+")\\s*[/–-]\\s*("+NUM+")$");
 private static final Pattern SL=Pattern.compile("^(?:SL|STOP LOSS)\\s*[:=]?\\s*("+NUM+")$");
 private static final Pattern TARGET=Pattern.compile("^TP([1-9]|10)(?:\\s*\\+\\s*(BE|BREAK[ -]?EVEN))?\\s*[:=]?\\s*("+NUM+")$");
 private static final Pattern LOT=Pattern.compile("^LOT\\s+("+NUM+")\\s+(?:PAR ENTREE|PER ENTRY)$");
 record Target(BigDecimal price,boolean breakEven){}
 record Result(String symbol,String side,BigDecimal low,BigDecimal high,BigDecimal sl,List<Target> targets,BigDecimal advertisedLot,String reason){
  boolean valid(){return symbol!=null;}
  String description(){
   if(!valid())return reason;
   StringBuilder b=new StringBuilder(side+" "+symbol+" — zone "+SignalEngine.fmt(low)+" à "+SignalEngine.fmt(high)+" ; SL "+SignalEngine.fmt(sl));
   for(int i=0;i<targets.size();i++){var t=targets.get(i);b.append(" ; TP").append(i+1).append(" ").append(SignalEngine.fmt(t.price()));if(t.breakEven())b.append(" + BE conditionnel");}
   if(advertisedLot!=null)b.append(" ; lot annoncé ").append(SignalEngine.fmt(advertisedLot)).append(" par entrée");
   return b.toString();
  }
 }
 static Result inspect(String raw,Set<String> allowed){
  if(raw==null||raw.isBlank()||raw.length()>3000)return null;
  String normalized=Normalizer.normalize(raw,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replace('\u00a0',' ').replace("\r","");
  if(!Pattern.compile("\\bZONE\\b").matcher(normalized).find())return null;
  String symbol=null,side=null;BigDecimal low=null,high=null,sl=null,lot=null;List<Target> targets=new ArrayList<>();
  try{
   for(String x:normalized.split("\n")){
    String line=x.strip().replaceAll("[\\t ]+"," ");if(line.isEmpty())continue;
    Matcher head=HEAD.matcher(line),entry=ENTRY.matcher(line),stop=SL.matcher(line),target=TARGET.matcher(line),volume=LOT.matcher(line);
    if(head.matches()){
     if(symbol!=null)return bad("En-tête de zone répété");
     symbol=head.group(3);side=switch(head.group(1)){case "ACHAT"->"BUY";case "VENTE"->"SELL";default->head.group(1);};
    }else if(entry.matches()){
     if(low!=null)return bad("Zone répétée");
     String first=entry.group(1),last=entry.group(2);
     // A shortened integer suffix may only expand within the same prefix.
     // No rollover or decimal abbreviation guessed.
     if(first.matches("[0-9]+")&&last.matches("[0-9]+")&&last.length()<first.length())last=first.substring(0,first.length()-last.length())+last;
     low=num(first);high=num(last);
    }else if(stop.matches()){
     if(sl!=null)return bad("SL répété");sl=num(stop.group(1));
    }else if(target.matches()){
     if(Integer.parseInt(target.group(1))!=targets.size()+1||targets.size()>=10)return bad("TP incomplets ou non ordonnés");
     targets.add(new Target(num(target.group(3)),target.group(2)!=null));
    }else if(volume.matches()){
     if(lot!=null)return bad("Lot répété");lot=SignalEngine.lot(volume.group(1));
    }else return bad("Format de zone non reconnu");
   }
   if(symbol==null||!allowed.contains(symbol)||!positive(low)||!positive(high)||low.compareTo(high)>=0||!positive(sl)||targets.isEmpty())return bad("Zone incomplète, ambiguë ou non autorisée");
   boolean buy=side.equals("BUY");if(buy?sl.compareTo(low)>=0:sl.compareTo(high)<=0)return bad("SL dans la zone ou du mauvais côté");
   BigDecimal previous=buy?high:low;
   for(var t:targets){
    if(!positive(t.price())||(buy?t.price().compareTo(previous)<=0:t.price().compareTo(previous)>=0))return bad("Objectifs incohérents avec la zone");
    previous=t.price();
   }
   return new Result(symbol,side,low,high,sl,List.copyOf(targets),lot,"");
  }catch(RuntimeException e){return bad("Zone invalide");}
 }
 private static BigDecimal num(String s){return new BigDecimal(s.replace(',','.'));}
 private static boolean positive(BigDecimal x){return x!=null&&x.signum()>0;}
 private static Result bad(String reason){return new Result(null,null,null,null,null,List.of(),null,reason);}
 private ZoneSignal(){}
}
