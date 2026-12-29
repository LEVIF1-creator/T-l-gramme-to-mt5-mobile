package fr.levif.rikomobile;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public final class MainActivity extends Activity {
 LinearLayout root; TextView status,journal; EditText symbols,lot,limit,test;
 @Override public void onCreate(Bundle b){super.onCreate(b);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(20),dp(20),dp(20),dp(32));scroll.addView(root);setContentView(scroll);
  text("RIKO / MOBILE BRIDGE",24);text("0.27.0-alpha"+" • TELEGRAM / MT5",14);status=text("",16);
  text("Telegram : simulation automatique • MT5 : lecture seule • Aucun ordre transmis",15);
  text("Connecteurs intégrés : "+(TdGateway.packaged()?"Telegram présent":"Telegram absent")+" / "+(mt5Packaged()?"MT5 présent":"MT5 absent"),14);
  symbols=edit("Symboles Telegram, séparés par des virgules",Store.prefs(this).getString("symbols",""),false);
  text("PUPrime-Live 6 : XAUUSD (Telegram) → XAUUSD.s (MT5). Conserver XAUUSD dans les symboles Telegram.",13);
  lot=edit("Volume en lots (simulation)",Store.prefs(this).getString("lot",""),false);
  limit=edit("Limite de simulations par jour",String.valueOf(Store.prefs(this).getInt("limit",5)),false);
  button("Enregistrer",()->{if(save())toast("Configuration enregistrée");});
  button("Connexion Telegram directe (expérimentale)",()->{if(save())startActivity(new Intent(this,TdActivity.class));});
  button("MT5 — recherche, diagnostic et comptes (lecture seule)",()->startActivity(new Intent(this,Mt5Activity.class)));
  button("STOP RIKO — arrêter la surveillance",()->{MonitorSession.get(this).close();stopService(new Intent(this,MonitorService.class));refresh();});
  text("Exécution MT5 : "+CandidateExecutionSession.capability(),13);
  text("Clôture partielle",19);
  EditText partial=edit("Pourcentage à clôturer (vide = désactivé)",Store.prefs(this).getString("partial_percent",""),false);
  button("Enregistrer la règle de clôture partielle",()->{
   try{
    String value=partial.getText().toString().strip();
    PartialPolicy.fraction(value);
    MonitorSession.get(this).disarm();
    if(!Store.prefs(this).edit().putString("partial_percent",value).commit())throw new IllegalStateException();
    toast(value.isEmpty()?"Clôtures partielles désactivées":"Règle enregistrée ; surveillance à réactiver");refresh();
   }catch(Exception e){toast("Indiquer un pourcentage strictement entre 0 et 100, ou laisser vide.");}
  });
  text("Aucune clôture partielle si le volume minimal ou le pas du courtier ne sont pas connus.",13);
  text("01 / SIGNAL",19);
  test=edit("Coller ou partager le texte d’un signal","",true);
  button("Charger un exemple fictif",()->test.setText("BUY EURUSD @ 1.1000\nSL: 1.0950\nTP: 1.1100"));
  button("Interpréter et vérifier",this::preview);
  text("02 / JOURNAL LOCAL",19);journal=text("",14);button("Actualiser",this::refresh);
  button("Ouvrir MT5 (aucun ordre envoyé)",()->{Intent i=getPackageManager().getLaunchIntentForPackage("net.metaquotes.metatrader5");if(i==null)toast("MT5 introuvable");else startActivity(i);});
  text("La réception automatique via TDLib et le raccordement au courtier restent à valider. Le partage manuel ne prouve ni l’origine ni la fraîcheur d’un signal ; il ne peut jamais déclencher un ordre réel.",13);
  handleShare(getIntent());refresh();
 }
 @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleShare(i);}
 boolean mt5Packaged(){try{Class.forName("fr.levif.mt5bridge.Mt5bridge",false,getClassLoader());return true;}catch(ClassNotFoundException|LinkageError e){return false;}}
 void handleShare(Intent i){if(i!=null&&Intent.ACTION_SEND.equals(i.getAction())&&"text/plain".equals(i.getType())){CharSequence s=i.getCharSequenceExtra(Intent.EXTRA_TEXT);if(s!=null&&s.length()<=3000){test.setText(s);toast("Texte importé — origine non vérifiée");}else toast("Texte absent ou trop long");}}
 @Override protected void onResume(){super.onResume();if(status!=null)refresh();}
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 TextView text(String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setPadding(0,dp(9),0,dp(9));root.addView(v);return v;}
 EditText edit(String hint,String val,boolean multi){EditText e=new EditText(this);e.setHint(hint);e.setContentDescription(hint);e.setText(val);e.setSingleLine(!multi);if(multi)e.setMinLines(4);root.addView(e,new LinearLayout.LayoutParams(-1,-2));return e;}
 Button button(String name,Runnable r){Button b=new Button(this);b.setText(name);b.setAllCaps(false);b.setOnClickListener(v->r.run());root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
 void toast(String t){Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
 boolean save(){try{String sy=symbols.getText().toString().strip().toUpperCase(Locale.ROOT);if(sy.isBlank())throw new IllegalArgumentException("Instruments obligatoires");for(String x:sy.split(",",-1))if(!x.strip().matches("[A-Z][A-Z0-9._-]{2,19}"))throw new IllegalArgumentException("Instrument invalide");var vol=SignalEngine.lot(lot.getText().toString());int cap=Integer.parseInt(limit.getText().toString().strip());if(cap<1||cap>100)throw new IllegalArgumentException("Limite : 1 à 100");var old=Store.prefs(this);if(!sy.equals(old.getString("symbols",""))||!SignalEngine.fmt(vol).equals(old.getString("lot",""))||cap!=old.getInt("limit",5))MonitorSession.get(this).disarm();if(!old.edit().putString("symbols",sy).putString("lot",SignalEngine.fmt(vol)).putInt("limit",cap).commit())throw new IllegalStateException("Enregistrement impossible");return true;}catch(Exception e){toast("Configuration invalide : "+e.getMessage());return false;}}
 void preview(){if(!save())return;var r=SignalEngine.parse(test.getText().toString(),Store.symbols(this));if(!r.ok()){new AlertDialog.Builder(this).setTitle("Signal refusé").setMessage(r.reason()).setPositiveButton("OK",null).show();return;}var v=SignalEngine.lot(lot.getText().toString());new AlertDialog.Builder(this).setTitle("Ticket de simulation").setMessage(r.signal().ticket(v)+"\n\nOrigine et date non vérifiées. Aucun ordre réel.").setNegativeButton("Annuler",null).setPositiveButton("Enregistrer la simulation",(d,w)->{toast(Store.acceptManual(this,r.signal(),v)?"Simulation enregistrée":"Refus : doublon ou limite atteinte");refresh();}).show();}
 void refresh(){status.setText("Mode : "+(MonitorSession.get(this).active()?"SURVEILLANCE / SIMULATION":"MANUEL / SIMULATION")+"\nSignaux simulés aujourd’hui : "+Store.daily(this,java.time.LocalDate.now().toEpochDay()));JSONArray rows=Store.entries(this);StringBuilder b=new StringBuilder();for(int i=0;i<rows.length();i++){JSONObject x=rows.optJSONObject(i);if(x==null)continue;b.append(java.text.DateFormat.getDateTimeInstance().format(new Date(x.optLong("time")))).append(" | ").append(x.optString("state")).append("\n").append(x.optString("source")).append(" — ").append(x.optString("detail")).append("\n");String t=x.optString("ticket");if(!t.isEmpty())b.append(t).append("\n");b.append("────────────────\n");}journal.setText(b.length()==0?"Aucun événement enregistré.":b.toString());}
}
