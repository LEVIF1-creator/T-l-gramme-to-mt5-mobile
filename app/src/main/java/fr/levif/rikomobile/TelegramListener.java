package fr.levif.rikomobile;
import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.*;
import java.util.*;

public final class TelegramListener extends NotificationListenerService {
 static final Set<String> TELEGRAM=Set.of("org.telegram.messenger","org.telegram.messenger.web","org.thunderdog.challegram");
 @Override public void onListenerConnected(){super.onListenerConnected();Store.prefs(this).edit().putBoolean("listener",true).apply();}
 @Override public void onListenerDisconnected(){Store.prefs(this).edit().putBoolean("listener",false).apply();super.onListenerDisconnected();}
 @Override public void onNotificationPosted(StatusBarNotification sbn){
  if(sbn==null||!TELEGRAM.contains(sbn.getPackageName())||!Store.active(this))return;
  Notification n=sbn.getNotification();if(n==null||(n.flags&Notification.FLAG_GROUP_SUMMARY)!=0)return;
  Bundle ex=n.extras;if(ex==null)return;
  CharSequence conversation=ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);if(conversation==null)conversation=ex.getCharSequence(Notification.EXTRA_TITLE);
  String source=conversation==null?"":conversation.toString();if(!Store.sourceAllowed(this,source))return;
  Parcelable[] bundles=ex.getParcelableArray(Notification.EXTRA_MESSAGES);
  List<Notification.MessagingStyle.Message> messages=bundles==null?Collections.emptyList():Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundles);
  if(messages.isEmpty()){Store.log(this,"REFUS",source,"Notification sans horodatage original exploitable","");return;}
  Notification.MessagingStyle.Message m=messages.get(messages.size()-1);
  CharSequence body=m.getText();long stamp=m.getTimestamp();
  SignalEngine.Result r=SignalEngine.parse(body==null?null:body.toString(),Store.symbols(this));
  if(!r.ok()){Store.log(this,"REFUS",source,r.reason(),"");return;}
  if(Store.accept(this,source,r.signal(),stamp))notifyTicket();
 }
 void notifyTicket(){NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("signals","Signaux validés",NotificationManager.IMPORTANCE_DEFAULT));
  if(!nm.areNotificationsEnabled())return;
  PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  try{nm.notify(10,new Notification.Builder(this,"signals").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("RIKO — signal simulé").setContentText("Ouvrir le journal pour vérifier le ticket").setContentIntent(pi).setAutoCancel(true).setVisibility(Notification.VISIBILITY_SECRET).build());}catch(SecurityException ignored){}
 }
}
