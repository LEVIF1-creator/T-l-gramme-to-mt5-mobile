package fr.levif.rikomobile;

import android.app.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.concurrent.*;
import java.lang.reflect.*;

public final class Mt5Activity extends Activity {
 LinearLayout root; TextView status,result; EditText login,password,server,host; RadioGroup profile; Button refresh;
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 boolean closed=false; int generation=0;
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);scroll.addView(root);setContentView(scroll);
  text("MT5 / COMPTES",24);text("Connexion expérimentale en lecture seule. Utiliser uniquement le mot de passe investisseur. Aucun ordre possible dans cette version.",15);
  profile=new RadioGroup(this);RadioButton demo=new RadioButton(this);demo.setText("DÉMO — lecture seule");demo.setId(View.generateViewId());profile.addView(demo);RadioButton real=new RadioButton(this);real.setText("RÉEL — lecture seule");real.setId(View.generateViewId());profile.addView(real);profile.check(demo.getId());root.addView(profile);
  login=edit("Numéro du compte MT5",false);password=edit("Mot de passe INVESTISSEUR",true);server=edit("Nom exact du serveur MT5",false);host=edit("Point d'accès TLS confirmé par le courtier (hôte:port)",false);
  status=text("Déconnecté",16);result=text("",15);
  refresh=new Button(this);refresh.setText("Lire le compte et les positions");root.addView(refresh);refresh.setOnClickListener(v->snapshot(profile.getCheckedRadioButtonId()==demo.getId()?"DEMO":"REAL_READ_ONLY"));
  Button clear=new Button(this);clear.setText("Effacer / changer de compte");root.addView(clear);clear.setOnClickListener(v->clear());
  profile.setOnCheckedChangeListener((g,id)->clear());
  text("Les comptes ne sont jamais mélangés : changement de profil = effacement du formulaire et du résultat. Identifiants non enregistrés. La nature démo du compte n’est pas encore vérifiée par le courtier.",13);
 }
 TextView text(String s,int size){TextView v=new TextView(this);v.setTextSize(size);v.setText(s);root.addView(v);return v;}
 EditText edit(String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);root.addView(e);return e;}
 void clear(){generation++;login.setText("");password.setText("");server.setText("");host.setText("");result.setText("");status.setText("Déconnecté");refresh.setEnabled(true);}
 void snapshot(String mode){String l=login.getText().toString().strip(),p=password.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();if(l.isEmpty()||p.isEmpty()||s.isEmpty()||h.isEmpty()){status.setText("Tous les champs sont requis");return;}
  final int attempt=++generation;password.setText("");result.setText("");refresh.setEnabled(false);status.setText("Vérification du serveur et lecture...");
  worker.submit(()->{try{
   Class<?> bridge=Class.forName("fr.levif.mt5bridge.Mt5bridge");Method method=bridge.getMethod("snapshot",String.class,String.class,String.class,String.class,String.class);
   String raw=(String)method.invoke(null,l,p,s,h,mode);JSONObject o=new JSONObject(raw);if(!o.optBoolean("read_only")||!mode.equals(o.optString("profile")))throw new IllegalStateException();
   JSONArray positions=o.optJSONArray("positions"),orders=o.optJSONArray("orders");
   StringBuilder b=new StringBuilder("Profil : "+mode+"\nType de compte non attesté par le courtier\nSolde : "+o.optDouble("balance")+" "+o.optString("currency")+"\nÉquité : "+o.optDouble("equity")+" "+o.optString("currency")+"\nPositions : "+(positions==null?0:positions.length())+"\nOrdres en attente : "+(orders==null?0:orders.length())+"\n");
   if(positions!=null)for(int i=0;i<positions.length();i++){JSONObject x=positions.optJSONObject(i);if(x==null)continue;b.append("\n#").append(x.optLong("Ticket")).append(" | ").append(x.optString("Symbol")).append(" | ").append(x.optInt("Type")==0?"BUY":"SELL").append(" | ").append(x.optDouble("Volume")).append(" lots\nP/L : ").append(x.optDouble("Profit")).append("\n");}
   finishAttempt(attempt,"Compte lu — aucun ordre envoyé",b.toString());
  }catch(ClassNotFoundException|LinkageError e){finishAttempt(attempt,"Connecteur natif absent de cet APK","");}
   catch(Exception e){finishAttempt(attempt,"Connexion refusée ou lecture impossible. Vérifier le point d’accès TLS auprès du courtier.","");}});
 }
 void finishAttempt(int n,String s,String r){runOnUiThread(()->{if(!closed&&n==generation){status.setText(s);result.setText(r);refresh.setEnabled(true);}});}
 @Override protected void onDestroy(){closed=true;generation++;worker.shutdownNow();super.onDestroy();}
}
