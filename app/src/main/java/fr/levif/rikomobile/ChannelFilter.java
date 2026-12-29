package fr.levif.rikomobile;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Generic channel message classification. Quoted text must not be passed
 * as the new message body. No order placement or inference of position identity.
 */
final class ChannelFilter {
 enum Kind { OPEN, MANAGEMENT, BREAK_EVEN, PARTIAL, REVIEW, IGNORE }
 record Decision(Kind kind,SignalCommand.Command command,long target,String reason){}
 private static final Pattern BE=Pattern.compile("^(?:[+-]?[0-9]+(?:[.,][0-9]+)?\\s*PIPS\\s+)?(?:SL|STOP LOSS)\\s*(?:=+>|->|→|:|=)?\\s*(?:BE|BREAK[ -]?EVEN)\\s*[.!]?$");
 private static final Pattern PARTIAL=Pattern.compile("^(?:TAKE PARTIAL PROFITS(?: NOW)?|CLOSE PARTIAL(?: POSITION)?|PRENDRE (?:DES |LES )?PROFITS PARTIELS|CLOTURE PARTIELLE)\\s*[.!]?$");
 private static final Pattern CONDITIONAL=Pattern.compile("^RR\\s*:\\s*[0-9]+(?:[.,][0-9]+)?\\s+THEN\\s+BE\\s*[.!]?$");
 private static final Pattern SINGLE=Pattern.compile("^([A-Z][A-Z0-9._-]{2,19}\\s+(?:BUY|SELL|ACHAT|VENTE)\\s+[0-9]+(?:[.,][0-9]+)?)\\s+(SL\\s+[0-9]+(?:[.,][0-9]+)?)\\s+(TP\\s+[0-9]+(?:[.,][0-9]+)?)$");
 private static Decision out(Kind k,long target,String reason){return new Decision(k,null,target,reason);}
 static Decision classify(long chat,long message,long replyChat,long replyMessage,String raw,Set<String> symbols){
  if(chat==0||message<=0||raw==null||raw.isBlank()||raw.length()>3000)return out(Kind.IGNORE,0,"Message hors format");
  String normalized=Normalizer.normalize(raw,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replace('\u00a0',' ').replace("\r","").strip();
  // Only decorative marks explicitly seen in status messages are removed,
  // not arbitrary text or punctuation which could change the meaning.
  String commandText=normalized.replace("✅"," ").replace("📌"," ").replaceAll("[\\t ]+"," ").strip();
  boolean reply=replyMessage>0||replyChat!=0;
  long target=replyChat==chat&&replyMessage>0&&replyMessage!=message?replyMessage:0;
  if(BE.matcher(commandText).matches())return out(target>0?Kind.BREAK_EVEN:Kind.REVIEW,target,target>0?"SL au prix d’ouverture de la position liée, à vérifier":"Break-even demandé ; position non identifiée");
  if(PARTIAL.matcher(commandText).matches())return out(Kind.PARTIAL,target,"Clôture partielle demandée ; volume non précisé, aucune exécution");
  if(CONDITIONAL.matcher(commandText).matches())return out(Kind.REVIEW,target,"Mention conditionnelle de break-even ; interprétation à confirmer");
  if(!reply){
   var m=SINGLE.matcher(normalized);
   String candidate=m.matches()?m.group(1)+"\n"+m.group(2)+"\n"+m.group(3):raw;
   var parsed=SignalCommand.parse(chat,message,0,0,candidate,symbols);
   if(parsed.ok()&&parsed.command().kind()==SignalCommand.Kind.OPEN)return new Decision(Kind.OPEN,parsed.command(),message,"Signal complet");
   if(Set.of("CLOSE","CLOSE POSITION","FERMER","FERMER POSITION","CLOTURER","CANCEL","CANCEL ORDER","ANNULER","ANNULER ORDRE").contains(commandText))return out(Kind.REVIEW,0,"Gestion demandée ; position ou ordre non identifié");
  }else if(target>0){
   var parsed=SignalCommand.parse(chat,message,replyChat,replyMessage,raw,symbols);
   if(parsed.ok()&&parsed.command().kind()!=SignalCommand.Kind.OPEN)return new Decision(Kind.MANAGEMENT,parsed.command(),target,"Gestion explicitement liée");
   if(parsed.ok())return out(Kind.REVIEW,target,"Signal complet dans une réponse ; ne pas rouvrir automatiquement");
  }
  return out(Kind.IGNORE,0,"Information, bilan ou instruction non reconnue");
 }
 private ChannelFilter(){}
}
