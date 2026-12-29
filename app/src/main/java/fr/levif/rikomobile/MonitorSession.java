package fr.levif.rikomobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.*;

/** One TDLib session per process, independent of screen lifecycle.
 * Only simulation. All state changes are serialized on the main looper.
 */
final class MonitorSession {
 private static MonitorSession instance;
 static synchronized MonitorSession get(Context context){
  if(instance==null)instance=new MonitorSession(context.getApplicationContext());
  return instance;
 }
 final Context app;
 final Handler main=new Handler(Looper.getMainLooper());
 final TdGateway gateway;
 String status="Déconnecté",auth="",chats="";
 boolean armed=false;
 long armedAt=0;
 private MonitorSession(Context context){
  app=context;Store.prefs(app).edit().putBoolean("active",false).commit();
  gateway=new TdGateway(app,new TdGateway.Events(){
   public void status(String s){main.post(()->status=s);}
   public void auth(String s){main.post(()->{auth=s;if(!"authorizationStateReady".equals(s))disarm();});}
   public void chats(String s){main.post(()->chats=s);}
   public void signal(long chat,long message,long date,String raw){main.post(()->receive(chat,message,date,raw));}
  });
 }
 void start(int id,String hash){if(gateway.running()){status="Session déjà ouverte ou en fermeture";return;}disarm();chats="";status="Connexion…";gateway.start(id,hash);}
 void arm(String channelText){
  try{
   if(!MonitorService.running||!gateway.ready())throw new IllegalStateException("Service ou Telegram non connecté");
   if(Store.symbols(app).isEmpty())throw new IllegalArgumentException("Instruments non configurés");
   SignalEngine.lot(Store.prefs(app).getString("lot",""));
   Set<Long> known=new HashSet<>();
   for(String line:chats.split("\n")){int sep=line.indexOf(" | ");if(sep>0)try{known.add(Long.parseLong(line.substring(0,sep)));}catch(NumberFormatException ignored){}}
   Set<Long> ids=new HashSet<>();
   for(String s:channelText.strip().split("[,\\s]+")){long id=Long.parseLong(s);if(id==0||!known.contains(id))throw new IllegalArgumentException("Choisir uniquement les conversations affichées");ids.add(id);}
   if(ids.isEmpty()||ids.size()>50)throw new IllegalArgumentException("1 à 50 conversations");
   StringJoiner joined=new StringJoiner("\n");for(long id:ids)joined.add(Long.toString(id));
   if(!Store.prefs(app).edit().putString("sources",joined.toString()).putBoolean("active",true).commit())throw new IllegalStateException("Stockage indisponible");
   armedAt=System.currentTimeMillis();gateway.allow(ids);armed=true;status="Surveillance active • simulation";
  }catch(Exception e){disarm();status="Activation refusée : configuration ou connexion incomplète";}
 }
 boolean active(){return armed&&MonitorService.running&&gateway.ready()&&Store.active(app);}
 void disarm(){armed=false;armedAt=0;gateway.allow(Set.of());Store.prefs(app).edit().putBoolean("active",false).commit();}
 void close(){disarm();gateway.close();status="Fermeture de la session";}
 void logout(){disarm();gateway.logout();}
 void receive(long chat,long message,long stamp,String raw){
  if(!active()||stamp<armedAt)return;
  String src=Long.toString(chat);if(!Store.sourceAllowed(app,src))return;
  try{
   var parsed=SignalEngine.parse(raw,Store.symbols(app));
   if(!parsed.ok()){Store.log(app,"REFUS",src,parsed.reason(),"");status="Signal non reconnu";return;}
   boolean accepted=Store.accept(app,src,parsed.signal(),stamp);
   status=accepted?"Signal simulé (message "+message+")":"Signal refusé ou déjà traité";
   if(!Store.active(app))disarm();
  }catch(RuntimeException e){disarm();status="Surveillance arrêtée : erreur de stockage";}
 }
}
