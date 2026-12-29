package fr.levif.rikomobile;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

public final class MonitorService extends Service {
 static volatile boolean running=false;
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
    .setContentTitle("RIKO — session Telegram").setContentText("Surveillance Telegram — consulter RIKO pour l’état MT5")
    .setOngoing(true).setContentIntent(openAction)
    .addAction(new Notification.Action.Builder(null,"STOP RIKO",stopAction).build()).build();
   if(Build.VERSION.SDK_INT>=34)startForeground(701,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);else startForeground(701,n);
   if(!manager.areNotificationsEnabled())throw new IllegalStateException("Notification STOP indisponible");
   running=true;
  }catch(RuntimeException e){running=false;MonitorSession.get(this).close();stopSelf();}
  return START_NOT_STICKY;
 }
 @Override public void onDestroy(){running=false;MonitorSession.get(this).close();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
