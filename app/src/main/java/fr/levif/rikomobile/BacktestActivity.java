package fr.levif.rikomobile;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.util.concurrent.*;

/** Completely offline replay: no session, broker bridge, credentials or live order journal. */
public final class BacktestActivity extends Activity {
 private static final int QUOTES=801,SIGNALS=802,MAX_BYTES=16*1024*1024;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private Uri quotes,signals;private TextView files,result;private EditText cash,cost,spread,deviation,currency;private Button run;private LinearLayout root;
 private volatile boolean closed;
 @Override public void onCreate(Bundle state){
  super.onCreate(state);
  ScrollView scroll=new ScrollView(this);root=new LinearLayout(this);root.setOrientation(1);root.setPadding(24,24,24,24);scroll.addView(root);setContentView(scroll);
  text("RIKO — REJEU HISTORIQUE",22);
  text("Simulation locale par instrument. Importer deux CSV UTF-8. Aucun ordre réel, aucune modification de la surveillance.",14);
  text("Cotations : symbol,time_ms,bid,ask\nSignaux : id,time_ms,expiry_ms,symbol,side,type,entry,sl,tp,lots\nHorodatages Unix en millisecondes ; point décimal ; ordre chronologique ; pas de guillemets.",13);
  button("Choisir les cotations CSV",()->choose(QUOTES));button("Choisir les signaux CSV",()->choose(SIGNALS));files=text("Aucun fichier sélectionné",14);
  cash=edit("Valeur monétaire par unité de prix et par lot");cost=edit("Coût aller-retour par lot (0 si aucun)");currency=edit("Devise du résultat (ex. EUR)");
  spread=edit("Spread maximal (unité de prix)");deviation=edit("Écart maximal (unité de prix)");
  run=button("Lancer le backtest local",this::execute);
  result=text("Aucun résultat",14);result.setTextIsSelectable(true);
  text("Chaque signal est rejoué indépendamment. Le total ne représente pas un portefeuille : pas de marge, capital partagé, limites simultanées, swap variable, ni gestion postérieure des messages. Un résultat historique ne garantit aucun rendement.",13);
 }
 private void choose(int code){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,code);}catch(Exception e){result.setText("Sélecteur de fichiers indisponible");}}
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
  super.onActivityResult(requestCode,resultCode,data);
  if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
  if(requestCode==QUOTES)quotes=data.getData();else if(requestCode==SIGNALS)signals=data.getData();else return;
  files.setText("Cotations : "+(quotes==null?"absentes":"sélectionnées")+" / Signaux : "+(signals==null?"absents":"sélectionnés"));
 }
 private String load(Uri uri)throws IOException{
  try(InputStream in=getContentResolver().openInputStream(uri)){
   if(in==null)throw new IOException("Fichier inaccessible");
   ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
   while((n=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new IOException("Interrompu");if(out.size()+n>MAX_BYTES)throw new IOException("Fichier trop volumineux");out.write(buffer,0,n);}
   return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString();
  }
 }
 private BigDecimal value(EditText input){return HistoricalBatch.number(input.getText().toString().strip().replace(',','.'));}
 private void execute(){
  final Uri q=quotes,s=signals;final BigDecimal c,k,sp,dv;final String cur;
  try{
   if(q==null||s==null)throw new IllegalArgumentException("Deux CSV requis");
   c=value(cash);k=value(cost);sp=value(spread);dv=value(deviation);cur=currency.getText().toString().strip().toUpperCase(java.util.Locale.ROOT);
   if(c.signum()<=0||!cur.matches("[A-Z]{3}"))throw new IllegalArgumentException("Valeur monétaire et devise requises");
  }catch(Exception e){result.setText("Données de simulation incomplètes ou invalides");return;}
  run.setEnabled(false);result.setText("Rejeu local en cours…");
  worker.execute(()->{
   String report;
   try{
    var book=HistoricalBatch.quotes(new StringReader(load(q)));
    var rows=HistoricalBatch.signals(new StringReader(load(s)),book.symbol());
    var summary=HistoricalBatch.run(book,rows,c,k,sp,dv);
    StringBuilder b=new StringBuilder("Instrument : "+book.symbol()+"\nCotations : "+book.quotes().size()+"\nSignaux : "+rows.size()+"\nClôturés : "+summary.closed()+"\nPositifs : "+summary.positive()+" ; négatifs : "+summary.negative()+"\nSomme nette des simulations clôturées : "+summary.closedNet().stripTrailingZeros().toPlainString()+" "+cur+"\n\n");
    for(var row:summary.rows()){var r=row.result();b.append(row.id()).append(" | ").append(r.state());if(r.net()!=null)b.append(" | ").append(r.net().stripTrailingZeros().toPlainString()).append(" ").append(cur);b.append('\n');}
    report=b.toString();
   }catch(IllegalArgumentException e){report="Simulation refusée : "+e.getMessage();}catch(Exception e){report="Lecture ou simulation impossible";}
   final String rendered=report;runOnUiThread(()->{if(!closed){result.setText(rendered);run.setEnabled(true);}});
  });
 }
 private TextView text(String value,int size){TextView v=new TextView(this);v.setTextSize(size);v.setText(value);root.addView(v);return v;}
 private EditText edit(String hint){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);root.addView(e);return e;}
 private Button button(String label,Runnable action){Button b=new Button(this);b.setText(label);root.addView(b);b.setOnClickListener(v->action.run());return b;}
 @Override protected void onDestroy(){closed=true;worker.shutdownNow();super.onDestroy();}
}
