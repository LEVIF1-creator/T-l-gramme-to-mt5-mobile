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
 LinearLayout root; TextView status,result,qualificationResult; EditText login,password,server,host; RadioGroup profile; Button refresh,preflight,discover,probe,qualification; EditText spread,deviation;
 private static final int VAULT_SAVE=741,VAULT_LOAD=742;
 private android.os.CancellationSignal vaultAuth;
 private int realProfileId;
 private EditText trading,total,points,dailyLoss,dailyCurrency,riskPercent,riskCurrency,riskConversion,riskCost;
 private RadioGroup executionMode,fillingMode;
 private CheckBox rememberProfilePasswords,pending;
 private int marketId,instantId,iocId,fokId;
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 boolean closed=false; int generation=0;
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);scroll.addView(root);setContentView(scroll);
  text("MT5 / COMPTES",24);text("Lecture du compte et activation distincte du copieur réel. Transport expérimental.",15);
  profile=new RadioGroup(this);RadioButton demo=new RadioButton(this);demo.setText("DÉMO — lecture seule");demo.setId(View.generateViewId());profile.addView(demo);RadioButton real=new RadioButton(this);real.setText("RÉEL — lecture seule");real.setId(View.generateViewId());profile.addView(real);profile.check(real.getId());root.addView(profile);
  login=edit("Numéro du compte MT5",false);password=edit("Mot de passe INVESTISSEUR",true);server=edit("Nom exact du serveur MT5",false);host=edit("Point d'accès TLS confirmé par le courtier (hôte:port)",false);
  status=text("Déconnecté",16);result=text("",15);result.setTextIsSelectable(true);
  discover=new Button(this);discover.setText("Rechercher le serveur MT5 officiel");root.addView(discover);discover.setOnClickListener(v->diagnostic(true));
  probe=new Button(this);probe.setText("Tester la connexion sur ce téléphone (sans mot de passe)");root.addView(probe);probe.setOnClickListener(v->diagnostic(false));
  text("L’annuaire fournit des candidats, pas une autorisation de connexion. Ne saisir un point d’accès qu’après confirmation par le courtier.",13);
  refresh=new Button(this);refresh.setText("Lire le compte et les positions");root.addView(refresh);refresh.setOnClickListener(v->snapshot(profile.getCheckedRadioButtonId()==demo.getId()?"DEMO":"REAL_READ_ONLY"));
  text("Qualification du connecteur (aucune transaction)",18);
  EditText qualificationSymbol=edit("Instrument Telegram ou exact MT5, ex. XAUUSD",false);
  qualificationSymbol.setText("XAUUSD");
  qualification=new Button(this);qualification.setText("Vérifier les données du courtier");root.addView(qualification);
  qualification.setOnClickListener(v->qualify(profile.getCheckedRadioButtonId()==demo.getId()?"DEMO":"REAL_READ_ONLY",qualificationSymbol.getText().toString().strip()));
  qualificationResult=text("Aucun diagnostic lancé.",15);qualificationResult.setTextIsSelectable(true);
  text("Contrôle du dernier signal Telegram (lecture seule, aucun ordre)",18);
  spread=edit("Spread maximal en unité de prix",false);deviation=edit("Écart maximal au signal en unité de prix",false);
  preflight=new Button(this);preflight.setText("Vérifier le signal avec une cotation MT5");root.addView(preflight);
  preflight.setOnClickListener(v->quoteCheck(profile.getCheckedRadioButtonId()==demo.getId()?"DEMO":"REAL_READ_ONLY"));
  text("Contrôle automatique : chaque nouveau signal accepté est comparé aux cotations du compte sélectionné. Ne passe aucun ordre. Mot de passe investisseur en mémoire uniquement jusqu’à STOP.",14);
  Button arm=new Button(this);arm.setText("Activer contrôle automatique MT5 (lecture seule)");root.addView(arm);
  arm.setOnClickListener(v->{
   try{
    String l=login.getText().toString().strip(),p=password.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();
    var sp=new java.math.BigDecimal(spread.getText().toString().replace(',','.'));var dv=new java.math.BigDecimal(deviation.getText().toString().replace(',','.'));
    String mode=profile.getCheckedRadioButtonId()==demo.getId()?"DEMO":"REAL_READ_ONLY";
    if(!ShadowSession.get(this).arm(l,p,s,h,mode,sp,dv))throw new IllegalArgumentException();
    password.setText("");status.setText("Contrôle automatique armé — aucun ordre. Voir journal au prochain signal.");
   }catch(Exception e){ShadowSession.get(this).stop();status.setText("Activation refusée : vérifier surveillance, compte et tolérances.");}
  });
  Button stop=new Button(this);stop.setText("STOP contrôle automatique MT5");root.addView(stop);stop.setOnClickListener(v->{ShadowSession.get(this).stop();status.setText("Contrôle automatique arrêté.");});
  realProfileId=real.getId();addRealActivation(realProfileId);
  Button clear=new Button(this);clear.setText("Effacer / changer de compte");root.addView(clear);clear.setOnClickListener(v->clear());
  profile.setOnCheckedChangeListener((g,id)->{clear();if(id==realProfileId)restoreLocalProfile();});
  restoreLocalProfile();
  text("Les profils sont séparés. Le coffre facultatif ne conserve que le profil réel, chiffré sur cet appareil. Aucune activation automatique. Le changement de profil efface le formulaire mais pas le coffre.",13);
 }
 void addRealActivation(int realId){
  text("COPIE AUTOMATIQUE — COMPTE RÉEL",21);
  text("Utiliser le mot de passe de trading (pas investisseur). Aucun ordre de test ; seuls les nouveaux messages complets de la conversation autorisée déclenchent une tentative. BUY/SELL marché par défaut. LIMIT/STOP uniquement avec autorisation distincte. Une position ou un ordre existant sur le même instrument bloque une nouvelle ouverture. Le transport direct n'est pas certifié par le courtier.",14);
  trading=edit("Mot de passe TRADING réel",true);
  total=edit("Volume total maximal du compte en lots",false);
  points=edit("Déviation maximale en points MT5",false);
  dailyLoss=edit("Seuil journalier de pertes réalisées (facultatif)",false);
  dailyCurrency=edit("Devise du compte (ex. EUR, USD)",false);
  text("Frein facultatif : bloque les nouvelles ouvertures si les deals négatifs du jour UTC atteignent ce seuil. Les gains ne compensent pas ces pertes. Les positions existantes ne sont pas fermées automatiquement ; ce seuil ne garantit pas la perte maximale.",13);
  riskPercent=edit("Risque estimé maximal par ordre (% du capital, vide = désactivé)",false);
  riskCurrency=edit("Devise du compte pour le risque",false);
  riskConversion=edit("Unités de devise du compte par USD (1 si USD)",false);
  riskCost=edit("Provision de frais en devise du compte par lot (0 explicite si aucun)",false);
  text("Frein facultatif XAUUSD.s MARKET uniquement : estimation de perte au SL, marge de déviation et frais déclarés, rapportés au capital courant. Taux de conversion fourni par toi, non actualisé par RIKO. Aucun ajustement du lot. Les gaps et frais réels peuvent dépasser l’estimation. Pas de plafond global des positions.",13);
  RadioGroup mode=new RadioGroup(this);
  RadioButton market=new RadioButton(this);market.setId(View.generateViewId());market.setText("Exécution MARKET");
  RadioButton instant=new RadioButton(this);instant.setId(View.generateViewId());instant.setText("Exécution INSTANT");
  mode.addView(market);mode.addView(instant);root.addView(mode);executionMode=mode;marketId=market.getId();instantId=instant.getId();
  RadioGroup fill=new RadioGroup(this);
  RadioButton ioc=new RadioButton(this);ioc.setId(View.generateViewId());ioc.setText("Remplissage IOC");
  RadioButton fok=new RadioButton(this);fok.setId(View.generateViewId());fok.setText("Remplissage FOK");
  fill.addView(ioc);fill.addView(fok);root.addView(fill);fillingMode=fill;iocId=ioc.getId();fokId=fok.getId();
  pending=new CheckBox(this);pending.setText("Autoriser aussi LIMIT/STOP — ordres GTC");pending.setChecked(false);pending.setSaveEnabled(false);root.addView(pending);
  text("Option facultative à confirmer à chaque activation. Ces ordres utilisent RETURN/GTC : ils peuvent rester actifs chez le courtier et se déclencher après STOP, fermeture de RIKO ou perte de connexion. STOP interrompt les nouveaux envois ; il ne supprime pas les ordres déjà placés. Pour les annuler, utiliser MT5 ou une instruction CANCEL explicitement liée tant que la copie est active.",13);
  text("PARAMÈTRES ENREGISTRÉS SUR LE TÉLÉPHONE",18);
  text("Enregistrer une fois pour retrouver automatiquement les champs à chaque ouverture de cet écran. Aucune connexion ni transaction déclenchée par la restauration.",13);
  rememberProfilePasswords=new CheckBox(this);rememberProfilePasswords.setText("Mémoriser aussi les mots de passe (chiffrés, téléphone déverrouillé)");rememberProfilePasswords.setSaveEnabled(false);rememberProfilePasswords.setEnabled(LocalProfileStore.canRemember(this));root.addView(rememberProfilePasswords);
  text("Option Android 15+ avec verrouillage sécurisé. Aucun coffre à ouvrir ; une personne utilisant ton téléphone déverrouillé peut accéder à l’application. Décocher puis enregistrer supprime les mots de passe mémorisés.",13);
  Button saveLocal=new Button(this);saveLocal.setText("ENREGISTRER MES PARAMÈTRES");root.addView(saveLocal);saveLocal.setOnClickListener(v->saveLocalProfile());
  Button forgetLocal=new Button(this);forgetLocal.setText("Oublier les paramètres enregistrés");root.addView(forgetLocal);forgetLocal.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Effacer le profil mémorisé ?").setNegativeButton("Annuler",null).setPositiveButton("Effacer",(d,w)->{
   try{LocalProfileStore.clear(this);clear();notice("Profil mémorisé effacé ; session arrêtée.");}catch(Exception e){notice("Effacement non confirmé.");}
  }).show());
  text("Ancien coffre facultatif : reste disponible sans modification.",13);
  Button saveVault=new Button(this);saveVault.setText("Enregistrer le profil réel dans le coffre");root.addView(saveVault);saveVault.setOnClickListener(v->vaultRequest(VAULT_SAVE));
  Button loadVault=new Button(this);loadVault.setText("Restaurer le profil réel");root.addView(loadVault);loadVault.setOnClickListener(v->vaultRequest(VAULT_LOAD));
  Button eraseVault=new Button(this);eraseVault.setText("Effacer le coffre réel");root.addView(eraseVault);eraseVault.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Effacer le profil réel enregistré ?").setNegativeButton("Annuler",null).setPositiveButton("Effacer",(d,w)->{try{LocalVault.clear(this,LocalVault.REAL_MT5);clear();status.setText("Coffre réel effacé ; session arrêtée");}catch(Exception e){status.setText("Effacement non confirmé");}}).show());
  text("Choisir les modes affichés dans les propriétés de l'instrument MT5. Les valeurs de spread et d'écart au signal sont celles des champs ci-dessus. STOP ne clôture pas les positions déjà ouvertes.",13);
  Button enable=new Button(this);enable.setText("ACTIVER LA COPIE RÉELLE");root.addView(enable);
  enable.setOnClickListener(v->{
   try{
    if(profile.getCheckedRadioButtonId()!=realId||!MonitorSession.get(this).active())throw new IllegalArgumentException("D'abord activer la conversation Telegram et sélectionner RÉEL");
    String l=login.getText().toString().strip(),p=trading.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();
    if(l.isEmpty()||p.isEmpty()||s.isEmpty()||h.isEmpty())throw new IllegalArgumentException("Compte, serveur, hôte TLS et mot de passe de trading obligatoires");
    var lot=SignalEngine.lot(Store.prefs(this).getString("lot",""));
    var cap=SignalEngine.lot(total.getText().toString());
    var sp=new java.math.BigDecimal(spread.getText().toString().replace(',','.'));
    var dv=new java.math.BigDecimal(deviation.getText().toString().replace(',','.'));
    long dev=Long.parseLong(points.getText().toString().strip());
    if(cap.compareTo(lot)<0||sp.signum()<=0||dv.signum()<=0||dev<1||dev>4294967295L||mode.getCheckedRadioButtonId()==-1||fill.getCheckedRadioButtonId()==-1)throw new IllegalArgumentException("Renseigner toutes les limites et modes");
    JSONObject policy=new JSONObject();policy.put("consent","RIKO_V330_REAL_OPT_IN");policy.put("max_lots",lot);policy.put("max_total_lots",cap);policy.put("max_spread",sp);policy.put("max_deviation",dv);policy.put("deviation_points",dev);
    policy.put("execution",mode.getCheckedRadioButtonId()==market.getId()?"MARKET":"INSTANT");
    policy.put("filling",fill.getCheckedRadioButtonId()==ioc.getId()?"IOC":"FOK");
    appendDailyPolicy(policy);appendRiskPolicy(policy);
    if(pending.isChecked()&&policy.optDouble("risk_percent",0)>0)throw new IllegalArgumentException("Risque proportionnel : ordres GTC incompatibles");
    if(pending.isChecked())policy.put("pending_gtc_consent","RIKO_PENDING_GTC_OPT_IN");
    new AlertDialog.Builder(this).setTitle("Autoriser les transactions réelles ?")
     .setMessage("Compte "+l+" / "+s+"\nVolume par ordre : "+lot+" ; plafond total : "+cap+" lots. Seuil de pertes du jour UTC : "+(policy.optDouble("daily_loss_cap",0)>0?policy.optString("daily_loss_cap")+" "+policy.optString("daily_loss_currency"):"non activé")+" ; risque estimé par ordre : "+(policy.optDouble("risk_percent",0)>0?policy.optString("risk_percent")+" % du capital":"non activé")+". Ordres différés : "+(pending.isChecked()?"AUTORISÉS (RETURN/GTC, persistent après STOP)":"NON AUTORISÉS")+". Les futurs signaux peuvent engager ton argent. Le connecteur est expérimental et peut refuser ou échouer. STOP empêche de nouveaux envois mais ne ferme ni position existante ni ordre différé déjà placé.")
     .setNegativeButton("Annuler",null).setPositiveButton("Activer le réel",(d,w)->{
      ShadowSession.get(this).stop();
      if(CandidateExecutionSession.get(this).start(l,p,s,h,"",policy.toString())){trading.setText("");password.setText("");status.setText("Connexion réelle en cours. Voir état et journal sur l’accueil.");}
      else status.setText("Activation impossible : surveillance inactive ou session déjà armée.");
     }).show();
   }catch(Exception e){status.setText("Activation refusée : "+e.getMessage());}
  });
  Button stopReal=new Button(this);stopReal.setText("STOP COPIE RÉELLE");root.addView(stopReal);stopReal.setOnClickListener(v->{CandidateExecutionSession.get(this).stop();status.setText("Copie réelle arrêtée. Contrôler les positions et ordres en attente dans MT5.");});
 }
 TextView text(String s,int size){TextView v=new TextView(this);v.setTextSize(size);v.setText(s);root.addView(v);return v;}
 EditText edit(String hint,boolean secret){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);root.addView(e);return e;}
 private JSONObject vaultForm()throws Exception{return profileForm(true);}
 private JSONObject profileForm(boolean requireTrading)throws Exception{
  String l=login.getText().toString().strip(),s=server.getText().toString().strip(),h=host.getText().toString().strip(),t=trading.getText().toString();
  if(profile.getCheckedRadioButtonId()!=realProfileId||l.isEmpty()||s.isEmpty()||h.isEmpty()||(requireTrading&&t.isEmpty()))throw new IllegalArgumentException("Compte, serveur, hôte et mot de passe si requis");
  var lot=SignalEngine.lot(Store.prefs(this).getString("lot",""));
  var cap=SignalEngine.lot(total.getText().toString());
  var sp=new java.math.BigDecimal(spread.getText().toString().replace(',','.'));
  var dv=new java.math.BigDecimal(deviation.getText().toString().replace(',','.'));
  long dev=Long.parseLong(points.getText().toString().strip());
  int m=executionMode.getCheckedRadioButtonId(),f=fillingMode.getCheckedRadioButtonId();
  if(cap.compareTo(lot)<0||sp.signum()<=0||dv.signum()<=0||dev<1||dev>4294967295L||(m!=marketId&&m!=instantId)||(f!=iocId&&f!=fokId))throw new IllegalArgumentException();
  JSONObject data=new JSONObject().put("login",l).put("server",s).put("host",h).put("investor",password.getText().toString()).put("trading",t).put("total",cap.toPlainString()).put("spread",sp.toPlainString()).put("deviation",dv.toPlainString()).put("points",dev).put("execution",m==marketId?"MARKET":"INSTANT").put("filling",f==iocId?"IOC":"FOK");
  appendDailyPolicy(data);appendRiskPolicy(data);return data;
 }
 private void saveLocalProfile(){
  try{
   boolean remember=rememberProfilePasswords.isChecked();
   LocalProfileStore.save(this,profileForm(remember),remember);
   notice(remember?"Paramètres et mots de passe chiffrés enregistrés.":"Paramètres enregistrés sans mots de passe.");
  }catch(Exception e){notice("Enregistrement non confirmé — vérifier les champs et le verrouillage. Ancien profil conservé.");}
 }
 private void restoreLocalProfile(){
  if(profile.getCheckedRadioButtonId()!=realProfileId||!LocalProfileStore.exists(this))return;
  try{
   var loaded=LocalProfileStore.load(this);
   applyProfile(loaded.form(),false);
   rememberProfilePasswords.setChecked(loaded.remembered());
   status.setText(loaded.warning().isEmpty()?"Paramètres restaurés — aucune activation":loaded.warning());
  }catch(Exception e){notice("Profil mémorisé illisible — aucune activation.");}
 }
 private void appendDailyPolicy(JSONObject data)throws Exception{
  String raw=dailyLoss.getText().toString().strip().replace(',','.');
  if(raw.isEmpty()){data.put("daily_loss_cap",0);data.put("daily_loss_currency","");return;}
  java.math.BigDecimal cap=new java.math.BigDecimal(raw);
  String currency=dailyCurrency.getText().toString().strip().toUpperCase(java.util.Locale.ROOT);
  if(cap.signum()<=0||!Double.isFinite(cap.doubleValue())||cap.doubleValue()<=0||!currency.matches("[A-Z]{3}"))throw new IllegalArgumentException("Seuil positif et devise du compte requis");
  data.put("daily_loss_cap",cap);data.put("daily_loss_currency",currency);
 }
 private void appendRiskPolicy(JSONObject data)throws Exception{
  String raw=riskPercent.getText().toString().strip().replace(',','.');
  if(raw.isEmpty()){data.put("risk_percent",0).put("risk_currency","").put("risk_conversion",0).put("risk_cost_per_lot",0);return;}
  var percent=new java.math.BigDecimal(raw);
  var conversion=new java.math.BigDecimal(riskConversion.getText().toString().strip().replace(',','.'));
  var cost=new java.math.BigDecimal(riskCost.getText().toString().strip().replace(',','.'));
  String currency=riskCurrency.getText().toString().strip().toUpperCase(java.util.Locale.ROOT);
  if(percent.signum()<=0||percent.compareTo(java.math.BigDecimal.valueOf(100))>0||percent.doubleValue()<=0||!Double.isFinite(conversion.doubleValue())||conversion.doubleValue()<=0||!Double.isFinite(cost.doubleValue())||cost.signum()<0||!currency.matches("[A-Z]{3}")||(currency.equals("USD")&&conversion.compareTo(java.math.BigDecimal.ONE)!=0))throw new IllegalArgumentException("Risque : pourcentage, devise, conversion et frais explicites requis");
  data.put("risk_percent",percent).put("risk_currency",currency).put("risk_conversion",conversion).put("risk_cost_per_lot",cost);
 }
 private void notice(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
 private void vaultRequest(int code){
  try{
   if(profile.getCheckedRadioButtonId()!=realProfileId){notice("Sélectionner le profil RÉEL");return;}
   if(code==VAULT_SAVE)vaultForm();
   if(code==VAULT_LOAD&&!LocalVault.exists(this,LocalVault.REAL_MT5)){notice("Aucun profil réel enregistré");return;}
   if(vaultAuth!=null)vaultAuth.cancel();
   vaultAuth=new android.os.CancellationSignal();
   LocalVault.authenticate(this,LocalVault.REAL_MT5,code==VAULT_SAVE,vaultAuth,()->finishVault(code),this::notice);
  }catch(Exception e){notice(LocalVault.diagnostic(e)+" — vérifier le profil et le verrouillage");}
 }
 private void finishVault(int requestCode){
  if(isFinishing()||isDestroyed()||profile.getCheckedRadioButtonId()!=realProfileId)return;
  try{
   if(requestCode==VAULT_SAVE){
    LocalVault.save(this,LocalVault.REAL_MT5,vaultForm());notice("Profil réel chiffré sur cet appareil");
   }else{
    JSONObject o=LocalVault.load(this,LocalVault.REAL_MT5);
    applyProfile(o,true);
    notice("Profil restauré — vérifier les paramètres avant toute activation");
   }
  }catch(Exception e){notice(LocalVault.diagnostic(e)+" — aucune activation lancée");}
 }
 private void applyProfile(JSONObject o,boolean requireTrading)throws Exception{
    String l=o.getString("login"),s=o.getString("server"),h=o.getString("host"),i=o.getString("investor"),t=o.getString("trading"),cap=o.getString("total"),sp=o.getString("spread"),dv=o.getString("deviation"),pts=o.getString("points"),m=o.getString("execution"),f=o.getString("filling");
    if(l.isEmpty()||s.isEmpty()||h.isEmpty()||(requireTrading&&t.isEmpty())||(!m.equals("MARKET")&&!m.equals("INSTANT"))||(!f.equals("IOC")&&!f.equals("FOK")))throw new IllegalArgumentException();
    login.setText(l);server.setText(s);host.setText(h);password.setText(i);trading.setText(t);total.setText(cap);spread.setText(sp);deviation.setText(dv);points.setText(pts);
    String loss=o.optString("daily_loss_cap","0");dailyLoss.setText(new java.math.BigDecimal(loss).signum()>0?loss:"");dailyCurrency.setText(o.optString("daily_loss_currency",""));
    String risk=o.optString("risk_percent","0");boolean enabled=new java.math.BigDecimal(risk).signum()>0;
    riskPercent.setText(enabled?risk:"");riskCurrency.setText(enabled?o.optString("risk_currency",""):"");riskConversion.setText(enabled?o.optString("risk_conversion",""):"");riskCost.setText(enabled?o.optString("risk_cost_per_lot",""):"");
    executionMode.check(m.equals("MARKET")?marketId:instantId);fillingMode.check(f.equals("IOC")?iocId:fokId);
  if(pending!=null)pending.setChecked(false);
 }
 void clear(){if(rememberProfilePasswords!=null)rememberProfilePasswords.setChecked(false);if(pending!=null)pending.setChecked(false);CandidateExecutionSession.get(this).stop();ShadowSession.get(this).stop();generation++;login.setText("");password.setText("");server.setText("");host.setText("");if(trading!=null)trading.setText("");if(total!=null)total.setText("");if(points!=null)points.setText("");if(dailyLoss!=null)dailyLoss.setText("");if(dailyCurrency!=null)dailyCurrency.setText("");if(riskPercent!=null)riskPercent.setText("");if(riskCurrency!=null)riskCurrency.setText("");if(riskConversion!=null)riskConversion.setText("");if(riskCost!=null)riskCost.setText("");if(spread!=null)spread.setText("");if(deviation!=null)deviation.setText("");if(executionMode!=null)executionMode.clearCheck();if(fillingMode!=null)fillingMode.clearCheck();result.setText("");if(qualificationResult!=null)qualificationResult.setText("Aucun diagnostic lancé.");status.setText("Déconnecté");busy(false);}
 void snapshot(String mode){String l=login.getText().toString().strip(),p=password.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();if(l.isEmpty()||p.isEmpty()||s.isEmpty()||h.isEmpty()){status.setText("Tous les champs sont requis");return;}
  final int attempt=++generation;password.setText("");result.setText("");busy(true);status.setText("Vérification du serveur et lecture...");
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
 void quoteCheck(String mode){
  OrderDraft draft=Store.latestTelegramDraft(this);if(draft==null||!draft.usable(System.currentTimeMillis())){status.setText("Aucun signal Telegram récent et validé");return;}
  String l=login.getText().toString().strip(),p=password.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();
  if(l.isEmpty()||p.isEmpty()||s.isEmpty()||h.isEmpty()){status.setText("Renseigner le compte investisseur et son point d’accès");return;}
  final java.math.BigDecimal maxSpread,maxDeviation;
  try{maxSpread=new java.math.BigDecimal(spread.getText().toString().replace(',','.'));maxDeviation=new java.math.BigDecimal(deviation.getText().toString().replace(',','.'));if(maxSpread.signum()<0||maxDeviation.signum()<0)throw new IllegalArgumentException();}catch(Exception e){status.setText("Renseigner les deux tolérances positives ou nulles");return;}
  final int attempt=++generation;password.setText("");result.setText("");refresh.setEnabled(false);preflight.setEnabled(false);status.setText("Lecture d’une cotation MT5...");
  worker.submit(()->{try{
   Class<?> bridge=Class.forName("fr.levif.mt5bridge.Mt5bridge");Method m=bridge.getMethod("quoteSnapshot",String.class,String.class,String.class,String.class,String.class,String.class);
   String brokerSymbol=BrokerSymbols.resolve(s,draft.signal().symbol());
   JSONObject q=new JSONObject((String)m.invoke(null,l,p,s,h,mode,brokerSymbol));
   long now=System.currentTimeMillis();if(!q.optBoolean("read_only")||!mode.equals(q.optString("profile"))||!brokerSymbol.equals(q.optString("symbol"))||!SignalEngine.fresh(now,q.optLong("received_at"),5000))throw new IllegalStateException();
   var bid=new java.math.BigDecimal(q.getString("bid"));var ask=new java.math.BigDecimal(q.getString("ask"));
   var check=draft.assess(bid,ask,maxSpread,maxDeviation,now);
   finishAttempt(attempt,check.eligible()?"Contrôles locaux réussis — aucun ordre":"Signal refusé — aucun ordre",draft.display()+"\nBid : "+bid+"\nAsk : "+ask+"\n"+check.reason()+"\nNature du compte non attestée par le courtier.");
  }catch(Exception|LinkageError e){finishAttempt(attempt,"Cotation indisponible ou connexion refusée","Aucun ordre transmis.");}});
 }
 void qualify(String mode,String symbol){
  String l=login.getText().toString().strip(),p=password.getText().toString(),s=server.getText().toString().strip(),h=host.getText().toString().strip();
  if(l.isEmpty()||p.isEmpty()||s.isEmpty()||h.isEmpty()||symbol.isEmpty()){qualificationResult.setText("Renseigner compte, mot de passe investisseur, serveur, hôte et instrument.");return;}
  final String brokerSymbol;
  try{brokerSymbol=BrokerSymbols.resolve(s,symbol);}catch(IllegalArgumentException e){qualificationResult.setText("Instrument invalide.");return;}
  final int attempt=++generation;password.setText("");result.setText("");busy(true);
  status.setText("Qualification en lecture seule...");qualificationResult.setText("Lecture de "+brokerSymbol+" en cours…");
  worker.submit(()->{try{
   Class<?> bridge=Class.forName("fr.levif.mt5bridge.Mt5bridge");
   Method m=bridge.getMethod("qualificationSnapshot",String.class,String.class,String.class,String.class,String.class,String.class);
   JSONObject q=new JSONObject((String)m.invoke(null,l,p,s,h,mode,brokerSymbol));
   if(!brokerSymbol.equals(q.optString("symbol")))throw new IllegalStateException("Instrument différent");
   String report="Instrument : "+symbol+" → "+brokerSymbol+"\nIdentité du compte : "+q.optBoolean("account_identity")+"\nGroupe renseigné : "+q.optBoolean("group_available")+"\nCotation : "+q.optBoolean("quote_available")+"\nRègles de volume disponibles : "+q.optBoolean("volume_rules_available");
   if(!q.optBoolean("volume_rules_available"))report+="\n"+q.optString("volume_rules_reason","Règles de volume inconnues");
   if(q.optBoolean("volume_rules_available"))report+="\nMinimum : "+q.optString("min_lots")+"\nMaximum : "+q.optString("max_lots")+"\nPas : "+q.optString("step_lots")+"\nSource : "+q.optString("spec_source")+"\nMode instrument : "+q.optString("trade_mode")+"\nContrat : "+q.optString("contract_size")+"\nPrécision : "+q.optString("digits");
   var observed=ObservedSymbolSpec.forSymbol(s,brokerSymbol);
   if(observed.isPresent()){
    var ref=observed.get();report+="\n\n"+ref.report();
    if(q.optBoolean("volume_rules_available")){
     boolean same=ref.matchesVolumeRules(new java.math.BigDecimal(q.getString("min_lots")),new java.math.BigDecimal(q.getString("max_lots")),new java.math.BigDecimal(q.getString("step_lots")))&&q.optInt("digits",-1)==ref.digits()&&ref.contract().compareTo(new java.math.BigDecimal(q.getString("contract_size")))==0&&"FULL".equals(q.optString("trade_mode"));
     report+="\nComparaison aux données du connecteur : "+(same?"concordantes":"DIFFÉRENTES");
    }else report+="\nDécodage automatique des volumes : non validé.";
   }
   report+="\n\nOrdres en attente : "+q.optInt("pending_orders")+"\nLecture stricte des ordres : "+q.optBoolean("pending_snapshot_valid")+"\nOrdres avec référence : "+q.optInt("pending_reference_count")+"\n"+q.optString("pending_reason")+"\nIdentification des ordres en attente : "+q.optBoolean("pending_ownership_available")+"\nExécution : "+q.optString("live_capability")+"\nAucun ordre transmis. Ce diagnostic ne confirme pas les droits de trading.";
   finishQualification(attempt,"Qualification terminée",report);
  }catch(Exception|LinkageError e){finishQualification(attempt,"Qualification indisponible","Connexion ou données indisponibles. Aucun ordre transmis.");}});
 }
 void finishQualification(int n,String s,String r){runOnUiThread(()->{if(!closed&&n==generation){status.setText(s);qualificationResult.setText(r);busy(false);}});}
 void busy(boolean b){if(qualification!=null)qualification.setEnabled(!b);refresh.setEnabled(!b);preflight.setEnabled(!b);discover.setEnabled(!b);probe.setEnabled(!b);}
 void diagnostic(boolean lookup){
  final String value=(lookup?server:host).getText().toString().strip();
  if(value.isEmpty()){status.setText(lookup?"Saisir le nom exact du serveur":"Saisir un hôte:port confirmé");return;}
  final int attempt=++generation;busy(true);result.setText("");status.setText(lookup?"Recherche officielle…":"Test réseau et certificat…");
  worker.submit(()->{try{
   Class<?> bridge=Class.forName("fr.levif.mt5bridge.Mt5bridge");
   Method method=bridge.getMethod(lookup?"discoverServer":"probeEndpoint",String.class);
   JSONObject o=new JSONObject((String)method.invoke(null,value));
   if(lookup){StringBuilder b=new StringBuilder();JSONArray a=o.optJSONArray("Candidates");
    if(a!=null)for(int j=0;j<a.length();j++){JSONObject c=a.getJSONObject(j);b.append(c.getString("Endpoint")).append(c.optBoolean("DNS")?" — DNS":" — IP non utilisable avec la politique TLS actuelle").append("\n");}
    finishAttempt(attempt,o.optBoolean("Found")?"Serveur trouvé dans l’annuaire":"Serveur absent de l’annuaire",b+"\nFaire confirmer l’hôte par le courtier. Aucun identifiant transmis.");
   }else{finishAttempt(attempt,o.optBoolean("WebSocket")?"Transport WebSocket vérifié, authentification à tester":"Transport non vérifié","Étape : "+o.optString("Stage")+"\nTLS : "+o.optBoolean("TLS")+"\nHTTP : "+o.optInt("HTTP")+"\nAucun identifiant transmis.");}
  }catch(Exception|LinkageError e){finishAttempt(attempt,"Diagnostic indisponible","Vérifier le serveur et le réseau.");}});
 }
 void finishAttempt(int n,String s,String r){runOnUiThread(()->{if(!closed&&n==generation){status.setText(s);result.setText(r);busy(false);}});}
 @Override protected void onDestroy(){if(vaultAuth!=null)vaultAuth.cancel();closed=true;generation++;worker.shutdownNow();super.onDestroy();}
}
