package fr.levif.rikomobile;
import android.content.*;
import android.app.NotificationManager;
public final class ContinuityReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context c,Intent i){
  if(i==null||!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()))return;
  if(!MonitorSession.wanted(c))return;
  try{
   if(!c.getSystemService(NotificationManager.class).areNotificationsEnabled())throw new IllegalStateException();
   c.startForegroundService(new Intent(c,MonitorService.class).setAction(MonitorService.RECOVER));
  }catch(RuntimeException e){Store.log(c,"REPRISE NON LANCÉE","Android","Redémarrage refusé par Android ; ouvrir RIKO pour rétablir la surveillance.","");}
 }
}
