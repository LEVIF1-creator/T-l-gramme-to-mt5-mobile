package fr.levif.rikomobile;

import android.content.Context;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.*;
import java.io.File;
import java.lang.reflect.Method;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Official TDLib JSON JNI adapter. Experimental, foreground simulation only.
 * No global notification listener, accessibility permission, or brokerage connection.
 * All authentication inputs are supplied locally. No credentials in the event journal.
 */
final class TdGateway {
 interface Events { void status(String text); void auth(String state); void chats(String text); void connection(String state); void edited(long chatId,long messageId,long originalDate,long revision,String text); void signal(long chatId,long messageId,long dateMs,long replyChatId,long replyMessageId,String text); }
 private final Context app;
 private final Events events;
 private volatile int client;
 private volatile String state="";
 private volatile boolean running, closing, ready, connected;
 boolean connected(){return connected;}
 private Thread worker;
 private Method send,receive;
 private final Map<Long,String> chats=new java.util.concurrent.ConcurrentSkipListMap<>();
 private volatile Set<Long> allowed=Set.of();
 void allow(Set<Long> ids){allowed=Set.copyOf(ids);}
 Set<Long> knownChats(){return Set.copyOf(chats.keySet());}
 private int apiId;
 private String apiHash;
 TdGateway(Context app,Events events){this.app=app.getApplicationContext();this.events=events;}
 static boolean packaged(){try{Class.forName("org.drinkless.tdlib.JsonClient",false,TdGateway.class.getClassLoader());return true;}catch(ClassNotFoundException|LinkageError e){return false;}}
 boolean ready(){return ready;}
 boolean running(){return running;}
 String state(){return state;}
 synchronized void start(int id,String hash){
  if(running){events.status("Session déjà ouverte");return;}
  if(id<=0||hash==null||!hash.matches("[a-fA-F0-9]{32}")){events.status("API ID / API hash invalides");return;}
  chats.clear();lastVerification=0;connected=false;apiId=id;apiHash=hash;ready=false;closing=false;running=true;
  worker=new Thread(this::loop,"riko-tdlib");worker.start();
 }
 private JSONObject obj(String type,Object... fields){try{JSONObject o=new JSONObject();o.put("@type",type);for(int i=0;i<fields.length;i+=2)o.put((String)fields[i],fields[i+1]);return o;}catch(JSONException e){throw new IllegalArgumentException(e);}}
 private void request(JSONObject o){try{Method s=send;int c=client;if(s==null||c<=0)throw new IllegalStateException();s.invoke(null,c,o.toString());}catch(Exception e){events.status("Requête Telegram impossible");}}
 private void loop(){
  try{
   Class<?> cls=Class.forName("org.drinkless.tdlib.JsonClient");
   send=cls.getMethod("send",int.class,String.class);receive=cls.getMethod("receive",double.class);
   cls.getMethod("execute",String.class).invoke(null,obj("setLogVerbosityLevel","new_verbosity_level",0).toString());
   client=(Integer)cls.getMethod("createClientId").invoke(null);
   request(obj("getOption","name","version")); if(closing)request(obj("close"));
   while(running){String line=(String)receive.invoke(null,1.0);if(line==null)continue;JSONObject o=new JSONObject(line);if(o.optInt("@client_id")!=client)continue;dispatch(o);}
  }catch(Exception|LinkageError e){events.status("TDLib indisponible ou session interrompue (aucune donnée d’accès journalisée)");}
  finally{ready=false;connected=false;running=false;closing=false;client=0;apiHash=null;state="";events.auth("");}
 }
 private void dispatch(JSONObject o) throws Exception {
  String t=o.optString("@type");
  if(t.equals("updateConnectionState")){JSONObject state=o.optJSONObject("state");if(state!=null){String value=state.optString("@type");connected="connectionStateReady".equals(value);events.connection(value);}return;}
  if((t.equals("updateMessageContent")||t.equals("updateMessageEdited"))&&ready&&!closing){
   long chat=o.optLong("chat_id"),msg=o.optLong("message_id");
   if(allowed.contains(chat)&&msg>0)request(obj("getMessage","chat_id",chat,"message_id",msg,"@extra","edit:"+chat+":"+msg));
   return;
  }
  if(t.equals("message")&&ready&&!closing&&o.optString("@extra").startsWith("edit:")){
   long chat=o.optLong("chat_id"),msg=o.optLong("id"),date=o.optLong("date")*1000L,revision=o.optLong("edit_date")*1000L;
   if(!o.optString("@extra").equals("edit:"+chat+":"+msg)||!allowed.contains(chat)||msg<=0||date<=0||revision<=date||o.optBoolean("is_outgoing")||o.optJSONObject("forward_info")!=null||o.optJSONObject("reply_to")!=null||o.optJSONObject("scheduling_state")!=null)return;
   JSONObject c=o.optJSONObject("content");
   if(c==null||!"messageText".equals(c.optString("@type")))return;
   JSONObject txt=c.optJSONObject("text");
   if(txt!=null)events.edited(chat,msg,date,revision,txt.optString("text",""));
   return;
  }
  if(t.equals("updateAuthorizationState")){
   JSONObject a=o.optJSONObject("authorization_state");if(a==null)return;
   state=a.optString("@type");events.auth(state);
   if(state.equals("authorizationStateWaitTdlibParameters")){
    File db=new File(app.getFilesDir(),"tdlib");
    if(!db.isDirectory()&&!db.mkdirs())throw new IllegalStateException("database directory");
    request(obj("setTdlibParameters","use_test_dc",false,"database_directory",db.getAbsolutePath(),"files_directory",new File(db,"files").getAbsolutePath(),"database_encryption_key",dbKey(),"use_file_database",false,"use_chat_info_database",false,"use_message_database",false,"use_secret_chats",false,"api_id",apiId,"api_hash",apiHash,"system_language_code","fr","device_model",Build.MODEL,"system_version",Build.VERSION.RELEASE,"application_version","0.5.0","@extra","parameters"));
    apiHash=null;
   }else if(state.equals("authorizationStateReady")){ready=!closing;events.status("Telegram connecté • simulation seulement");listChats();}
   else if(state.equals("authorizationStateClosed")){ready=false;running=false;events.status("Session fermée");}
   else{ready=false;events.status("Telegram : "+state);}
   return;
  }
  if(t.equals("error")&&"loadChats".equals(o.optString("@extra"))&&o.optInt("code")==404){request(obj("getChats","chat_list",obj("chatListMain"),"limit",50,"@extra","chats"));return;}
  if(t.equals("error")){events.status("Telegram a refusé la requête (code "+o.optInt("code")+")");return;}
  if(t.equals("ok")&&"loadChats".equals(o.optString("@extra")))request(obj("getChats","chat_list",obj("chatListMain"),"limit",50,"@extra","chats"));
  if(t.equals("chats")&&"chats".equals(o.optString("@extra"))){JSONArray ids=o.optJSONArray("chat_ids");if(ids!=null)for(int i=0;i<ids.length();i++)request(obj("getChat","chat_id",ids.optLong(i),"@extra","listChat"));}
  if(t.equals("chat")&&"listChat".equals(o.optString("@extra"))){long id=o.optLong("id");if(id==0)return;JSONObject type=o.optJSONObject("type");if(type==null||!Set.of("chatTypeSupergroup","chatTypeBasicGroup").contains(type.optString("@type")))return;chats.put(id,o.optString("title"));StringBuilder b=new StringBuilder();for(var e:chats.entrySet())b.append(e.getKey()).append(" | ").append(e.getValue()).append("\n");events.chats(b.toString());}
  if(t.equals("updateNewMessage")&&ready&&!closing){JSONObject m=o.optJSONObject("message");if(m==null||m.optBoolean("is_outgoing")||m.optJSONObject("scheduling_state")!=null||m.optJSONObject("forward_info")!=null)return;long chat=m.optLong("chat_id"),msg=m.optLong("id"),date=m.optLong("date")*1000L;if(!allowed.contains(chat))return;JSONObject c=m.optJSONObject("content");if(c==null||!"messageText".equals(c.optString("@type")))return;JSONObject txt=c.optJSONObject("text");JSONObject reply=m.optJSONObject("reply_to");long replyChat=0,replyMessage=0;if(reply!=null&&"messageReplyToMessage".equals(reply.optString("@type"))){replyChat=reply.optLong("chat_id");if(replyChat==0)replyChat=chat;replyMessage=reply.optLong("message_id");}if(txt!=null&&chat!=0&&msg>0&&date>0)events.signal(chat,msg,date,replyChat,replyMessage,txt.optString("text",""));}
 }
 private long lastVerification=0;
 void verifyChats(Set<Long> ids){
  long now=android.os.SystemClock.elapsedRealtime();if(!ready||now-lastVerification<10_000&&lastVerification!=0)return;lastVerification=now;
  for(long id:ids)if(!chats.containsKey(id))request(obj("getChat","chat_id",id,"@extra","listChat"));
 }
 void listChats(){if(ready)request(obj("loadChats","chat_list",obj("chatListMain"),"limit",50,"@extra","loadChats"));}
 void phone(String value){if(state.equals("authorizationStateWaitPhoneNumber")&&value.matches("\\+[0-9]{7,15}"))request(obj("setAuthenticationPhoneNumber","phone_number",value));else events.status("Numéro international attendu, ou état incorrect");}
 void code(String value){if(state.equals("authorizationStateWaitCode")&&value.matches("[0-9]{3,10}"))request(obj("checkAuthenticationCode","code",value));else events.status("Code ou état incorrect");}
 void password(String value){if(state.equals("authorizationStateWaitPassword")&&!value.isEmpty())request(obj("checkAuthenticationPassword","password",value));else events.status("Mot de passe ou état incorrect");}
 synchronized void close(){ready=false;closing=true;if(running&&client>0)request(obj("close"));else if(!running)closing=false;}
 synchronized void logout(){ready=false;if(running&&client>0)request(obj("logOut"));else events.status("Connecter la session avant de la révoquer");}
 private String dbKey()throws Exception{
  String alias="riko_tdlib_wrap_v1";KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  var prefs=app.getSharedPreferences("tdlib_key",Context.MODE_PRIVATE);String stored=prefs.getString("wrapped",null),iv=prefs.getString("iv",null);
  if(stored!=null){
   if(iv==null||!ks.containsAlias(alias))throw new IllegalStateException("Missing key");
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,(SecretKey)ks.getKey(alias,null),new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
   return Base64.encodeToString(c.doFinal(Base64.decode(stored,Base64.NO_WRAP)),Base64.NO_WRAP);
  }
  if(ks.containsAlias(alias)||new File(app.getFilesDir(),"tdlib/db.sqlite").exists())throw new IllegalStateException("Unexpected existing state");
  KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
  SecretKey key=gen.generateKey();byte[] raw=new byte[32];new SecureRandom().nextBytes(raw);
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key);
  if(!prefs.edit().putString("wrapped",Base64.encodeToString(cipher.doFinal(raw),Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).commit())throw new IllegalStateException("Key persistence failed");
  String out=Base64.encodeToString(raw,Base64.NO_WRAP);Arrays.fill(raw,(byte)0);return out;
 }
}
