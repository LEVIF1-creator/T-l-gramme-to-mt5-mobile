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
 final ManagementContext context=new ManagementContext();
 boolean armed=false;
 long armedAt=0;
 private MonitorSession(Context context){
  app=context;try(ExecutionJournal j=new ExecutionJournal(app)){j.recoverInterrupted();}catch(RuntimeException e){status="Journal d’exécution indisponible";}Store.prefs(app).edit().putBoolean("active",false).commit();
  gateway=new TdGateway(app,new TdGateway.Events(){
   public void status(String s){main.post(()->status=s);}
   public void auth(String s){main.post(()->{auth=s;if(!"authorizationStateReady".equals(s))disarm();});}
   public void chats(String s){main.post(()->chats=s);}
   public void connection(String s){main.post(()->{
    if(!armed)return;
    String label="connectionStateReady".equals(s)?"Telegram reconnecté":"Telegram : connexion perturbée";
    status=label;
    Store.log(app,"ÉTAT CONNEXION","Telegram",label+" — contrôle de fraîcheur conservé","");
   });}
   public void edited(long chat,long message,long originalDate,long revision,String raw){main.post(()->{
    if(!active()||!Store.sourceAllowed(app,Long.toString(chat))||revision<armedAt||!SignalEngine.fresh(System.currentTimeMillis(),revision,OrderDraft.TTL_MS))return;
    if(ZoneSignal.inspect(raw,Store.symbols(app))!=null){Store.log(app,"ZONE MODIFIÉE — À VÉRIFIER",Long.toString(chat),"Aucun nouvel ordre ; aucune modification automatique de zone.","");return;}
    if(Store.isMultiTarget(app,Long.toString(chat),message)||MultiTargetSignal.inspect(raw,Store.symbols(app))!=null){
     Store.log(app,"ÉDITION MULTI-TP — À VÉRIFIER",Long.toString(chat),"Pas de modification automatique d’un signal multi-objectif ; utiliser une instruction SL/TP explicite liée.","");return;
    }
    var parsed=ChannelFilter.classify(chat,message,0,0,raw,Store.symbols(app));
    if(parsed.kind()==ChannelFilter.Kind.OPEN&&CandidateExecutionSession.get(app).active()){
     CandidateExecutionSession.get(app).onEdited(chat,message,originalDate,revision,parsed.command().opening());
    }else Store.log(app,"MESSAGE MODIFIÉ — À VÉRIFIER",Long.toString(chat),"Message "+message+" modifié. Aucun nouvel ordre.","");
   });}
   public void signal(long chat,long message,long date,long replyChat,long replyMessage,String raw){main.post(()->receive(chat,message,date,replyChat,replyMessage,raw));}
  });
 }
 void start(int id,String hash){if(gateway.running()){status="Session déjà ouverte ou en fermeture";return;}disarm();chats="";status="Connexion…";gateway.start(id,hash);}
 void arm(String channelText){
  disarm();
  try{
   if(!MonitorService.running||!gateway.ready())throw new IllegalStateException("Service ou Telegram non connecté");
   if(Store.symbols(app).isEmpty())throw new IllegalArgumentException("Instruments non configurés");
   SignalEngine.lot(Store.prefs(app).getString("lot",""));
   Set<Long> known=gateway.knownChats();
   Set<Long> ids=new HashSet<>();
   for(String s:channelText.strip().split("[,\\s]+")){long id=Long.parseLong(s);if(id==0||!known.contains(id))throw new IllegalArgumentException("Choisir uniquement les conversations affichées");ids.add(id);}
   if(ids.isEmpty()||ids.size()>50)throw new IllegalArgumentException("1 à 50 conversations");
   StringJoiner joined=new StringJoiner("\n");for(long id:ids)joined.add(Long.toString(id));
   if(!Store.prefs(app).edit().putString("sources",joined.toString()).putBoolean("active",true).commit())throw new IllegalStateException("Stockage indisponible");
   context.clear();armedAt=System.currentTimeMillis();gateway.allow(ids);armed=true;status="Surveillance active • simulation";
  }catch(Exception e){disarm();status="Activation refusée : configuration ou connexion incomplète";}
 }
 boolean active(){return armed&&MonitorService.running&&gateway.ready()&&Store.active(app);}
 void disarm(){context.clear();armed=false;armedAt=0;gateway.allow(Set.of());ShadowSession.get(app).stop();CandidateExecutionSession.get(app).stop();Store.prefs(app).edit().putBoolean("active",false).commit();}
 void close(){disarm();gateway.close();status="Fermeture de la session";}
 void logout(){disarm();gateway.logout();}
 void receive(long chat,long message,long stamp,long replyChat,long replyMessage,String raw){
  if(!active()||stamp<armedAt||!SignalEngine.fresh(System.currentTimeMillis(),stamp,OrderDraft.TTL_MS))return;
  String src=Long.toString(chat);if(!Store.sourceAllowed(app,src))return;
  try{
   var zone=ZoneSignal.inspect(raw,Store.symbols(app));
   if(zone!=null){
    Store.log(app,zone.valid()?"ZONE RECONNUE — À VÉRIFIER":"ZONE REFUSÉE",src,zone.description()+" ; aucun ordre transmis.","");
    status="Signal de zone — aucun ordre";return;
   }
   var multi=MultiTargetSignal.inspect(raw,Store.symbols(app));
   String multiDetail=null;
   ChannelFilter.Decision parsed;
   if(multi!=null){
    if(replyChat!=0||replyMessage!=0){Store.log(app,"MULTI-TP REFUSÉ",src,"Un signal multi-objectif dans une réponse ne déclenche jamais une ouverture.","");return;}
    String policy=Store.prefs(app).getString("multi_tp_policy",MultiTargetSignal.REFUSE);
    var selected=multi.select(policy);
    if(selected==null){Store.log(app,"MULTI-TP REFUSÉ",src,multi.description()+" — "+MultiTargetSignal.label(policy)+" ; aucun ordre transmis.","");status="Signal multi-TP non copié";return;}
    multiDetail=multi.description()+" — "+MultiTargetSignal.label(policy)+" ; volume fixe, aucun fractionnement";
    parsed=new ChannelFilter.Decision(ChannelFilter.Kind.OPEN,new SignalCommand.Command(SignalCommand.Kind.OPEN,chat,message,message,selected,null,null),message,multiDetail);
   }else parsed=ChannelFilter.classify(chat,message,replyChat,replyMessage,raw,Store.symbols(app));
   long inferred=context.observe(chat,message,stamp,replyChat,replyMessage,raw,parsed);
   if(parsed.kind()==ChannelFilter.Kind.IGNORE)return;
   if(parsed.kind()!=ChannelFilter.Kind.OPEN){
    Store.log(app,"GESTION REÇUE",src,parsed.kind()+" — cible "+parsed.target(),"");
    if(inferred>0){Store.log(app,"CIBLE CONTEXTUELLE (SIMULATION)",src,"Signal d’origine "+inferred+" ; réponse précédente explicite. Aucun ordre transmis.","");}
    else if(CandidateExecutionSession.get(app).active())CandidateExecutionSession.get(app).onManagement(chat,message,stamp,parsed);
    status="Instruction de gestion détectée — voir journal";return;
   }
   var cmd=parsed.command();boolean live=CandidateExecutionSession.get(app).active();boolean accepted=Store.accept(app,src,message,cmd.opening(),stamp,live,multiDetail);
   status=accepted?(live?"Signal reçu pour copie":"Signal simulé")+" (message "+message+")":"Signal refusé ou déjà traité";
   if(accepted){context.accepted(chat,message,stamp);var draft=Store.latestTelegramDraft(app);if(live)CandidateExecutionSession.get(app).onOpen(chat,message,draft);else ShadowSession.get(app).check(chat,message,draft);}
   if(!Store.active(app))disarm();
  }catch(RuntimeException e){disarm();status="Surveillance arrêtée : erreur de stockage";}
 }
}
