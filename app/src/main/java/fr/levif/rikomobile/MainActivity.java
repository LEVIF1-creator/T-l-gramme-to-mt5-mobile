package fr.levif.rikomobile;
import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public final class MainActivity extends Activity {
 LinearLayout root; TextView status,journal; EditText sources,symbols,lot,limit,test; Button toggle;
 final BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){refresh();}};
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(20),dp(20),dp(32));scroll.addView(root);setContentView(scroll);
  text("RIKO / MOBILE BRIDGE",24);text("0.4.0-alpha • SIMULATION UNIQUEMENT",14);status=text("",16);
  toggle=button("START",()->{if(Store.active(this)){Store.prefs(this).edit().putBoolean("active",false).commit();refresh();return;}if(save()&&notificationAccess()){if(!Store.prefs(this).edit().putBoolean("active",true).commit())toast("Écriture impossible");refresh();}else toast("Configuration et autorisation requises");});
  button("Autoriser l’accès aux notifications",()->startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
  button("Autoriser les alertes RIKO",()->requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},1));
  text("01 / CONFIGURATION",19);
  sources=edit("Noms exacts des conversations autorisées (1 par ligne)",Store.prefs(this).getString("sources",""),true);
  symbols=edit("Symboles exacts MT5, séparés par des virgules",Store.prefs(this).getString("symbols",""),false);
  lot=edit("Volume en lots (simulation)",Store.prefs(this).getString("lot",""),false);
  limit=edit("Limite de signaux par jour",String.valueOf(Store.prefs(this).getInt("limit",5)),false);
  button("Enregistrer",()->{if(save())toast("Configuration enregistrée");});
  text("02 / BANC D'ESSAI",19);text("Simulation sans envoi d’ordre. Exemple fictif.",14);
  test=edit("Coller un signal de test","BUY EURUSD @ 1.1000\nSL: 1.0950\nTP: 1.1100",true);
  button("Interpréter le signal",()->{if(!save())return;var r=SignalEngine.parse(test.getText().toString(),Store.symbols(this));new AlertDialog.Builder(this).setTitle(r.ok()?"Simulation valide":"Signal refusé").setMessage(r.ok()?r.signal().ticket(SignalEngine.lot(lot.getText().toString())):r.reason()).setPositiveButton("OK",null).show();});
  text("03 / JOURNAL LOCAL",19);journal=text("",14);button("Actualiser",this::refresh);
  button("Ouvrir MT5 (aucun ordre envoyé)",()->{Intent i=getPackageManager().getLaunchIntentForPackage("net.metaquotes.metatrader5");if(i==null)toast("MT5 introuvable");else startActivity(i);});
  text("Aucune connexion au courtier. Le service utilise les notifications Telegram, non TDLib. Les messages silencieux ou sans horodatage exploitable peuvent être manqués. Le fonctionnement H24 et l’exécution MT5 ne sont pas validés.",13);
  registerReceiver(receiver,new IntentFilter(Store.CHANGE),Context.RECEIVER_NOT_EXPORTED);refresh();
 }
 @Override protected void onResume(){super.onResume();if(status!=null)refresh();}
 @Override protected void onDestroy(){unregisterReceiver(receiver);super.onDestroy();}
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setPadding(0,dp(9),0,dp(9));root.addView(v);return v;}
 EditText edit(String hint,String val,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setContentDescription(hint);e.setText(val);e.setSingleLine(!multi);if(multi)e.setMinLines(2);root.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
 Button button(String name,Runnable r){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(v->r.run());root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
 void toast(String t){Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
 boolean notificationAccess(){String a=Settings.Secure.getString(getContentResolver(),"enabled_notification_listeners");return a!=null&&Arrays.stream(a.split(":")).anyMatch(x->{ComponentName c=ComponentName.unflattenFromString(x);return c!=null&&getPackageName().equals(c.getPackageName())&&TelegramListener.class.getName().equals(c.getClassName());});}
 boolean save(){try{String src=sources.getText().toString().strip(), sy=symbols.getText().toString().strip().toUpperCase(Locale.ROOT);if(src.isBlank()||sy.isBlank())throw new IllegalArgumentException("Sources et instruments obligatoires");for(String x:sy.split(",",-1))if(!x.strip().matches("[A-Z][A-Z0-9._-]{2,19}"))throw new IllegalArgumentException("Instrument invalide");var vol=SignalEngine.lot(lot.getText().toString());int cap=Integer.parseInt(limit.getText().toString().strip());if(cap<1||cap>100)throw new IllegalArgumentException("Limite : 1 à 100");if(!Store.prefs(this).edit().putString("sources",src).putString("symbols",sy).putString("lot",SignalEngine.fmt(vol)).putInt("limit",cap).commit())throw new IllegalStateException("Enregistrement impossible");return true;}catch(Exception e){toast("Configuration invalide : "+e.getMessage());return false;}}
 void refresh(){boolean on=Store.active(this),access=notificationAccess(),connected=Store.prefs(this).getBoolean("listener",false);status.setText("Surveillance : "+(on&&access&&connected?"ACTIVE (simulation)":on?"BLOQUÉE — service non confirmé":"ARRÊTÉE")+"\nAccès notifications : "+(access?"autorisé":"non autorisé")+"\nSignaux simulés aujourd’hui : "+Store.daily(this,java.time.LocalDate.now().toEpochDay()));toggle.setText(on?"STOP — arrêter":"START — démarrer");JSONArray rows=Store.entries(this);StringBuilder b=new StringBuilder();for(int i=0;i<rows.length();i++){JSONObject x=rows.optJSONObject(i);if(x==null)continue;b.append(java.text.DateFormat.getDateTimeInstance().format(new Date(x.optLong("time")))).append(" | ").append(x.optString("state")).append("\n").append(x.optString("source")).append(" — ").append(x.optString("detail")).append("\n");String t=x.optString("ticket");if(!t.isEmpty())b.append(t).append("\n");b.append("────────────────\n");}journal.setText(b.length()==0?"Aucun événement enregistré.":b.toString());}
}
