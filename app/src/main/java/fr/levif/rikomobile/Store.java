package fr.levif.rikomobile;
import android.content.*;
import org.json.*;
import java.util.*;

final class Store {
 static final String CHANGE="fr.levif.rikomobile.CHANGED";
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("riko_local",Context.MODE_PRIVATE);}
 static boolean active(Context c){return prefs(c).getBoolean("active",false);}
 static Set<String> symbols(Context c){Set<String>s=new HashSet<>();for(String x:prefs(c).getString("symbols","").split(",")){if(!x.isBlank())s.add(x.strip().toUpperCase(Locale.ROOT));}return s;}
 static boolean sourceAllowed(Context c,String title){for(String x:prefs(c).getString("sources","").split("\n"))if(!x.isBlank()&&x.strip().equals(title))return true;return false;}
 static JSONArray entries(Context c){try{return new JSONArray(prefs(c).getString("journal","[]"));}catch(JSONException e){return new JSONArray();}}
 static synchronized void log(Context c,String state,String source,String detail,String ticket){append(c,state,source,detail,ticket,null,0,null,null);}
 private static void append(Context c,String state,String source,String detail,String ticket,String dedup,long day,OrderDraft incoming,String multiDetail){
  try{JSONArray old=entries(c),next=new JSONArray();JSONObject item=new JSONObject();item.put("time",System.currentTimeMillis());item.put("state",state);item.put("source",source);item.put("detail",detail);item.put("ticket",ticket);next.put(item);for(int i=0;i<Math.min(old.length(),119);i++)next.put(old.get(i));
   SharedPreferences.Editor ed=prefs(c).edit().putString("journal",next.toString());
   if(dedup!=null){Set<String> seen=new HashSet<>(prefs(c).getStringSet("seen",Collections.emptySet()));seen.add(dedup);ed.putStringSet("seen",seen).putLong("day",day).putInt("daily",daily(c,day)+1);
    if(multiDetail!=null){Set<String> multi=new HashSet<>(prefs(c).getStringSet("multi_tp_seen",Collections.emptySet()));multi.add(dedup);ed.putStringSet("multi_tp_seen",multi);}
   }
   if(incoming!=null){JSONObject t=new JSONObject();t.put("canonical",incoming.signal().canonical());t.put("volume",SignalEngine.fmt(incoming.volume()));t.put("receivedAt",incoming.receivedAt());ed.putString("latest_telegram_draft",t.toString());}
   if(!ed.commit())throw new IllegalStateException("Écriture locale impossible");c.sendBroadcast(new Intent(CHANGE).setPackage(c.getPackageName()));
  }catch(JSONException e){throw new IllegalStateException(e);}
 }
 static int daily(Context c,long day){return prefs(c).getLong("day",-1)==day?prefs(c).getInt("daily",0):0;}
 static boolean isMultiTarget(Context c,String source,long message){return prefs(c).getStringSet("multi_tp_seen",Collections.emptySet()).contains(SignalEngine.hash("telegram|"+source+"|"+message));}
 static synchronized boolean accept(Context c,String source,long message,SignalEngine.Signal s,long stamp,boolean live){return accept(c,source,message,s,stamp,live,null);}
 static synchronized boolean accept(Context c,String source,long message,SignalEngine.Signal s,long stamp,boolean live,String multiDetail){
  if(!active(c)||!sourceAllowed(c,source)||!symbols(c).contains(s.symbol()))return false;
  if(!SignalEngine.fresh(System.currentTimeMillis(),stamp,300000)){log(c,"REFUS",source,"Message expiré ou horodatage invalide","");return false;}
  long day=java.time.LocalDate.now().toEpochDay();String key=SignalEngine.hash("telegram|"+source+"|"+message);
  if(prefs(c).getStringSet("seen",Collections.emptySet()).contains(key)){log(c,"DOUBLON",source,"Signal déjà traité","");return false;}
  if(daily(c,day)>=prefs(c).getInt("limit",5)){log(c,"REFUS",source,"Limite quotidienne atteinte","");return false;}
  if(prefs(c).getStringSet("seen",Collections.emptySet()).size()>=20000){prefs(c).edit().putBoolean("active",false).commit();log(c,"ARRÊT",source,"Capacité anti-doublons atteinte ; contrôle requis","");return false;}
  java.math.BigDecimal lot;try{lot=SignalEngine.lot(prefs(c).getString("lot",""));}catch(Exception e){log(c,"REFUS",source,"Volume non configuré","");return false;}
  OrderDraft draft=new OrderDraft(s,lot,stamp);
  String detail=live?"Signal admissible localement — voir résultat MT5":"Signal validé localement — aucun ordre envoyé";
  if(multiDetail!=null)detail+=" — "+multiDetail;
  append(c,live?"SIGNAL REÇU":"SIMULÉ",source,detail,draft.display(),key,day,draft,multiDetail);return true;
 }
 static synchronized boolean acceptManual(Context c,SignalEngine.Signal s,java.math.BigDecimal volume){
  if(!symbols(c).contains(s.symbol()))return false;
  long now=System.currentTimeMillis(),day=java.time.LocalDate.now().toEpochDay();
  String key=SignalEngine.hash("manual|"+s.canonical());
  if(prefs(c).getStringSet("seen",Collections.emptySet()).contains(key)||daily(c,day)>=prefs(c).getInt("limit",5)||prefs(c).getStringSet("seen",Collections.emptySet()).size()>=20000)return false;
  OrderDraft draft=new OrderDraft(s,volume,now);
  append(c,"SIMULÉ","Import manuel","Origine et fraîcheur non vérifiées ; aucun ordre transmis",draft.display(),key,day,null,null);return true;
 }

 static OrderDraft latestTelegramDraft(Context c){
  try{
   JSONObject t=new JSONObject(prefs(c).getString("latest_telegram_draft",""));
   String[] p=t.getString("canonical").split("\\|",-1);
   if(p.length!=6)return null;
   var parsed=SignalEngine.parse(p[1]+" "+(p[2].equals("MARKET")?"":p[2]+" ")+p[0]+" "+p[3]+"\nSL "+p[4]+"\nTP "+p[5],symbols(c));
   if(!parsed.ok()||!parsed.signal().canonical().equals(t.getString("canonical")))return null;
   return new OrderDraft(parsed.signal(),SignalEngine.lot(t.getString("volume")),t.getLong("receivedAt"));
  }catch(Exception e){return null;}
 }
}
