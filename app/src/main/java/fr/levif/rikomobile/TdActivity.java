package fr.levif.rikomobile;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;

public final class TdActivity extends Activity {
 MonitorSession session; LinearLayout root; TextView status,chatList; EditText appId,hash,phone,code,password,channels;
 private static final int VAULT_SAVE=731,VAULT_LOAD=732;
 private android.os.CancellationSignal vaultAuth;
 private CheckBox rememberKeys;
 final Handler main=new Handler(Looper.getMainLooper());
 final Runnable ticker=new Runnable(){public void run(){refresh();main.postDelayed(this,800);}};
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  session=MonitorSession.get(this);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);scroll.addView(root);setContentView(scroll);
  text("TELEGRAM / SURVEILLANCE",23);text("Surveillance des conversations autorisées. La copie réelle nécessite une activation séparée dans MT5. Le service reste indépendant de cet écran tant qu’Android le maintient.",14);
  status=text("Déconnecté",16);
  if(!TdGateway.packaged()){status.setText("Bibliothèque native absente");return;}
  appId=edit("API ID",false);hash=edit("API hash",true);
  rememberKeys=new CheckBox(this);rememberKeys.setText("Mémoriser les clés API sur ce téléphone pour la reprise automatique");rememberKeys.setSaveEnabled(false);root.addView(rememberKeys);
  text("Clés chiffrées localement, sans confirmation du coffre. Aucun SMS ni mot de passe Telegram enregistré.",13);
  if(TelegramLocalKeys.exists(this))try{var k=TelegramLocalKeys.load(this);appId.setText(Integer.toString(k.id()));hash.setText(k.hash());rememberKeys.setChecked(true);}catch(Exception e){notice("Clés mémorisées indisponibles ; ressaisir ou oublier.");}
  button("Oublier les clés API mémorisées",()->new AlertDialog.Builder(this).setTitle("Oublier les clés de reprise ?").setNegativeButton("Annuler",null).setPositiveButton("Oublier",(d,w)->{session.disarm();try{TelegramLocalKeys.clear(this);appId.setText("");hash.setText("");rememberKeys.setChecked(false);notice("Clés effacées ; surveillance arrêtée.");}catch(Exception e){notice("Effacement non confirmé.");}}).show());
  text("Ancien coffre facultatif : reste disponible.",13);
  button("Enregistrer mes clés API dans le coffre",()->vaultRequest(VAULT_SAVE));
  button("Restaurer mes clés API",()->vaultRequest(VAULT_LOAD));
  button("Effacer les clés API enregistrées",()->new AlertDialog.Builder(this).setTitle("Effacer le coffre Telegram ?").setNegativeButton("Annuler",null).setPositiveButton("Effacer",(d,w)->{try{LocalVault.clear(this,LocalVault.TELEGRAM);appId.setText("");hash.setText("");notice("Clés API effacées du coffre");}catch(Exception e){notice("Effacement non confirmé");}}).show());
  button("Connecter via TDLib",this::connect);
  phone=edit("Numéro international (+...)",true);button("Envoyer le numéro",()->{session.gateway.phone(phone.getText().toString().strip());phone.setText("");});
  code=edit("Code de connexion Telegram",true);button("Valider le code",()->{session.gateway.code(code.getText().toString().strip());code.setText("");});
  password=edit("Mot de passe Telegram (si demandé)",true);button("Valider le mot de passe",()->{session.gateway.password(password.getText().toString());password.setText("");});
  text("CONVERSATIONS / LISTE AUTORISÉE",19);button("Actualiser la liste",session.gateway::listChats);chatList=text("Liste disponible après connexion.",14);
  channels=edit("Identifiants des conversations, séparés par espace",false);channels.setText(Store.prefs(this).getString("sources","").replace("\n"," "));
  button("START — surveiller ces conversations",()->{session.arm(channels.getText().toString());refresh();});
  button("STOP — surveillance et copie",()->{session.disarm();session.status="Surveillance arrêtée";refresh();});
  button("Fermer la session et le service",()->{session.close();stopService(new Intent(this,MonitorService.class));refresh();});
  button("Révoquer la session Telegram",()->new AlertDialog.Builder(this).setTitle("Déconnexion Telegram").setMessage("Révoquer uniquement la session de RIKO ?").setNegativeButton("Annuler",null).setPositiveButton("Révoquer",(d,w)->session.logout()).show());
 }
 void notice(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
 void vaultRequest(int code){
  try{
   if(code==VAULT_LOAD&&!LocalVault.exists(this,LocalVault.TELEGRAM)){notice("Aucune clé API enregistrée");return;}
   if(code==VAULT_SAVE){int id=Integer.parseInt(appId.getText().toString().strip());if(id<=0||!hash.getText().toString().strip().matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException();}
   if(vaultAuth!=null)vaultAuth.cancel();
   vaultAuth=new android.os.CancellationSignal();
   LocalVault.authenticate(this,LocalVault.TELEGRAM,code==VAULT_SAVE,vaultAuth,()->finishVault(code),this::notice);
  }catch(Exception e){notice(LocalVault.diagnostic(e)+" — vérifier les clés API et le verrouillage");}
 }
 private void finishVault(int requestCode){
  if(isFinishing()||isDestroyed())return;
  try{
   if(requestCode==VAULT_SAVE){
    int id=Integer.parseInt(appId.getText().toString().strip());String secret=hash.getText().toString().strip();
    if(id<=0||!secret.matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException();
    LocalVault.save(this,LocalVault.TELEGRAM,new org.json.JSONObject().put("id",id).put("hash",secret));notice("Clés API chiffrées sur cet appareil");
   }else{
    var o=LocalVault.load(this,LocalVault.TELEGRAM);int id=o.getInt("id");String secret=o.getString("hash");
    if(id<=0||!secret.matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException();
    appId.setText(Integer.toString(id));hash.setText(secret);notice("Clés restaurées — appuyer sur Connecter");
   }
  }catch(Exception e){notice(LocalVault.diagnostic(e)+" — aucune activation lancée");}
 }
 void connect(){
  if(checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},701);session.status="Autoriser la notification RIKO puis appuyer à nouveau sur Connecter";refresh();return;
  }
  try{
   int id=Integer.parseInt(appId.getText().toString().strip());String secret=hash.getText().toString().strip();
   if(id<=0||!secret.matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException();
   if(rememberKeys.isChecked())TelegramLocalKeys.save(this,new TelegramLocalKeys.Keys(id,secret));else if(TelegramLocalKeys.exists(this))TelegramLocalKeys.clear(this);
   startForegroundService(new Intent(this,MonitorService.class));session.start(id,secret);hash.setText("");
  }catch(Exception e){session.status="API ID / API hash invalide ou démarrage refusé";}
  refresh();
 }
 void refresh(){if(status!=null)status.setText(session.status+"\nService Android : "+(MonitorService.running?"actif":"arrêté")+"\nSurveillance : "+session.display()+"\nMT5 : "+CandidateExecutionSession.get(this).state());if(chatList!=null)chatList.setText(session.chats.isBlank()?"Liste disponible après connexion.":session.chats);}
 @Override protected void onResume(){super.onResume();main.removeCallbacks(ticker);main.post(ticker);}
 @Override protected void onDestroy(){if(vaultAuth!=null)vaultAuth.cancel();super.onDestroy();}
 @Override protected void onPause(){main.removeCallbacks(ticker);super.onPause();}
 TextView text(String s,int size){TextView v=new TextView(this);v.setTextSize(size);v.setText(s);root.addView(v);return v;}
 EditText edit(String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setSaveEnabled(false);e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);root.addView(e);return e;}
 void button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());root.addView(b);}
}
