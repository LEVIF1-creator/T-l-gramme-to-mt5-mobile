package fr.levif.rikomobile;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

/** Device-local opt-in vault. Explicit device credential authentication precedes each UI operation.
 * No cloud, no backup, no activation flags, no automatic connections. Never logs secrets.
 */
final class LocalVault {
 static final String TELEGRAM="telegram", REAL_MT5="mt5_real", SELF_TEST="diagnostic";
 private LocalVault(){}
 /** Display categories only; exception messages may contain sensitive implementation details. */
 static String diagnostic(Exception e){
  for(Throwable t=e;t!=null;t=t.getCause()){
   if(t instanceof android.security.keystore.UserNotAuthenticatedException)return "AUTH_REQUIRED — authentification du téléphone non reconnue";
   if(t instanceof android.security.keystore.KeyPermanentlyInvalidatedException)return "KEY_INVALIDATED — clé invalidée par Android";
   if(t instanceof javax.crypto.AEADBadTagException)return "INTEGRITY — données chiffrées illisibles";
   if(t instanceof java.security.ProviderException)return "KEY_PROVIDER — fournisseur Android Keystore indisponible";
   if(t instanceof java.security.GeneralSecurityException)return "CRYPTO — erreur cryptographique";
  }
  if(e instanceof org.json.JSONException)return "FORMAT — données manquantes ou invalides";
  if(e instanceof IllegalArgumentException)return "INPUT — formulaire incomplet ou invalide";
  return "STORAGE — accès au coffre non confirmé";
 }
 /** Prepare the key before prompting. Never silently replace a lost key for existing ciphertext. */
 static void authenticate(Activity a,String slot,boolean create,android.os.CancellationSignal cancellation,Runnable success,java.util.function.Consumer<String> failure)throws Exception{
  KeyguardManager km=a.getSystemService(KeyguardManager.class);
  if(km==null||!km.isDeviceSecure())throw new IllegalStateException("Secure screen lock required");
  key(slot,create&&!exists(a,slot));
  var prompt=new android.hardware.biometrics.BiometricPrompt.Builder(a)
    .setTitle("Coffre RIKO")
    .setSubtitle("Confirmer le verrouillage du téléphone")
    .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
    .build();
  prompt.authenticate(cancellation,a.getMainExecutor(),new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback(){
   @Override public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result){
    if(!a.isFinishing()&&!a.isDestroyed()&&!cancellation.isCanceled())success.run();
   }
   @Override public void onAuthenticationError(int code,CharSequence message){
    if(!a.isFinishing()&&!a.isDestroyed()&&!cancellation.isCanceled())failure.accept("AUTH — confirmation interrompue ou refusée ("+code+")");
   }
  });
 }
 private static String alias(String slot){
  if(!TELEGRAM.equals(slot)&&!REAL_MT5.equals(slot)&&!SELF_TEST.equals(slot))throw new IllegalArgumentException();
  return "riko.vault.v1."+slot;
 }
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("riko_encrypted_vault_v1",Context.MODE_PRIVATE);}
 private static KeyStore keyStore()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;
 }
 private static SecretKey key(String slot,boolean create)throws Exception{
  String name=alias(slot);KeyStore ks=keyStore();
  if(ks.containsAlias(name))return (SecretKey)ks.getKey(name,null);
  if(!create)throw new IllegalStateException("Vault key unavailable");
  KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  gen.init(new KeyGenParameterSpec.Builder(name,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
   .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
   .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(true)
   .setUserAuthenticationParameters(60,KeyProperties.AUTH_DEVICE_CREDENTIAL).build());
  return gen.generateKey();
 }
 static boolean exists(Context c,String slot){alias(slot);return prefs(c).contains(slot);}
 static void save(Context c,String slot,JSONObject value)throws Exception{
  byte[] data=value.toString().getBytes(StandardCharsets.UTF_8);
  try{
   if(data.length>16384)throw new IllegalArgumentException();
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
   cipher.init(Cipher.ENCRYPT_MODE,key(slot,false));
   cipher.updateAAD(alias(slot).getBytes(StandardCharsets.UTF_8));
   byte[] encrypted=cipher.doFinal(data);
   JSONObject record=new JSONObject().put("v",1).put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).put("data",Base64.encodeToString(encrypted,Base64.NO_WRAP));
   // Verify the exact encrypted payload before committing it, preserving the previous record on failure.
   Cipher verify=Cipher.getInstance("AES/GCM/NoPadding");
   verify.init(Cipher.DECRYPT_MODE,key(slot,false),new GCMParameterSpec(128,cipher.getIV()));
   verify.updateAAD(alias(slot).getBytes(StandardCharsets.UTF_8));
   byte[] check=verify.doFinal(encrypted);
   try{if(!java.security.MessageDigest.isEqual(data,check))throw new IllegalStateException("Vault verification failed");}
   finally{java.util.Arrays.fill(check,(byte)0);}
   if(!prefs(c).edit().putString(slot,record.toString()).commit())throw new IllegalStateException("Vault write failed");
  }finally{java.util.Arrays.fill(data,(byte)0);}
 }
 static JSONObject load(Context c,String slot)throws Exception{
  String raw=prefs(c).getString(slot,null);
  if(raw==null||raw.length()>30000)throw new IllegalStateException();
  JSONObject record=new JSONObject(raw);
  if(record.getInt("v")!=1)throw new IllegalStateException();
  byte[] iv=Base64.decode(record.getString("iv"),Base64.NO_WRAP);
  byte[] encrypted=Base64.decode(record.getString("data"),Base64.NO_WRAP);
  if(iv.length!=12||encrypted.length<16||encrypted.length>16400)throw new IllegalStateException();
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
  cipher.init(Cipher.DECRYPT_MODE,key(slot,false),new GCMParameterSpec(128,iv));
  cipher.updateAAD(alias(slot).getBytes(StandardCharsets.UTF_8));
  byte[] plain=cipher.doFinal(encrypted);
  try{return new JSONObject(new String(plain,StandardCharsets.UTF_8));}
  finally{java.util.Arrays.fill(plain,(byte)0);}
 }
 static void selfTest(Context c)throws Exception{
  // Isolated diagnostic record: no real account data, no session activation.
  String nonce=java.util.UUID.randomUUID().toString();
  try{
   save(c,SELF_TEST,new JSONObject().put("nonce",nonce));
   if(!nonce.equals(load(c,SELF_TEST).getString("nonce")))throw new IllegalStateException("Round trip failed");
  }finally{clear(c,SELF_TEST);}
 }
 static void clear(Context c,String slot)throws Exception{
  String name=alias(slot);
  if(!prefs(c).edit().remove(slot).commit())throw new IllegalStateException("Vault removal failed");
  KeyStore ks=keyStore();if(ks.containsAlias(name))ks.deleteEntry(name);
 }
}
