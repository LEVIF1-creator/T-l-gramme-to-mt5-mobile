package fr.levif.rikomobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.*;
import org.json.JSONObject;
import static fr.levif.rikomobile.ExecutionDispatcher.*;

/** Explicitly armed Android-to-native experimental copier. Journal reservations precede submission. STOP cancels new admission. */
final class CandidateExecutionSession {
 private static CandidateExecutionSession instance;
 static synchronized CandidateExecutionSession get(Context c){
  if(instance==null)instance=new CandidateExecutionSession(c.getApplicationContext());
  return instance;
 }
 private final Context app;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32));
 private volatile boolean starting;
 private volatile long armedAt;
 private volatile String state="ARRÊTÉ";
 boolean active(){return dispatcher!=null;}
 String state(){return state;}
 private volatile ExecutionDispatcher dispatcher;
 private volatile String account;
 private volatile String sessionToken;
 private volatile String boundServer;
 private volatile java.math.BigDecimal boundMaxDeviation;
 private volatile boolean pendingGTCEnabled;
 private volatile long generation;
 private CandidateExecutionSession(Context c){app=c;}
 private static Class<?> bridge()throws ClassNotFoundException{return Class.forName("fr.levif.mt5bridge.Mt5bridge");}
 static String capability(){
  try{return (String)bridge().getMethod("executionCapability").invoke(null);}
  catch(Exception|LinkageError e){return "UNAVAILABLE";}
 }
 synchronized boolean start(String login,String password,String server,String host,String group,String policy){
  if(starting||active()||!"EXPERIMENTAL_LIVE_OPT_IN".equals(capability())||!MonitorSession.get(app).active())return false;
  starting=true;state="CONNEXION RÉELLE EN COURS";
  final long epoch=++generation;
  final String key=SignalEngine.hash(server.strip().toLowerCase(java.util.Locale.ROOT)+"|"+login.strip());
  worker.submit(()->{
   try(ExecutionJournal j=new ExecutionJournal(app)){
    if(epoch!=generation)return;
    if(j.hasUnresolved(key))throw new IllegalStateException("Unresolved account journal");
    JSONObject settings=new JSONObject(policy);
    boolean pendingAllowed="RIKO_PENDING_GTC_OPT_IN".equals(settings.optString("pending_gtc_consent"));
    java.math.BigDecimal maxDeviation=new java.math.BigDecimal(settings.getString("max_deviation"));
    if(maxDeviation.signum()<=0)throw new IllegalArgumentException("Invalid deviation");
    String token=(String)bridge().getMethod("startExecution",String.class,String.class,String.class,String.class,String.class,String.class).invoke(null,login,password,server,host,group,policy);
    // Do not admit new orders until old known positions have been reviewed.
    // Unknown submissions still block startup above; no automatic retry.
    boolean safe=true;
    var oldPositions=j.openContexts(key);
    if(oldPositions.size()>5)safe=false;
    else for(var source:oldPositions){
     if(epoch!=generation)return;
     var entry=j.entry(source.id(),key);
     try{
      var evidence=reconcile(token,source,entry);
      if(epoch!=generation)return;
      if(evidence==null){
       if(confirmedClosed(token,source,entry)&&epoch==generation){
        j.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_CLOSED,entry.brokerTicket());
        Store.log(app,"REPRISE — CLÔTURE CONFIRMÉE","MT5","Ticket "+entry.brokerTicket(),"");
       }else safe=false;
      }else if(evidence.sl().signum()<=0||evidence.tp().signum()<=0)safe=false;
     }catch(Exception|LinkageError ex){safe=false;}
    }
    if(!auditPendingOrders(j,key,token,epoch))safe=false;
    final boolean resumeSafe=safe;
    main.post(()->{
     if(epoch!=generation)return;
     if(!MonitorSession.get(app).active()){stop();return;}
     // The journal is opened per operation to avoid retaining an Activity.
     Journal journal=new Journal(){
      public boolean insertValidated(ExecutionLifecycle.Entry e){try(ExecutionJournal db=new ExecutionJournal(app)){return db.insertValidated(e);}}
      public ExecutionLifecycle.Entry advance(String id,String a,ExecutionLifecycle.Evidence e,String ticket){try(ExecutionJournal db=new ExecutionJournal(app)){return db.advance(id,a,e,ticket);}}
     };
     var d=new ExecutionDispatcher(journal,(reserved,draft)->send(token,reserved,draft,BrokerSymbols.resolve(server,draft.signal().symbol())));
     account=key;sessionToken=token;boundServer=server;boundMaxDeviation=maxDeviation;pendingGTCEnabled=pendingAllowed;if(resumeSafe)d.arm();armedAt=System.currentTimeMillis();dispatcher=d;starting=false;
     state=resumeSafe?"COPIE RÉELLE ARMÉE — TRANSPORT EXPÉRIMENTAL":"OUVERTURES BLOQUÉES — REPRISE NON CONFIRMÉE";
     if(resumeSafe)Store.log(app,"RÉEL ARMÉ","MT5","Session authentifiée ; aucun ordre de test. Attente des nouveaux signaux.","");
     else alert("REPRISE NON CONFIRMÉE","Vérifier les anciennes positions dans MT5. Nouvelles ouvertures bloquées ; seuls les tickets déjà identifiés peuvent être gérés.");
    });
   }catch(Exception|LinkageError e){main.post(()->{if(epoch==generation){stop();Store.log(app,"EXÉCUTION REFUSÉE","MT5","Activation impossible ; aucun ordre.","");}});}
  });return true;
 }
 private Receipt send(String token,ExecutionLifecycle.Entry reserved,OrderDraft draft,String brokerSymbol)throws Exception{
  var s=draft.signal();
  JSONObject p=new JSONObject();
  p.put("action","OPEN");p.put("side",s.side());p.put("kind",s.type());p.put("symbol",brokerSymbol);p.put("source_id",reserved.id());p.put("volume",draft.volume());p.put("entry",s.entry());p.put("sl",s.sl());p.put("tp",s.tp());p.put("timestamp",draft.receivedAt());
  JSONObject r=new JSONObject((String)bridge().getMethod("submitExecution",String.class,String.class).invoke(null,token,p.toString()));
  Store.log(app,"RÉPONSE MT5", "MT5",r.optString("state")+" / code "+r.optInt("retcode")+" / "+r.optString("reason"),"");
  return switch(r.optString("state")){
   case "ACKNOWLEDGED" -> new Receipt(Result.ACKNOWLEDGED,r.getString("ticket"));
   case "NOT_SENT" -> new Receipt(Result.NOT_SENT,"");
   case "REJECTED" -> new Receipt(Result.REJECTED,"");
   default -> new Receipt(Result.SUBMISSION_UNKNOWN,"");
  };
 }
 void onOpen(long chat,long message,OrderDraft draft){
  var d=dispatcher;var key=account;
  if(d==null||key==null||draft==null||draft.receivedAt()<armedAt)return;
  if(!d.acceptsOpenings()){Store.log(app,"OUVERTURE BLOQUÉE","MT5","Gestion des positions identifiées uniquement.","");return;}
  if(!draft.signal().type().equals("MARKET")&&!pendingGTCEnabled){Store.log(app,"ORDRE DIFFÉRÉ BLOQUÉ","MT5","LIMIT/STOP : autorisation GTC distincte non activée.","");return;}
  final long epoch=generation;
  try{
   worker.submit(()->{
    try{
     String token=sessionToken,server=boundServer;
     java.math.BigDecimal maxDeviation=boundMaxDeviation;
     if(epoch!=generation||token==null||server==null||maxDeviation==null||d!=dispatcher||!d.acceptsOpenings())return;
     if(!draft.usable(System.currentTimeMillis())){Store.log(app,"SIGNAL EXPIRÉ","MT5","Aucun ordre transmis.","");return;}
     String brokerSymbol=BrokerSymbols.resolve(server,draft.signal().symbol());
     try(ExecutionJournal db=new ExecutionJournal(app)){db.recordOpening(key,chat,message,draft,brokerSymbol);}
     Result result=d.submit(key,chat,message,draft,System.currentTimeMillis());
     if(result==Result.ACKNOWLEDGED&&!draft.signal().type().equals("MARKET")){
      try(ExecutionJournal db=new ExecutionJournal(app)){
       boolean verified=auditPendingOrders(db,key,token,epoch);
       var source=db.opening(key,chat,message);
       var entry=db.entry(source.id(),key);
       if(!verified||entry.state()==ExecutionLifecycle.State.ACKNOWLEDGED||entry.state()==ExecutionLifecycle.State.FILLED_UNRECONCILED){
        d.stop();
        if(epoch==generation&&dispatcher==d)state="OUVERTURES BLOQUÉES — ORDRE DIFFÉRÉ NON CONFIRMÉ";
        alert("ORDRE DIFFÉRÉ NON CONFIRMÉ","Ordre possiblement actif chez le courtier ; aucun renvoi automatique. Vérifier MT5.");
       }else Store.log(app,"ORDRE DIFFÉRÉ CONFIRMÉ","MT5",entry.state().name()+" — ticket "+entry.brokerTicket(),"");
      }
      return;
     }
     if(result==Result.ACKNOWLEDGED){
      try(ExecutionJournal db=new ExecutionJournal(app)){
       var source=db.opening(key,chat,message);
       var entry=db.entry(source.id(),key);
       var evidence=reconcile(token,source,entry);
       if(evidence==null){d.stop();if(epoch==generation&&dispatcher==d)state="OUVERTURES BLOQUÉES — RÉCONCILIATION REQUISE";alert("RÉCONCILIATION REQUISE","Ordre accepté mais position non confirmée ; aucun renvoi. Vérifier MT5.");return;}
       if(evidence.volume().compareTo(draft.volume())!=0||evidence.sl().compareTo(draft.signal().sl())!=0||evidence.tp().compareTo(draft.signal().tp())!=0){
        db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_OPEN,entry.brokerTicket());
        d.stop();
        if(epoch==generation&&dispatcher==d)state="OUVERTURES BLOQUÉES — PROTECTION OU VOLUME NON CONFORME";
        alert("POSITION NON CONFORME","Volume ou SL/TP différent du signal ; vérifier MT5 immédiatement.");
        return;
       }
       db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_OPEN,entry.brokerTicket());
       if(evidence.entry().subtract(draft.signal().entry()).abs().compareTo(maxDeviation)>0){
        d.stop();
        if(epoch==generation&&dispatcher==d)state="OUVERTURES BLOQUÉES — ÉCART DE PRIX CONFIRMÉ";
        alert("ÉCART DE PRIX CONFIRMÉ","Position existante conservée ; nouvelles ouvertures bloquées. Vérifier MT5.");
        return;
       }
      }
      main.post(()->Store.log(app,"POSITION CONFIRMÉE","MT5","Position identifiée par ticket, symbole, sens et référence RIKO.",""));
     }
     if(result==Result.SUBMISSION_UNKNOWN){d.stop();if(epoch==generation&&dispatcher==d)state="OUVERTURES BLOQUÉES — OUVERTURE INCERTAINE";alert("OUVERTURE INCERTAINE","Résultat courtier inconnu ; aucun renvoi automatique. Vérifier MT5. Seules les positions déjà confirmées restent éligibles à la gestion.");}
     main.post(()->Store.log(app,"EXÉCUTION "+result,"MT5","Journal de transmission ; ACK ne prouve pas l’ouverture",""));
    }catch(Exception|LinkageError e){stop();Store.log(app,"ARRÊT MT5","MT5","Erreur de transmission ou journal ; vérifier le terminal.","");}
   });
  }catch(RuntimeException e){stop();Store.log(app,"ARRÊT MT5","MT5","File saturée ; vérifier les signaux non traités.","");}
 }
 private static boolean confirmedClosed(String token,ExecutionJournal.OpeningContext source,ExecutionLifecycle.Entry entry)throws Exception{
  if(entry==null||source==null||entry.state()!=ExecutionLifecycle.State.OPEN)return false;
  return Boolean.TRUE.equals(bridge().getMethod("reconcileClosed",String.class,String.class,String.class,String.class,long.class,long.class)
    .invoke(null,token,source.id(),source.symbol(),source.side(),Long.parseLong(entry.brokerTicket()),source.received()));
 }
 private static ManagementPlan.Evidence reconcile(String token,ExecutionJournal.OpeningContext source,ExecutionLifecycle.Entry entry)throws Exception{
  if(source==null||entry==null||(!entry.state().equals(ExecutionLifecycle.State.ACKNOWLEDGED)&&!entry.state().equals(ExecutionLifecycle.State.OPEN)))return null;
  long ticket=Long.parseLong(entry.brokerTicket());
  JSONObject r=new JSONObject((String)bridge().getMethod("reconcileOpening",String.class,String.class,String.class,String.class,long.class).invoke(null,token,source.id(),source.symbol(),source.side(),ticket));
  if((!"OPEN_CONFIRMED".equals(r.optString("state"))&&!"OWNED_UNPROTECTED".equals(r.optString("state")))||r.optLong("ticket")!=ticket||!source.symbol().equals(r.optString("symbol"))||!source.side().equals(r.optString("side")))return null;
  return new ManagementPlan.Evidence(ticket,source.symbol(),source.side(),new java.math.BigDecimal(r.getString("entry")),new java.math.BigDecimal(r.getString("volume")),new java.math.BigDecimal(r.getString("sl")),new java.math.BigDecimal(r.getString("tp")),true,new java.math.BigDecimal(r.optString("min_volume","0")),new java.math.BigDecimal(r.optString("volume_step","0")));
 }
 private ManagementDispatch.Receipt sendManagement(String token,ExecutionJournal.OpeningContext source,ManagementPlan.Plan plan,long stamp,String id)throws Exception{

     JSONObject p=new JSONObject();
     p.put("action",plan.action());p.put("side",source.side());p.put("symbol",source.symbol());p.put("source_id",id);p.put("ticket",plan.ticket());p.put("timestamp",stamp);p.put("original_timestamp",source.received());
     if(plan.volume()!=null)p.put("volume",plan.volume());if(plan.sl()!=null)p.put("sl",plan.sl());if(plan.tp()!=null)p.put("tp",plan.tp());
     JSONObject response=new JSONObject((String)bridge().getMethod("manageExecution",String.class,String.class,String.class).invoke(null,token,source.id(),p.toString()));
     var r=switch(response.optString("state")){
      case "MANAGEMENT_CONFIRMED" -> ManagementDispatch.Result.MANAGEMENT_CONFIRMED;
      case "NOT_SENT" -> ManagementDispatch.Result.NOT_SENT;
      case "REJECTED" -> ManagementDispatch.Result.REJECTED;
      default -> ManagementDispatch.Result.SUBMISSION_UNKNOWN;
     };
     return new ManagementDispatch.Receipt(r,response.optString("ticket",""));
    
 }
 void onEdited(long chat,long message,long originalDate,long revision,SignalEngine.Signal updated){
  String key=account,token=sessionToken;long epoch=generation;
  if(dispatcher==null||key==null||token==null||revision<armedAt)return;
  try{worker.submit(()->{
   try(ExecutionJournal db=new ExecutionJournal(app)){
    if(epoch!=generation||!SignalEngine.fresh(System.currentTimeMillis(),revision,OrderDraft.TTL_MS))return;
    var source=db.opening(key,chat,message);
    if(source==null||source.received()!=originalDate){Store.log(app,"ÉDITION NON ASSOCIÉE","MT5","Signal original non retrouvé ; aucun ordre.","");return;}
    var entry=db.entry(source.id(),key);
    if(entry.state()!=ExecutionLifecycle.State.OPEN)return;
    var old=db.editBaseline(source.id());
    if(old==null){Store.log(app,"ÉDITION À VÉRIFIER","MT5","Ancienne position sans référence de contenu.","");return;}
    if(revision<=old.revision())return;
    var change=EditedSignal.compare(old.canonical(),updated);
    if(change==null){Store.log(app,"ÉDITION REFUSÉE","MT5","Changement de symbole, sens, type ou entrée ; vérifier manuellement.","");return;}
    if(change.sl()==null&&change.tp()==null)return;
    if(!source.symbol().equals(BrokerSymbols.resolve(boundServer,updated.symbol())))return;
    var proof=reconcile(token,source,entry);
    if(epoch!=generation||proof==null){Store.log(app,"ÉDITION REFUSÉE","MT5","Position non confirmée.","");return;}
    var sl=change.sl()==null?proof.sl():change.sl();var tp=change.tp()==null?proof.tp():change.tp();
    if(sl.signum()<=0||tp.signum()<=0)return;
    var plan=new ManagementPlan.Plan("MODIFY",proof.ticket(),source.symbol(),null,sl,tp,"Protection modifiée explicitement");
    String id=EditedSignal.id(key,chat,message,revision);
    if(!db.claimEdit(source.id(),old,change,revision))return;
    if(!db.recordManagementId(id,key,chat,message,source,plan))return;
    var result=ManagementDispatch.dispatchRevision(db,key,chat,message,revision,plan,proof.volume(),()->epoch==generation&&dispatcher!=null,i->sendManagement(token,source,plan,revision,i));
    Store.log(app,"ÉDITION "+result,"MT5","Modification SL/TP sur ticket identifié ; aucune nouvelle ouverture.","");
    if(result!=ManagementDispatch.Result.MANAGEMENT_CONFIRMED&&result!=ManagementDispatch.Result.DUPLICATE){stop();alert("ÉDITION NON CONFIRMÉE","Protection modifiée dans Telegram mais non confirmée chez le courtier ; vérifier MT5.");}
   }catch(Exception|LinkageError e){stop();alert("ÉDITION INTERROMPUE","Vérifier les protections MT5 ; aucun renvoi automatique.");}
  });}catch(RuntimeException e){stop();alert("ÉDITION INTERROMPUE","File saturée ; vérifier MT5.");}
 }
 void onManagement(long chat,long message,long stamp,ChannelFilter.Decision decision){
  String key=account,token=sessionToken;
  if(dispatcher==null||key==null||token==null||decision.target()<=0||stamp<armedAt)return;
  final long epoch=generation;
  try{worker.submit(()->{
   try(ExecutionJournal db=new ExecutionJournal(app)){
    if(epoch!=generation||!SignalEngine.fresh(System.currentTimeMillis(),stamp,OrderDraft.TTL_MS))return;
    var source=db.opening(key,chat,decision.target());
    if(source==null){main.post(()->Store.log(app,"GESTION REFUSÉE","MT5","Signal original non retrouvé",""));return;}
    var entry=db.entry(source.id(),key);
    var current=dispatcher;
    if(current==null||epoch!=generation)return;
    if(decision.command()!=null&&decision.command().kind()==SignalCommand.Kind.CANCEL){
     cancelPending(db,key,token,epoch,chat,message,stamp,source,entry);
     return;
    }
    if(!current.acceptsOpenings()&&entry.state()!=ExecutionLifecycle.State.OPEN){Store.log(app,"GESTION REFUSÉE","MT5","Ouverture non confirmée avant incident ; vérifier MT5 manuellement.","");return;}
    var proof=reconcile(token,source,entry);
    var fraction=PartialPolicy.fraction(Store.prefs(app).getString("partial_percent",""));
    var plan=ManagementPlan.plan(decision,proof,fraction,proof==null?null:proof.minimum(),proof==null?null:proof.step());
    if(epoch!=generation)return;
    if(!plan.allowed()){main.post(()->Store.log(app,"GESTION REFUSÉE","MT5",plan.reason(),""));return;}
    if(!db.recordManagement(key,chat,message,source,plan))return;
    var result=ManagementDispatch.dispatch(db,key,chat,message,decision.target(),stamp,plan,proof.volume(),()->epoch==generation&&dispatcher!=null,id->sendManagement(token,source,plan,stamp,id));
    if(result==ManagementDispatch.Result.MANAGEMENT_CONFIRMED&&plan.action().equals("CLOSE"))db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_CLOSED,entry.brokerTicket());
    if(result==ManagementDispatch.Result.SUBMISSION_UNKNOWN){stop();alert("GESTION INCERTAINE","Modification ou clôture non confirmée ; vérifier MT5 immédiatement.");}
    main.post(()->Store.log(app,"GESTION "+result,"MT5",plan.action()+" — résultat de réconciliation",""));
   }catch(Exception|LinkageError e){stop();Store.log(app,"ARRÊT MT5","MT5","Erreur de gestion ; vérifier le terminal.","");}
  });}catch(RuntimeException e){stop();Store.log(app,"ARRÊT MT5","MT5","File de gestion saturée.","");}
 }
 /** Reconcile persisted pending orders without sending, replacing, or cancelling any order. */
 private void cancelPending(ExecutionJournal db,String key,String token,long epoch,long chat,long message,long stamp,ExecutionJournal.OpeningContext source,ExecutionLifecycle.Entry entry)throws Exception{
  if(entry.state()!=ExecutionLifecycle.State.PENDING&&entry.state()!=ExecutionLifecycle.State.ACKNOWLEDGED){Store.log(app,"ANNULATION REFUSÉE","MT5","Ordre en attente non identifié ; aucune clôture de position.","");return;}
  var baseline=db.editBaseline(source.id());
  var spec=PendingJournalPolicy.expected(baseline==null?null:baseline.canonical(),entry.volume());
  if(spec==null||!source.side().equals(spec.side())){Store.log(app,"ANNULATION REFUSÉE","MT5","Signal différé d'origine indisponible.","");return;}
  long ticket=Long.parseLong(entry.brokerTicket());
  var plan=new ManagementPlan.Plan("CANCEL",ticket,source.symbol(),null,null,null,"Annulation explicite du signal lié");
  if(!db.recordManagement(key,chat,message,source,plan))return;
  var result=ManagementDispatch.dispatch(db,key,chat,message,source.message(),stamp,plan,entry.volume(),()->epoch==generation&&dispatcher!=null,id->{
   JSONObject request=new JSONObject().put("action","CANCEL").put("source_id",id).put("symbol",source.symbol()).put("side",source.side()).put("kind",spec.kind()).put("ticket",ticket).put("entry",spec.entry()).put("volume",spec.volume()).put("timestamp",stamp).put("original_timestamp",source.received());
   JSONObject r=new JSONObject((String)bridge().getMethod("cancelPendingExecution",String.class,String.class,String.class).invoke(null,token,source.id(),request.toString()));
   var state=switch(r.optString("state")){
    case "MANAGEMENT_CONFIRMED" -> ManagementDispatch.Result.MANAGEMENT_CONFIRMED;
    case "NOT_SENT" -> ManagementDispatch.Result.NOT_SENT;
    case "REJECTED" -> ManagementDispatch.Result.REJECTED;
    default -> ManagementDispatch.Result.SUBMISSION_UNKNOWN;
   };
   return new ManagementDispatch.Receipt(state,r.optString("ticket",""));
  });
  if(result==ManagementDispatch.Result.MANAGEMENT_CONFIRMED){
   db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_CANCEL,entry.brokerTicket());
   Store.log(app,"ANNULATION CONFIRMÉE","MT5","Ordre "+ticket+" annulé, preuve historique concordante.","");
  }else if(result==ManagementDispatch.Result.SUBMISSION_UNKNOWN){
   stop();alert("ANNULATION INCERTAINE","L'ordre peut être toujours actif ou exécuté. Vérifier MT5 ; aucun renvoi.");
  }else Store.log(app,"ANNULATION "+result,"MT5","Aucune clôture de position déduite.","");
 }
 private boolean auditPendingOrders(ExecutionJournal db,String key,String token,long epoch)throws Exception{
  var rows=db.pendingContexts(key);
  if(rows.size()>5)return false;
  boolean safe=true;
  for(var source:rows){
   if(epoch!=generation)return false;
   var entry=db.entry(source.id(),key);
   var baseline=db.editBaseline(source.id());
   var expected=PendingJournalPolicy.expected(baseline==null?null:baseline.canonical(),entry.volume());
   if(expected==null||!source.side().equals(expected.side())){safe=false;continue;}
   long ticket=Long.parseLong(entry.brokerTicket());
   JSONObject proof=new JSONObject((String)bridge().getMethod("reconcilePending",String.class,String.class,String.class,String.class,String.class,long.class,double.class,double.class,double.class,double.class)
     .invoke(null,token,source.id(),source.symbol(),source.side(),expected.kind(),ticket,expected.entry().doubleValue(),expected.volume().doubleValue(),expected.sl().doubleValue(),expected.tp().doubleValue()));
   if(epoch!=generation)return false;
   String observation=proof.optString("state");
   if("PENDING_PROTECTED".equals(observation)&&proof.optLong("ticket")==ticket&&entry.state()!=ExecutionLifecycle.State.FILLED_UNRECONCILED){
    var event=PendingJournalPolicy.transition(entry,ticket,observation);
    if(event!=null)db.advance(entry.id(),key,event,entry.brokerTicket());
    continue;
   }
   JSONObject terminal=new JSONObject((String)bridge().getMethod("reconcilePendingTerminal",String.class,String.class,String.class,String.class,String.class,long.class,double.class,double.class,double.class,double.class,long.class)
     .invoke(null,token,source.id(),source.symbol(),source.side(),expected.kind(),ticket,expected.entry().doubleValue(),expected.volume().doubleValue(),expected.sl().doubleValue(),expected.tp().doubleValue(),source.received()));
   if(epoch!=generation)return false;
   observation=terminal.optString("state");
   if("FILLED_POSITION_CONFIRMED".equals(observation)||"FILLED_DISTINCT_HISTORY_ID_CONFIRMED".equals(observation)){
    JSONObject position=terminal.optJSONObject("position");
    if(terminal.optLong("position_id")<=0||("FILLED_POSITION_CONFIRMED".equals(observation)&&terminal.optLong("position_id")!=ticket)||("FILLED_DISTINCT_HISTORY_ID_CONFIRMED".equals(observation)&&terminal.optLong("position_id")==ticket)||position==null||position.optLong("ticket")!=ticket||!source.symbol().equals(position.optString("symbol"))||!source.side().equals(position.optString("side"))){safe=false;continue;}
   }
   var event=PendingJournalPolicy.transition(entry,terminal.optLong("ticket"),observation);
   if(event!=null){
    db.advance(entry.id(),key,event,entry.brokerTicket());
    Store.log(app,"ORDRE DIFFÉRÉ — "+observation,"MT5","Ticket "+ticket+" ; preuve historique.","");
    if(event==ExecutionLifecycle.Evidence.BROKER_FILLED_HISTORY)safe=false;
    if(event==ExecutionLifecycle.Evidence.BROKER_OPEN)Store.log(app,"POSITION ISSUE D’UN ORDRE DIFFÉRÉ","MT5","Ticket "+ticket+" confirmé par historique et position protégée.","");
   }else safe=false;
  }
  return safe;
 }
 private final java.util.concurrent.atomic.AtomicBoolean auditPending=new java.util.concurrent.atomic.AtomicBoolean();
 void auditPositions(){
  var d=dispatcher;String key=account,token=sessionToken;long epoch=generation;
  if(d==null||key==null||token==null||worker.getActiveCount()!=0||!worker.getQueue().isEmpty()||!auditPending.compareAndSet(false,true))return;
  try{worker.execute(()->{
   try(ExecutionJournal db=new ExecutionJournal(app)){
    if(!auditPendingOrders(db,key,token,epoch)&&epoch==generation&&dispatcher==d){d.stop();state="OUVERTURES BLOQUÉES — ORDRE DIFFÉRÉ NON RÉCONCILIÉ";alert("ORDRE DIFFÉRÉ NON RÉCONCILIÉ","Vérifier le ticket dans MT5. Aucun renvoi automatique.");return;}
    var rows=db.openContexts(key);
    if(rows.size()>5){if(epoch==generation&&dispatcher==d){d.stop();state="OUVERTURES BLOQUÉES — AUDIT INCOMPLET";alert("AUDIT INCOMPLET","Plus de cinq positions journalisées ; vérifier MT5.");}return;}
    for(var source:rows){
     if(epoch!=generation||dispatcher!=d||!worker.getQueue().isEmpty())return;
     var proof=reconcile(token,source,db.entry(source.id(),key));
     if(epoch!=generation||dispatcher!=d)return;
     if(proof==null){
      var entry=db.entry(source.id(),key);
      if(confirmedClosed(token,source,entry)&&epoch==generation&&dispatcher==d){
       db.advance(entry.id(),key,ExecutionLifecycle.Evidence.BROKER_CLOSED,entry.brokerTicket());
       Store.log(app,"CLÔTURE CONFIRMÉE PAR HISTORIQUE","MT5","Ticket "+entry.brokerTicket()+" — position absente et volumes d’ouverture/clôture concordants.","");
      }else if(epoch==generation&&dispatcher==d){
       d.stop();state="OUVERTURES BLOQUÉES — AUDIT NON CONCLUANT";
       alert("AUDIT NON CONCLUANT","Position non confirmée et historique insuffisant. Aucun renvoi ; vérifier MT5.");
       return;
      }
      continue;
     }
     if(proof.sl().signum()<=0||proof.tp().signum()<=0){
      d.stop();state="OUVERTURES BLOQUÉES — PROTECTION ABSENTE";
      alert("PROTECTION ABSENTE","Position RIKO identifiée sans SL ou TP ; vérifier MT5.");
      return;
     }
    }
   }catch(Exception|LinkageError e){if(epoch==generation&&dispatcher==d){d.stop();state="OUVERTURES BLOQUÉES — AUDIT INDISPONIBLE";alert("AUDIT INDISPONIBLE","Lecture courtier non concluante ; aucune nouvelle ouverture.");}}
   finally{auditPending.set(false);}
  });}catch(RuntimeException e){auditPending.set(false);}
 }
 private void alert(String title,String message){
  Store.log(app,title,"MT5",message,"");
  main.post(()->{
   try{
    android.app.NotificationManager nm=app.getSystemService(android.app.NotificationManager.class);
    String channel="riko_execution_alerts";
    nm.createNotificationChannel(new android.app.NotificationChannel(channel,"RIKO — anomalies de copie",android.app.NotificationManager.IMPORTANCE_HIGH));
    android.content.Intent intent=new android.content.Intent(app,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
    android.app.PendingIntent open=android.app.PendingIntent.getActivity(app,703,intent,android.app.PendingIntent.FLAG_IMMUTABLE|android.app.PendingIntent.FLAG_UPDATE_CURRENT);
    nm.notify(703,new android.app.Notification.Builder(app,channel).setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(title).setContentText(message).setStyle(new android.app.Notification.BigTextStyle().bigText(message)).setContentIntent(open).setAutoCancel(true).build());
   }catch(RuntimeException ignored){}
  });
 }
 synchronized void stop(){
  boolean pendingMayRemain=pendingGTCEnabled;
  generation++;starting=false;armedAt=0;state="ARRÊTÉ — vérifier positions et ordres en attente dans MT5";worker.getQueue().clear();var d=dispatcher;dispatcher=null;account=null;sessionToken=null;boundServer=null;boundMaxDeviation=null;pendingGTCEnabled=false;if(d!=null)d.stop();
  try{bridge().getMethod("stopExecution").invoke(null);}catch(Exception|LinkageError ignored){}
  if(pendingMayRemain)alert("STOP — ORDRES GTC POSSIBLEMENT ACTIFS","Nouveaux envois arrêtés. Les ordres différés déjà transmis peuvent toujours se déclencher. Contrôler et annuler si nécessaire dans MT5.");
 }
}
