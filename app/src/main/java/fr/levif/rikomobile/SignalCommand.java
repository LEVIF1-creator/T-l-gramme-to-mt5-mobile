package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Parse management commands only when the original Telegram message is identifiable. */
public final class SignalCommand {
 public enum Kind { OPEN, CLOSE, MODIFY, CANCEL }
 public record Command(Kind kind, long chat, long message, long target, SignalEngine.Signal opening, BigDecimal sl, BigDecimal tp) {}
 public record Result(Command command,String reason){public boolean ok(){return command!=null;}}
 private static final Pattern LEVEL=Pattern.compile("^(SL|STOP LOSS|TP|TAKE PROFIT)\\s*[:=]?\\s*([0-9]{1,10}(?:[.,][0-9]{1,8})?)$");
 private static Result fail(String why){return new Result(null,why);}
 public static Result parse(long chat,long message,long replyChat,long replyMessage,String raw,Set<String> symbols){
  if(chat==0||message<=0||raw==null||raw.isBlank()||raw.length()>3000)return fail("Identité du message ou texte invalide");
  var opening=SignalEngine.parse(raw,symbols);
  if(opening.ok())return new Result(new Command(Kind.OPEN,chat,message,message,opening.signal(),null,null),"");
  String text=Normalizer.normalize(raw,Normalizer.Form.NFD).replaceAll("\\p{M}","").toUpperCase(Locale.ROOT).replace('\u00a0',' ').replace("\r","").strip();
  if(replyChat!=chat||replyMessage<=0||replyMessage==message)return fail("Gestion : réponse au signal d’origine obligatoire");
  if(Set.of("CLOSE","CLOSE POSITION","FERMER","FERMER POSITION","CLOTURER").contains(text))return new Result(new Command(Kind.CLOSE,chat,message,replyMessage,null,null,null),"");
  if(Set.of("CANCEL","CANCEL ORDER","ANNULER","ANNULER ORDRE").contains(text))return new Result(new Command(Kind.CANCEL,chat,message,replyMessage,null,null,null),"");
  BigDecimal sl=null,tp=null;
  for(String line:text.split("\n")){
   line=line.strip().replaceAll("[\\t ]+"," ");
   if(line.isEmpty()||line.equals("MODIFY")||line.equals("MODIFIER")||line.equals("UPDATE"))continue;
   Matcher m=LEVEL.matcher(line);if(!m.matches())return fail("Modification ambiguë ou non prise en charge");
   BigDecimal n=new BigDecimal(m.group(2).replace(',','.'));if(n.signum()<=0)return fail("Niveau non positif");
   if(m.group(1).equals("SL")||m.group(1).equals("STOP LOSS")){if(sl!=null)return fail("SL répété");sl=n;}
   else{if(tp!=null)return fail("TP répété");tp=n;}
  }
  if(sl==null&&tp==null)return fail("Aucun niveau explicite");
  return new Result(new Command(Kind.MODIFY,chat,message,replyMessage,null,sl,tp),"");
 }
 public static String sourceOrderId(String accountKey,Command command){return SignalEngine.hash(accountKey+"|"+command.chat()+"|"+command.target());}
 private SignalCommand(){}
}
