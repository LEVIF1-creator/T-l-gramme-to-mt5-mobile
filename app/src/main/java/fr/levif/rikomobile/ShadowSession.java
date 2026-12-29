package fr.levif.rikomobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.math.BigDecimal;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Automatic read-only preflight of fresh Telegram signals on the selected account.
 * No order sender. Investor credentials are only held in process memory until STOP.
 * At most one network check in flight; no backlog or retries.
 */
final class ShadowSession {
 private static ShadowSession instance;
 static synchronized ShadowSession get(Context c){
  if(instance==null)instance=new ShadowSession(c.getApplicationContext());
  return instance;
 }
 private final Context app;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private record Binding(String login,String password,String server,String host,String mode,BigDecimal spread,BigDecimal deviation){}
 private Binding binding;
 private long generation;
 private boolean busy;
 private ShadowSession(Context c){app=c;}
 boolean armed(){return binding!=null;}
 boolean arm(String login,String password,String server,String host,String mode,BigDecimal spread,BigDecimal deviation){
  if(!MonitorSession.get(app).active()||login.isBlank()||password.isEmpty()||server.isBlank()||host.isBlank()||(!mode.equals("DEMO")&&!mode.equals("REAL_READ_ONLY"))||spread.signum()<0||deviation.signum()<0)return false;
  generation++;binding=new Binding(login,password,server,host,mode,spread,deviation);
  Store.log(app,"CONTRÔLE AUTOMATIQUE","MT5","Lecture seule activée. Aucun ordre possible.","");
  return true;
 }
 void stop(){generation++;binding=null;}
 void check(long chat,long message,OrderDraft draft){
  if(binding==null)return;
  String source=Long.toString(chat);
  if(busy){Store.log(app,"CONTRÔLE IGNORÉ",source,"Cotation précédente en cours ; aucun ordre.", "");return;}
  if(draft==null||!draft.usable(System.currentTimeMillis()))return;
  Binding b=binding;long token=generation;busy=true;
  worker.submit(()->{
   String state="CONTRÔLE REFUSÉ",detail="Cotation ou identité indisponible ; aucun ordre.";
   try{
    Class<?> bridge=Class.forName("fr.levif.mt5bridge.Mt5bridge");
    var method=bridge.getMethod("quoteSnapshot",String.class,String.class,String.class,String.class,String.class,String.class);
    String brokerSymbol=BrokerSymbols.resolve(b.server(),draft.signal().symbol());
    JSONObject q=new JSONObject((String)method.invoke(null,b.login(),b.password(),b.server(),b.host(),b.mode(),brokerSymbol));
    long now=System.currentTimeMillis();
    if(!q.optBoolean("read_only")||!b.mode().equals(q.optString("profile"))||!brokerSymbol.equals(q.optString("symbol"))||!SignalEngine.fresh(now,q.optLong("received_at"),5000))throw new IllegalStateException();
    var bid=new BigDecimal(q.getString("bid"));var ask=new BigDecimal(q.getString("ask"));
    var a=draft.assess(bid,ask,b.spread(),b.deviation(),now);
    var ref=ObservedSymbolSpec.forSymbol(b.server(),brokerSymbol);
    var referenceRefusal=a.eligible()?ref.flatMap(r->ObservedSymbolSpec.simulationRefusal(r,draft,bid,ask)):java.util.Optional.<String>empty();
    state=a.eligible()&&referenceRefusal.isEmpty()?"CONTRÔLE VALIDÉ":"CONTRÔLE REFUSÉ";
    detail="Message "+message+" : "+draft.signal().symbol()+" → "+brokerSymbol+" | "+referenceRefusal.orElse(a.reason())+" | "+(ref.isPresent()?"Référence manuelle datée ; contrôle non attesté par le serveur. | ":"")+draft.display();
   }catch(Exception|LinkageError ignored){}
   String finalState=state,finalDetail=detail;
   main.post(()->{busy=false;if(token==generation&&binding!=null&&MonitorSession.get(app).active()){
    try{Store.log(app,finalState,source,finalDetail,"");}catch(RuntimeException e){stop();}
   }});
  });
 }
}
