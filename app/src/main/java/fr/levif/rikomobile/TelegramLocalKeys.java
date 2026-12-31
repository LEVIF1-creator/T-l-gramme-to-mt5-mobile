package fr.levif.rikomobile;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Explicitly opted-in local API credentials. Separate from MT5 and old vault.
 * No SMS codes, Telegram account password or trade consent stored.
 */
final class TelegramLocalKeys {
 private static final String ALIAS="riko.telegram.continuity.v1";
 record Keys(int id,String hash){}
 private static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("riko_telegram_continuity_v1",Context.MODE_PRIVATE);}
 static boolean exists(Context c){return prefs(c).contains("record");}
 private static KeyStore ks()throws Exception{KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;}
 private static SecretKey key(boolean create)throws Exception{
  KeyStore k=ks();if(k.containsAlias(ALIAS))return (SecretKey)k.getKey(ALIAS,null);
  if(!create)throw new IllegalStateException();
  KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
  return g.generateKey();
 }
 private static Keys decrypt(JSONObject r)throws Exception{
  if(r.getInt("v")!=1)throw new IllegalStateException();
  byte[] iv=Base64.decode(r.getString("iv"),Base64.NO_WRAP),data=Base64.decode(r.getString("data"),Base64.NO_WRAP);
  if(iv.length!=12||data.length<16||data.length>256)throw new IllegalStateException();
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));cipher.updateAAD(ALIAS.getBytes(StandardCharsets.UTF_8));
  byte[] plain=cipher.doFinal(data);
  try{JSONObject j=new JSONObject(new String(plain,StandardCharsets.UTF_8));Keys k=new Keys(j.getInt("id"),j.getString("hash"));validate(k);return k;}finally{java.util.Arrays.fill(plain,(byte)0);}
 }
 private static void validate(Keys k){if(k.id()<=0||!k.hash().matches("[a-fA-F0-9]{32}"))throw new IllegalArgumentException();}
 static void save(Context c,Keys k)throws Exception{
  validate(k);byte[] plain=new JSONObject().put("id",k.id()).put("hash",k.hash()).toString().getBytes(StandardCharsets.UTF_8);
  try{
   Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(!exists(c)));cipher.updateAAD(ALIAS.getBytes(StandardCharsets.UTF_8));
   JSONObject r=new JSONObject().put("v",1).put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).put("data",Base64.encodeToString(cipher.doFinal(plain),Base64.NO_WRAP));
   if(!k.equals(decrypt(r))||!prefs(c).edit().putString("record",r.toString()).commit())throw new IllegalStateException();
  }finally{java.util.Arrays.fill(plain,(byte)0);}
 }
 static Keys load(Context c)throws Exception{String r=prefs(c).getString("record",null);if(r==null||r.length()>1024)throw new IllegalStateException();return decrypt(new JSONObject(r));}
 static void clear(Context c)throws Exception{if(!prefs(c).edit().remove("record").commit())throw new IllegalStateException();KeyStore k=ks();if(k.containsAlias(ALIAS))k.deleteEntry(ALIAS);}
 private TelegramLocalKeys(){}
}
