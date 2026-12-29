package fr.levif.rikomobile;

import android.app.*;
import android.os.*;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;

public final class TdActivity extends Activity {
 TdGateway gateway; LinearLayout root; TextView status,chatList; EditText appId,hash,phone,code,password,channels; boolean enabled=false,closed=false;
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  Store.prefs(this).edit().putBoolean("active",false).commit();
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);scroll.addView(root);setContentView(scroll);
  text("TELEGRAM / CONNEXION DIRECTE",23);text("Prototype en simulation. Aucun ordre réel. Configure d’abord les instruments et le volume sur l’écran principal. La session ne garantit pas une disponibilité H24.",14);
  status=text("Déconnecté",16);
  if(!TdGateway.packaged()){status.setText("Bibliothèque native absente de cette compilation.");return;}
  gateway=new TdGateway(this,new TdGateway.Events(){
   public void status(String s){ui(()->status.setText(s));}
   public void auth(String s){ui(()->{if(!s.equals("authorizationStateReady"))stopMonitoring();});}
   public void chats(String s){ui(()->chatList.setText(s));}
   public void signal(long chat,long message,long date,String raw){ui(()->{if(!enabled||!gateway.ready())return;String src=Long.toString(chat);if(!Store.sourceAllowed(TdActivity.this,src))return;var r=SignalEngine.parse(raw,Store.symbols(TdActivity.this));if(r.ok()){boolean accepted=Store.accept(TdActivity.this,src,r.signal(),date);status.setText(accepted?"Signal simulé (message "+message+")":"Signal refusé ou déjà traité");}else status.setText("Signal non reconnu : "+r.reason());});}
  });
  appId=edit("API ID",false);hash=edit("API hash",true);
  button("Connecter via TDLib",()->{try{gateway.start(Integer.parseInt(appId.getText().toString().strip()),hash.getText().toString().strip());hash.setText("");}catch(Exception e){status.setText("API ID invalide");}});
  phone=edit("Numéro international (+...)",true);button("Envoyer le numéro",()->{gateway.phone(phone.getText().toString().strip());phone.setText("");});
  code=edit("Code de connexion Telegram",true);button("Valider le code",()->{gateway.code(code.getText().toString().strip());code.setText("");});
  password=edit("Mot de passe Telegram (si demandé)",true);button("Valider le mot de passe",()->{gateway.password(password.getText().toString());password.setText("");});
  text("CONVERSATIONS / LISTE AUTORISÉE",19);button("Actualiser la liste",gateway::listChats);chatList=text("Liste disponible après connexion.",14);channels=edit("Identifiants des groupes/canaux (séparés par espace)",false);
  channels.setText(Store.prefs(this).getString("sources","").replace("\n"," "));
  button("START — surveiller ces identifiants",this::startMonitoring);
  button("STOP — arrêter la surveillance",()->{stopMonitoring();status.setText("Surveillance arrêtée");});
  button("Fermer la connexion",()->{stopMonitoring();gateway.close();});
  button("Révoquer la session Telegram",()->new AlertDialog.Builder(this).setTitle("Déconnexion Telegram").setMessage("Révoquer uniquement la session de RIKO ?").setNegativeButton("Annuler",null).setPositiveButton("Révoquer",(d,w)->{stopMonitoring();gateway.logout();}).show());
 }
 void ui(Runnable r){runOnUiThread(()->{if(!closed)r.run();});}
 TextView text(String s,int size){TextView v=new TextView(this);v.setTextSize(size);v.setText(s);root.addView(v);return v;}
 EditText edit(String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setSaveEnabled(false);e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);root.addView(e);return e;}
 void button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());root.addView(b);}
 void startMonitoring(){try{if(!gateway.ready())throw new IllegalStateException("Telegram non connecté");if(Store.symbols(this).isEmpty())throw new IllegalStateException("Instruments non configurés");SignalEngine.lot(Store.prefs(this).getString("lot",""));Set<Long> ids=new HashSet<>();for(String x:channels.getText().toString().strip().split("[,\\s]+")){long id=Long.parseLong(x);if(id>=0)throw new IllegalArgumentException("Identifiant de groupe/canal négatif attendu");ids.add(id);}if(ids.isEmpty()||ids.size()>50)throw new IllegalArgumentException("1 à 50 canaux");StringJoiner out=new StringJoiner("\n");for(long id:ids)out.add(Long.toString(id));if(!Store.prefs(this).edit().putString("sources",out.toString()).putBoolean("active",true).commit())throw new IllegalStateException("Stockage indisponible");gateway.allow(ids);enabled=true;status.setText("Surveillance active • simulation uniquement");}catch(Exception e){stopMonitoring();status.setText("Configuration incomplète ou invalide");}}
 void stopMonitoring(){enabled=false;Store.prefs(this).edit().putBoolean("active",false).commit();if(gateway!=null)gateway.allow(Set.of());}
 @Override protected void onDestroy(){closed=true;stopMonitoring();if(gateway!=null)gateway.close();super.onDestroy();}
}
