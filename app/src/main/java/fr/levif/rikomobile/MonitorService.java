package fr.levif.rikomobile;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

public final class MonitorService extends Service {
 static volatile boolean running=false;
 static volatile String analyticsKey="";
 private final java.util.concurrent.ScheduledExecutorService health=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
 private final Handler main=new Handler(Looper.getMainLooper());
 private final Runnable watchdog=new Runnable(){public void run(){if(!running)return;try{
  MonitorSession.get(MonitorService.this).recoverTick();
  NotificationManager nm=getSystemService(NotificationManager.class);
  if(!nm.areNotificationsEnabled()){MonitorSession.get(MonitorService.this).serviceInterrupted();stopSelf();return;}
  nm.notify(701,monitorNotification());
 }catch(RuntimeException e){android.util.Log.w("RIKO","Continuity check failed");}
 main.postDelayed(this,20_000);}};
 private Notification monitorNotification(){
  Intent stop=new Intent(this,MonitorService.class).setAction(STOP);
  Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
  PendingIntent stopAction=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  PendingIntent openAction=PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  String state=MonitorSession.get(this).display()+" / MT5 : "+CandidateExecutionSession.get(this).state();
  return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
   .setContentTitle("RIKO — état de surveillance").setContentText(state)
   .setStyle(new Notification.BigTextStyle().bigText(state+"\nSTOP interrompt les nouveaux envois ; ne clôture pas les positions existantes."))
   .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openAction)
   .addAction(new Notification.Action.Builder(null,"STOP RIKO",stopAction).build()).build();
 }
 private void logPreviousExit(){
  try{
   var records=getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null,0,1);
   if(records.isEmpty())return;
   var e=records.get(0);long stamp=e.getTimestamp();
   var prefs=Store.prefs(this);if(stamp<=prefs.getLong("last_process_exit_reported",0))return;
   String reason=switch(e.getReason()){
    case ApplicationExitInfo.REASON_LOW_MEMORY -> "Pression mémoire";
    case ApplicationExitInfo.REASON_CRASH,ApplicationExitInfo.REASON_CRASH_NATIVE -> "Crash";
    case ApplicationExitInfo.REASON_ANR -> "Application non réactive";
    case ApplicationExitInfo.REASON_USER_REQUESTED -> "Arrêt demandé via Android";
    case ApplicationExitInfo.REASON_USER_STOPPED -> "Utilisateur Android arrêté";
    case ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "Mise à jour";
    default -> "Code Android "+e.getReason();
   };
   Store.log(this,"ARRÊT PRÉCÉDENT","Android",reason+" ; "+new java.util.Date(stamp),"");
   prefs.edit().putLong("last_process_exit_reported",stamp).commit();
  }catch(RuntimeException ignored){}
 }
 @Override public void onCreate(){super.onCreate();health.scheduleWithFixedDelay(this::checkAnalytics,30,120,java.util.concurrent.TimeUnit.SECONDS);}
 private void checkAnalytics(){
  if(!running)return;
  CandidateExecutionSession.get(this).auditPositions();
  if(analyticsKey.isEmpty())return;
  String message;
  try(ExecutionJournal db=new ExecutionJournal(getApplicationContext())){
   org.json.JSONObject refs=new org.json.JSONObject();refs.put("schema","RIKO_OPENING_REFERENCES_V1");refs.put("rows",db.confirmedOpeningReferences());
   org.json.JSONObject report=LocalAnalytics.report(analyticsKey,refs);
   message="Analyse locale : "+report.optString("status","UNKNOWN")+" / collecte : "+report.optString("collector","UNKNOWN");
  }catch(Exception e){message="Attention : passerelle analytique indisponible";}
  if(!running)return;
  try{NotificationManager manager=getSystemService(NotificationManager.class);manager.createNotificationChannel(new NotificationChannel("riko_health","RIKO — état analytique",NotificationManager.IMPORTANCE_LOW));manager.notify(702,new Notification.Builder(this,"riko_health").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("RIKO — contrôle local").setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message)).build());}catch(RuntimeException ignored){}
 }
 static final String STOP="fr.levif.rikomobile.STOP_MONITOR", RECOVER="fr.levif.rikomobile.RECOVER_MONITOR", CHANNEL="riko_monitor";
 @Override public IBinder onBind(Intent intent){return null;}
 @Override public int onStartCommand(Intent intent,int flags,int startId){
  if(intent!=null&&STOP.equals(intent.getAction())){running=false;MonitorSession.get(this).close();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;}
  if((intent==null||RECOVER.equals(intent.getAction()))&&!MonitorSession.wanted(this)){stopSelf();return START_NOT_STICKY;}
  try{
   NotificationManager manager=getSystemService(NotificationManager.class);
   manager.createNotificationChannel(new NotificationChannel(CHANNEL,"RIKO — surveillance Telegram",NotificationManager.IMPORTANCE_LOW));
   Intent stop=new Intent(this,MonitorService.class).setAction(STOP);
   Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
   PendingIntent stopAction=PendingIntent.getService(this,1,stop,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   PendingIntent openAction=PendingIntent.getActivity(this,2,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
   Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
    .setContentTitle("RIKO — session Telegram").setContentText("STOP : arrête les envois, pas les positions ni les ordres existants").setStyle(new Notification.BigTextStyle().bigText("Surveillance Telegram. STOP interrompt les nouveaux envois. Vérifier dans MT5 les positions et ordres GTC déjà transmis."))
    .setOngoing(true).setContentIntent(openAction)
    .addAction(new Notification.Action.Builder(null,"STOP RIKO",stopAction).build()).build();
   if(Build.VERSION.SDK_INT>=34)startForeground(701,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);else startForeground(701,n);
   if(!manager.areNotificationsEnabled())throw new IllegalStateException("Notification STOP indisponible");
   running=true;logPreviousExit();main.removeCallbacks(watchdog);main.postDelayed(watchdog,2_000);
   if(intent==null||RECOVER.equals(intent.getAction()))Store.log(this,"SERVICE RELANCÉ","Android","Surveillance en reprise ; ordres réels non réarmés automatiquement.","");
  }catch(RuntimeException e){running=false;MonitorSession.get(this).serviceInterrupted();try{Store.log(this,"SERVICE INTERROMPU","Android","Démarrage ou notification refusée ; vérifier les autorisations.","");}catch(RuntimeException ignored){}stopSelf();return START_NOT_STICKY;}
  return START_STICKY;
 }
 @Override public void onDestroy(){running=false;main.removeCallbacks(watchdog);analyticsKey="";health.shutdownNow();getSystemService(NotificationManager.class).cancel(702);MonitorSession.get(this).serviceInterrupted();try{Store.log(this,"SERVICE ARRÊTÉ","Android",MonitorSession.wanted(this)?"Interruption ; reprise demandée":"Arrêt explicite ; pas de reprise","");}catch(RuntimeException ignored){}stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
