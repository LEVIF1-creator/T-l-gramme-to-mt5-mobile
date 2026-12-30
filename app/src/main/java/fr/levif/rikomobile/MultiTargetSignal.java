package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Strict recognition of numbered targets. The configured lot is never
 * split, increased, rounded up, or transmitted more than once.
 * Choosing one target is an explicit policy, not multi-leg execution.
 */
final class MultiTargetSignal {
 static final String REFUSE="REFUSE",FIRST="FIRST",LAST="LAST";
 private static final Pattern MARKER=Pattern.compile("^\\s*TP\\s*([0-9]+)\\b.*$");
 private static final Pattern LEVEL=Pattern.compile("^TP\\s*([1-9]|10)\\s*[:=@]?\\s*([0-9]{1,10}(?:[.,][0-9]{1,8})?)$");
 record Result(SignalEngine.Signal signal,List<BigDecimal> targets,String reason){
  boolean valid(){return signal!=null;}
  SignalEngine.Signal select(String policy){
   if(!valid()||(!FIRST.equals(policy)&&!LAST.equals(policy)))return null;
   BigDecimal target=targets.get(FIRST.equals(policy)?0:targets.size()-1);
   return new SignalEngine.Signal(signal.symbol(),signal.side(),signal.type(),signal.entry(),signal.sl(),target);
  }
  String description(){
   if(!valid())return reason;
   StringJoiner j=new StringJoiner(" ; ");
   for(int i=0;i<targets.size();i++)j.add("TP"+(i+1)+" "+SignalEngine.fmt(targets.get(i)));
   return j.toString();
  }
 }
 static Result inspect(String raw,Set<String> symbols){
  if(raw==null||raw.length()>3000||raw.isBlank())return null;
  String normalized=Normalizer.normalize(raw,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replace('\u00a0',' ').replace("\r","");
  int markers=0;boolean higher=false;
  for(String line:normalized.split("\n")){
   Matcher m=MARKER.matcher(line.strip());
   if(m.matches()){markers++;if(!"1".equals(m.group(1)))higher=true;}
  }
  if(markers<2&&!higher)return null;
  List<BigDecimal> targets=new ArrayList<>();
  StringBuilder core=new StringBuilder();
  for(String rawLine:normalized.split("\n")){
   String line=rawLine.strip().replaceAll("[\\t ]+"," ");
   if(line.isEmpty())continue;
   Matcher marker=MARKER.matcher(line),level=LEVEL.matcher(line);
   if(marker.matches()){
    if(!level.matches()||targets.size()>=10||Integer.parseInt(level.group(1))!=targets.size()+1)return invalid("Objectifs TP numérotés incomplets, répétés ou hors ordre");
    targets.add(new BigDecimal(level.group(2).replace(',','.')));
   }else core.append(line).append('\n');
  }
  if(targets.size()<2)return invalid("TP1 et TP2 au minimum requis");
  // Mixed numbered and unnumbered targets, other instructions and malformed
  // headers are rejected by the unchanged single-target parser.
  core.append("TP ").append(SignalEngine.fmt(targets.get(0)));
  var parsed=SignalEngine.parse(core.toString(),symbols);
  if(!parsed.ok())return invalid(parsed.reason());
  var first=parsed.signal();BigDecimal previous=first.entry();
  for(BigDecimal level:targets){
   if(level.signum()<=0||(first.side().equals("BUY")?level.compareTo(previous)<=0:level.compareTo(previous)>=0))return invalid("Objectifs non strictement ordonnés dans le sens du signal");
   previous=level;
  }
  return new Result(first,List.copyOf(targets),"");
 }
 private static Result invalid(String reason){return new Result(null,List.of(),reason);}
 static String label(String policy){return FIRST.equals(policy)?"TP1 uniquement":LAST.equals(policy)?"Dernier TP uniquement":"Refuser les signaux multi-TP";}
 private MultiTargetSignal(){}
}
