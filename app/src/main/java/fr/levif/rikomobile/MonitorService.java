package fr.levif.rikomobile;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

public final class MonitorService extends Service {
 static volatile boolean running=false;
 static volatile String analyticsKey="";
 private final java.util.concurrent.ScheduledExecutorService health=java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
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
 static final String STOP="fr.levif.rikomobile.STOP_MONITOR", CHANNEL="riko_monitor";
 @Override public IBinder onBind(Intent intent){return null;}
 @Override public int onStartCommand(Intent intent,int flags,int startId){
  if(intent!=null&&STOP.equals(intent.getAction())){running=false;MonitorSession.get(this).close();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;}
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
   running=true;
  }catch(RuntimeException e){running=false;MonitorSession.get(this).close();stopSelf();}
  return START_NOT_STICKY;
 }
 @Override public void onDestroy(){running=false;analyticsKey="";health.shutdownNow();getSystemService(NotificationManager.class).cancel(702);MonitorSession.get(this).close();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
