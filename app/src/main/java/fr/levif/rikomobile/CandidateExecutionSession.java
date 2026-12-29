package fr.levif.rikomobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.*;
import org.json.JSONObject;
import static fr.levif.rikomobile.ExecutionDispatcher.*;

/** Android-to-native submission candidate. The native capability gate
 * is locked in this build. No UI can arm it and no live order is sent.
 * Journal reservations precede native submission. STOP invalidates both.
 */
final class CandidateExecutionSession {
 private static CandidateExecutionSession instance;
 static synchronized CandidateExecutionSession get(Context c){
  if(instance==null)instance=new CandidateExecutionSession(c.getApplicationContext());
  return instance;
 }
 private final Context app;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private volatile ExecutionDispatcher dispatcher;
 private volatile String account;
 private volatile String sessionToken;
 private volatile String boundServer;
 private volatile long generation;
 private CandidateExecutionSession(Context c){app=c;}
 private static Class<?> bridge()throws ClassNotFoundException{return Class.forName("fr.levif.mt5bridge.Mt5bridge");}
 static String capability(){
  try{return (String)bridge().getMethod("executionCapability").invoke(null);}
  catch(Exception|LinkageError e){return "UNAVAILABLE";}
 }
 // Deliberately not connected to an activation button in this candidate.
 void start(String login,String password,String server,String host,String group,String policy){
  if(!"QUALIFIED".equals(capability())||!MonitorSession.get(app).active())return;
  final long epoch=++generation;
  final String key=SignalEngine.hash(server.strip().toLowerCase(java.util.Locale.ROOT)+"|"+login.strip()+"|"+group);
  worker.submit(()->{
   try(ExecutionJournal j=new ExecutionJournal(app)){
    if(epoch!=generation)return;
    if(j.hasUnresolved(key))throw new IllegalStateException("Unresolved account journal");
    String token=(String)bridge().getMethod("startExecution",String.class,String.class,String.class,String.class,String.class,String.class).invoke(null,login,password,server,host,group,policy);
    main.post(()->{
     if(epoch!=generation||!MonitorSession.get(app).active()){stop();return;}
     // The journal is opened per operation to avoid retaining an Activity.
     Journal journal=new Journal(){
      public boolean insertValidated(ExecutionLifecycle.Entry e){try(ExecutionJournal db=new ExecutionJournal(app)){return db.insertValidated(e);}}
      public ExecutionLifecycle.Entry advance(String id,String a,ExecutionLifecycle.Evidence e,String ticket){try(ExecutionJournal db=new ExecutionJournal(app)){return db.advance(id,a,e,ticket);}}
     };
     var d=new ExecutionDispatcher(journal,(reserved,draft)->send(token,reserved,draft,BrokerSymbols.resolve(server,draft.signal().symbol())));
     account=key;sessionToken=token;boundServer=server;dispatcher=d;d.arm();
    });
   }catch(Exception|LinkageError e){main.post(()->{if(epoch==generation){stop();Store.log(app,"EXÉCUTION REFUSÉE","MT5","Activation impossible ; aucun ordre.","");}});}
  });
 }
 private static Receipt send(String token,ExecutionLifecycle.Entry reserved,OrderDraft draft,String brokerSymbol)throws Exception{
  var s=draft.signal();
  JSONObject p=new JSONObject();
  p.put("action","OPEN");p.put("side",s.side());p.put("kind",s.type());p.put("symbol",brokerSymbol);p.put("source_id",reserved.id());p.put("volume",draft.volume());p.put("entry",s.entry());p.put("sl",s.sl());p.put("tp",s.tp());p.put("timestamp",draft.receivedAt());
  JSONObject r=new JSONObject((String)bridge().getMethod("submitExecution",String.class,String.class).invoke(null,token,p.toString()));
  return switch(r.optString("state")){
   case "ACKNOWLEDGED" -> new Receipt(Result.ACKNOWLEDGED,r.getString("ticket"));
   case "NOT_SENT" -> new Receipt(Result.NOT_SENT,"");
   case "REJECTED" -> new Receipt(Result.REJECTED,"");
   default -> new Receipt(Result.SUBMISSION_UNKNOWN,"");
  };
 }
 void onOpen(long chat,long message,OrderDraft draft){
  var d=dispatcher;var key=account;
  if(d==null||key==null||draft==null)return;
  // Do not queue new signals behind a previous in-flight request.
  try{
   if(!admission.compareAndSet(false,true)){Store.log(app,"EXÉCUTION IGNORÉE","MT5","Traitement précédent en cours","");return;}
   worker.submit(()->{
    try{
     String token=sessionToken,server=boundServer;
     if(token==null||server==null||d!=dispatcher)return;
     String brokerSymbol=BrokerSymbols.resolve(server,draft.signal().symbol());
     try(ExecutionJournal db=new ExecutionJournal(app)){db.recordOpening(key,chat,message,draft,brokerSymbol);}
     Result result=d.submit(key,chat,message,draft,System.currentTimeMillis());
     if(result==Result.ACKNOWLEDGED){
      try(ExecutionJournal db=new ExecutionJournal(app)){
       var source=db.opening(key,chat,message);
       var entry=db.entry(source.id(),key);
       var evidence=reconcile(token,source,entry);
       if(evidence==null){stop();main.post(()->Store.log(app,"RÉCONCILIATION REQUISE","MT5","Ordre accepté mais position non confirmée ; arrêt préventif.",""));return;}
       db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_OPEN,entry.brokerTicket());
      }
      main.post(()->Store.log(app,"POSITION CONFIRMÉE","MT5","Position identifiée par ticket, symbole, sens et référence RIKO.",""));
     }
     if(result==Result.SUBMISSION_UNKNOWN)stop();
     main.post(()->Store.log(app,"EXÉCUTION "+result,"MT5","Journal de transmission ; ACK ne prouve pas l’ouverture",""));
    }catch(Exception|LinkageError e){stop();}
    finally{admission.set(false);}
   });
  }catch(RuntimeException e){admission.set(false);stop();}
 }
 private static ManagementPlan.Evidence reconcile(String token,ExecutionJournal.OpeningContext source,ExecutionLifecycle.Entry entry)throws Exception{
  if(source==null||entry==null||(!entry.state().equals(ExecutionLifecycle.State.ACKNOWLEDGED)&&!entry.state().equals(ExecutionLifecycle.State.OPEN)))return null;
  long ticket=Long.parseLong(entry.brokerTicket());
  JSONObject r=new JSONObject((String)bridge().getMethod("reconcileOpening",String.class,String.class,String.class,String.class,long.class).invoke(null,token,source.id(),source.symbol(),source.side(),ticket));
  if(!"OPEN_CONFIRMED".equals(r.optString("state"))||r.optLong("ticket")!=ticket||!source.symbol().equals(r.optString("symbol"))||!source.side().equals(r.optString("side")))return null;
  return new ManagementPlan.Evidence(ticket,source.symbol(),source.side(),new java.math.BigDecimal(r.getString("entry")),new java.math.BigDecimal(r.getString("volume")),new java.math.BigDecimal(r.getString("sl")),new java.math.BigDecimal(r.getString("tp")),true,new java.math.BigDecimal(r.optString("min_volume","0")),new java.math.BigDecimal(r.optString("volume_step","0")));
 }
 void onManagement(long chat,long message,long stamp,ChannelFilter.Decision decision){
  String key=account,token=sessionToken;
  if(dispatcher==null||key==null||token==null||decision.target()<=0)return;
  if(!admission.compareAndSet(false,true)){Store.log(app,"GESTION IGNORÉE","MT5","Traitement précédent en cours","");return;}
  final long epoch=generation;
  try{worker.submit(()->{
   try(ExecutionJournal db=new ExecutionJournal(app)){
    if(epoch!=generation||!SignalEngine.fresh(System.currentTimeMillis(),stamp,OrderDraft.TTL_MS))return;
    var source=db.opening(key,chat,decision.target());
    if(source==null){main.post(()->Store.log(app,"GESTION REFUSÉE","MT5","Signal original non retrouvé",""));return;}
    var entry=db.entry(source.id(),key);
    var proof=reconcile(token,source,entry);
    var fraction=PartialPolicy.fraction(Store.prefs(app).getString("partial_percent",""));
    var plan=ManagementPlan.plan(decision,proof,fraction,proof==null?null:proof.minimum(),proof==null?null:proof.step());
    if(epoch!=generation)return;
    if(!plan.allowed()){main.post(()->Store.log(app,"GESTION REFUSÉE","MT5",plan.reason(),""));return;}
    if(!db.recordManagement(key,chat,message,source,plan))return;
    var result=ManagementDispatch.dispatch(db,key,chat,message,decision.target(),stamp,plan,proof.volume(),()->epoch==generation&&dispatcher!=null,id->{
     JSONObject p=new JSONObject();
     p.put("action",plan.action());p.put("side",source.side());p.put("symbol",source.symbol());p.put("source_id",id);p.put("ticket",plan.ticket());p.put("timestamp",stamp);
     if(plan.volume()!=null)p.put("volume",plan.volume());if(plan.sl()!=null)p.put("sl",plan.sl());if(plan.tp()!=null)p.put("tp",plan.tp());
     JSONObject response=new JSONObject((String)bridge().getMethod("manageExecution",String.class,String.class,String.class).invoke(null,token,source.id(),p.toString()));
     var r=switch(response.optString("state")){
      case "MANAGEMENT_CONFIRMED" -> ManagementDispatch.Result.MANAGEMENT_CONFIRMED;
      case "NOT_SENT" -> ManagementDispatch.Result.NOT_SENT;
      case "REJECTED" -> ManagementDispatch.Result.REJECTED;
      default -> ManagementDispatch.Result.SUBMISSION_UNKNOWN;
     };
     return new ManagementDispatch.Receipt(r,response.optString("ticket",""));
    });
    if(result==ManagementDispatch.Result.MANAGEMENT_CONFIRMED&&plan.action().equals("CLOSE"))db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_CLOSED,entry.brokerTicket());
    if(result==ManagementDispatch.Result.SUBMISSION_UNKNOWN)stop();
    main.post(()->Store.log(app,"GESTION "+result,"MT5",plan.action()+" — résultat de réconciliation",""));
   }catch(Exception|LinkageError e){stop();}
   finally{admission.set(false);}
  });}catch(RuntimeException e){admission.set(false);stop();}
 }
 private final java.util.concurrent.atomic.AtomicBoolean admission=new java.util.concurrent.atomic.AtomicBoolean();
 synchronized void stop(){
  generation++;var d=dispatcher;dispatcher=null;account=null;sessionToken=null;boundServer=null;if(d!=null)d.stop();
  try{bridge().getMethod("stopExecution").invoke(null);}catch(Exception|LinkageError ignored){}
 }
}
