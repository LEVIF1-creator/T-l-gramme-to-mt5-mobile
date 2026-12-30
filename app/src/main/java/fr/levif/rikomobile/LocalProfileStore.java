package fr.levif.rikomobile;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Separate local form preferences. No connection or activation on restore.
 * Optional password storage is device-bound, available only on Android 15+
 * with a secure unlocked device; no per-use vault confirmation.
 * The legacy authenticated vault is never changed by this store.
 */
final class LocalProfileStore {
 private static final String ALIAS="riko.local.profile.v1.mt5", RECORD="real_profile";
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("riko_local_profile_v1",Context.MODE_PRIVATE);}
 record Loaded(JSONObject form,boolean remembered,String warning){}
 static boolean exists(Context c){return prefs(c).contains(RECORD);}
 static boolean canRemember(Context c){
  KeyguardManager km=c.getSystemService(KeyguardManager.class);
  return Build.VERSION.SDK_INT>=35&&km!=null&&km.isDeviceSecure()&&!km.isDeviceLocked();
 }
 private static KeyStore keys()throws Exception{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;}
 private static SecretKey key(boolean create)throws Exception{
  KeyStore k=keys();if(k.containsAlias(ALIAS))return (SecretKey)k.getKey(ALIAS,null);
  if(!create)throw new IllegalStateException("Profile key unavailable");
  KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
   .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
   .setRandomizedEncryptionRequired(true).setUnlockedDeviceRequired(true).build());
  return gen.generateKey();
 }
 private static byte[] aad(JSONObject form)throws Exception{
  return new org.json.JSONArray().put(ALIAS).put(form.getString("login")).put(form.getString("server")).put(form.getString("host")).toString().getBytes(StandardCharsets.UTF_8);
 }
 private static JSONObject open(JSONObject encrypted,JSONObject form)throws Exception{
  byte[] iv=Base64.decode(encrypted.getString("iv"),Base64.NO_WRAP),data=Base64.decode(encrypted.getString("data"),Base64.NO_WRAP);
  if(iv.length!=12||data.length<16||data.length>16400)throw new IllegalStateException();
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
  cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));cipher.updateAAD(aad(form));
  byte[] plain=cipher.doFinal(data);
  try{return new JSONObject(new String(plain,StandardCharsets.UTF_8));}
  finally{java.util.Arrays.fill(plain,(byte)0);}
 }
 static void save(Context c,JSONObject form,boolean remember)throws Exception{
  JSONObject config=new JSONObject(form.toString());
  String investor=config.optString("investor",""),trading=config.optString("trading","");
  config.remove("investor");config.remove("trading");
  // Never persist runtime permissions or live consent.
  config.remove("consent");config.remove("pending_gtc_consent");config.remove("active");
  JSONObject record=new JSONObject().put("v",1).put("form",config);
  if(remember){
   if(!canRemember(c)||trading.isEmpty())throw new IllegalArgumentException("Unlocked secure Android 15 and trading password required");
   String old=prefs(c).getString(RECORD,null);
   boolean previousEncrypted=old!=null&&new JSONObject(old).has("credentials");
   byte[] plain=new JSONObject().put("investor",investor).put("trading",trading).toString().getBytes(StandardCharsets.UTF_8);
   try{
    if(plain.length>16384)throw new IllegalArgumentException();
    Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE,key(!previousEncrypted));cipher.updateAAD(aad(config));
    JSONObject encrypted=new JSONObject().put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).put("data",Base64.encodeToString(cipher.doFinal(plain),Base64.NO_WRAP));
    JSONObject check=open(encrypted,config);
    if(!investor.equals(check.getString("investor"))||!trading.equals(check.getString("trading")))throw new IllegalStateException("Profile verification failed");
    record.put("credentials",encrypted);
   }finally{java.util.Arrays.fill(plain,(byte)0);}
  }
  if(record.toString().length()>40000||!prefs(c).edit().putString(RECORD,record.toString()).commit())throw new IllegalStateException("Profile write failed");
 }
 static Loaded load(Context c)throws Exception{
  String raw=prefs(c).getString(RECORD,null);
  if(raw==null||raw.length()>40000)throw new IllegalStateException();
  JSONObject record=new JSONObject(raw);if(record.getInt("v")!=1)throw new IllegalStateException();
  JSONObject form=record.getJSONObject("form");
  form.put("investor","").put("trading","");
  boolean remembered=record.has("credentials");
  if(!remembered)return new Loaded(form,false,"");
  if(!canRemember(c))return new Loaded(form,false,"Paramètres restaurés ; déverrouillage sécurisé requis pour les mots de passe.");
  try{
   JSONObject passwords=open(record.getJSONObject("credentials"),form);
   form.put("investor",passwords.getString("investor")).put("trading",passwords.getString("trading"));
   return new Loaded(form,true,"");
  }catch(Exception e){return new Loaded(form,false,"Paramètres restaurés ; mots de passe chiffrés indisponibles. Ressaisir ou effacer le profil enregistré.");}
 }
 static void clear(Context c)throws Exception{
  if(!prefs(c).edit().remove(RECORD).commit())throw new IllegalStateException();
  KeyStore k=keys();if(k.containsAlias(ALIAS))k.deleteEntry(ALIAS);
 }
 private LocalProfileStore(){}
}
