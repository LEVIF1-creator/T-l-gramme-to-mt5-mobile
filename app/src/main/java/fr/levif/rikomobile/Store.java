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
 static synchronized void log(Context c,String state,String source,String detail,String ticket){append(c,state,source,detail,ticket,null,0);}
 private static void append(Context c,String state,String source,String detail,String ticket,String dedup,long day){
  try{JSONArray old=entries(c),next=new JSONArray();JSONObject item=new JSONObject();item.put("time",System.currentTimeMillis());item.put("state",state);item.put("source",source);item.put("detail",detail);item.put("ticket",ticket);next.put(item);for(int i=0;i<Math.min(old.length(),119);i++)next.put(old.get(i));
   SharedPreferences.Editor ed=prefs(c).edit().putString("journal",next.toString());
   if(dedup!=null){Set<String> seen=new HashSet<>(prefs(c).getStringSet("seen",Collections.emptySet()));seen.add(dedup);ed.putStringSet("seen",seen).putLong("day",day).putInt("daily",daily(c,day)+1);}
   if(!ed.commit())throw new IllegalStateException("Écriture locale impossible");c.sendBroadcast(new Intent(CHANGE).setPackage(c.getPackageName()));
  }catch(JSONException e){throw new IllegalStateException(e);}
 }
 static int daily(Context c,long day){return prefs(c).getLong("day",-1)==day?prefs(c).getInt("daily",0):0;}
 static synchronized boolean accept(Context c,String source,SignalEngine.Signal s,long stamp){
  if(!active(c)||!sourceAllowed(c,source)||!symbols(c).contains(s.symbol()))return false;
  if(!SignalEngine.fresh(System.currentTimeMillis(),stamp,300000)){log(c,"REFUS",source,"Message expiré ou horodatage invalide","");return false;}
  long day=java.time.LocalDate.now().toEpochDay();String key=SignalEngine.hash(s.canonical());
  if(prefs(c).getStringSet("seen",Collections.emptySet()).contains(key)){log(c,"DOUBLON",source,"Signal déjà traité","");return false;}
  if(daily(c,day)>=prefs(c).getInt("limit",5)){log(c,"REFUS",source,"Limite quotidienne atteinte","");return false;}
  if(prefs(c).getStringSet("seen",Collections.emptySet()).size()>=20000){prefs(c).edit().putBoolean("active",false).commit();log(c,"ARRÊT",source,"Capacité anti-doublons atteinte ; contrôle requis","");return false;}
  java.math.BigDecimal lot;try{lot=SignalEngine.lot(prefs(c).getString("lot",""));}catch(Exception e){log(c,"REFUS",source,"Volume non configuré","");return false;}
  OrderDraft draft=new OrderDraft(s,lot,stamp);
  append(c,"SIMULÉ",source,"Signal validé localement — aucun ordre envoyé",draft.display(),key,day);return true;
 }
 static synchronized boolean acceptManual(Context c,SignalEngine.Signal s,java.math.BigDecimal volume){
  if(!symbols(c).contains(s.symbol()))return false;
  long now=System.currentTimeMillis(),day=java.time.LocalDate.now().toEpochDay();
  String key=SignalEngine.hash("manual|"+s.canonical());
  if(prefs(c).getStringSet("seen",Collections.emptySet()).contains(key)||daily(c,day)>=prefs(c).getInt("limit",5)||prefs(c).getStringSet("seen",Collections.emptySet()).size()>=20000)return false;
  OrderDraft draft=new OrderDraft(s,volume,now);
  append(c,"SIMULÉ","Import manuel","Origine et fraîcheur non vérifiées ; aucun ordre transmis",draft.display(),key,day);return true;
 }

}
