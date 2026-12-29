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
    if(j.hasUnresolved(key))throw new IllegalStateException("Unresolved account journal");
    String token=(String)bridge().getMethod("startExecution",String.class,String.class,String.class,String.class,String.class,String.class).invoke(null,login,password,server,host,group,policy);
    main.post(()->{
     if(epoch!=generation||!MonitorSession.get(app).active()){stop();return;}
     // The journal is opened per operation to avoid retaining an Activity.
     Journal journal=new Journal(){
      public boolean insertValidated(ExecutionLifecycle.Entry e){try(ExecutionJournal db=new ExecutionJournal(app)){return db.insertValidated(e);}}
      public ExecutionLifecycle.Entry advance(String id,String a,ExecutionLifecycle.Evidence e,String ticket){try(ExecutionJournal db=new ExecutionJournal(app)){return db.advance(id,a,e,ticket);}}
     };
     var d=new ExecutionDispatcher(journal,(reserved,draft)->send(token,reserved,draft));
     account=key;dispatcher=d;d.arm();
    });
   }catch(Exception|LinkageError e){main.post(()->{if(epoch==generation){stop();Store.log(app,"EXÉCUTION REFUSÉE","MT5","Activation impossible ; aucun ordre.","");}});}
  });
 }
 private static Receipt send(String token,ExecutionLifecycle.Entry reserved,OrderDraft draft)throws Exception{
  var s=draft.signal();
  JSONObject p=new JSONObject();
  p.put("action","OPEN");p.put("side",s.side());p.put("kind",s.type());p.put("symbol",s.symbol());p.put("source_id",reserved.id());p.put("volume",draft.volume());p.put("entry",s.entry());p.put("sl",s.sl());p.put("tp",s.tp());p.put("timestamp",draft.receivedAt());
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
     Result result=d.submit(key,chat,message,draft,System.currentTimeMillis());
     if(result==Result.SUBMISSION_UNKNOWN)stop();
     main.post(()->Store.log(app,"EXÉCUTION "+result,"MT5","Journal de transmission ; ACK ne prouve pas l’ouverture",""));
    }catch(RuntimeException e){stop();}
    finally{admission.set(false);}
   });
  }catch(RuntimeException e){admission.set(false);stop();}
 }
 private final java.util.concurrent.atomic.AtomicBoolean admission=new java.util.concurrent.atomic.AtomicBoolean();
 synchronized void stop(){
  generation++;var d=dispatcher;dispatcher=null;account=null;if(d!=null)d.stop();
  try{bridge().getMethod("stopExecution").invoke(null);}catch(Exception|LinkageError ignored){}
 }
}
