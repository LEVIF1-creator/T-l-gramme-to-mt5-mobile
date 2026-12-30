package fr.levif.rikomobile;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

/** Durable isolated order journal. Currently not connected to any broker sender. */
final class ExecutionJournal extends SQLiteOpenHelper implements ExecutionDispatcher.Journal {
 ExecutionJournal(Context app){super(app.getApplicationContext(),"execution_journal.db",null,4);}
 @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE execution (id TEXT PRIMARY KEY NOT NULL, account TEXT NOT NULL, state TEXT NOT NULL, ticket TEXT NOT NULL, volume TEXT NOT NULL, updated INTEGER NOT NULL)");createOpeningContext(db);createManagementContext(db);createEditContext(db);}
 private void createOpeningContext(SQLiteDatabase db){db.execSQL("CREATE TABLE opening_context (id TEXT PRIMARY KEY NOT NULL, account TEXT NOT NULL, chat INTEGER NOT NULL, message INTEGER NOT NULL, symbol TEXT NOT NULL, side TEXT NOT NULL, received INTEGER NOT NULL, UNIQUE(account,chat,message))");}
 private void createManagementContext(SQLiteDatabase db){db.execSQL("CREATE TABLE management_context (id TEXT PRIMARY KEY NOT NULL, account TEXT NOT NULL, opening_id TEXT NOT NULL, chat INTEGER NOT NULL, message INTEGER NOT NULL, target_ticket TEXT NOT NULL, action TEXT NOT NULL)");}
 private void createEditContext(SQLiteDatabase db){db.execSQL("CREATE TABLE opening_edit (id TEXT PRIMARY KEY NOT NULL, canonical TEXT NOT NULL, revision INTEGER NOT NULL)");}
 @Override public void onUpgrade(SQLiteDatabase db,int from,int to){if(to==4&&from>=1&&from<=3){if(from==1)createOpeningContext(db);if(from<=2)createManagementContext(db);createEditContext(db);return;}throw new IllegalStateException("Unsupported journal migration");}
 record EditBaseline(String canonical,long revision){}
 EditBaseline editBaseline(String id){
  try(Cursor c=getReadableDatabase().query("opening_edit",new String[]{"canonical","revision"},"id=?",new String[]{id},null,null,null)){
   return c.moveToFirst()?new EditBaseline(c.getString(0),c.getLong(1)):null;
  }
 }
 boolean claimEdit(String id,EditBaseline old,EditedSignal.Change change,long revision){
  if(old==null||change==null||revision<=old.revision())return false;
  ContentValues v=new ContentValues();v.put("canonical",change.canonical());v.put("revision",revision);
  return getWritableDatabase().update("opening_edit",v,"id=? AND revision=? AND canonical=?",new String[]{id,Long.toString(old.revision()),old.canonical()})==1;
 }
 boolean recordManagement(String account,long chat,long message,OpeningContext opening,ManagementPlan.Plan plan){
  if(!account.equals(opening.account())||chat!=opening.chat())throw new IllegalArgumentException("Management context mismatch");
  return recordManagementId(SignalEngine.hash(account+"|"+chat+"|"+message),account,chat,message,opening,plan);
 }
 boolean recordManagementId(String id,String account,long chat,long message,OpeningContext opening,ManagementPlan.Plan plan){
  if(!account.equals(opening.account())||chat!=opening.chat())throw new IllegalArgumentException("Management context mismatch");
  ContentValues v=new ContentValues();v.put("id",id);v.put("account",account);v.put("opening_id",opening.id());v.put("chat",chat);v.put("message",message);v.put("target_ticket",Long.toString(plan.ticket()));v.put("action",plan.action());
  return getWritableDatabase().insertWithOnConflict("management_context",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
 }
 record OpeningContext(String id,String account,long chat,long message,String symbol,String side,long received){}
 void recordOpening(String account,long chat,long message,OrderDraft draft,String brokerSymbol){
  if(brokerSymbol==null||!brokerSymbol.matches("[A-Za-z0-9._-]{3,32}"))throw new IllegalArgumentException("Invalid broker symbol");
  var e=ExecutionLifecycle.create(account,chat,message,draft);
  ContentValues v=new ContentValues();v.put("id",e.id());v.put("account",account);v.put("chat",chat);v.put("message",message);v.put("symbol",brokerSymbol);v.put("side",draft.signal().side());v.put("received",draft.receivedAt());
  if(getWritableDatabase().insertWithOnConflict("opening_context",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1){
   OpeningContext old=opening(account,chat,message);
   if(old==null||!old.id().equals(e.id())||!old.symbol().equals(brokerSymbol)||!old.side().equals(draft.signal().side()))throw new IllegalStateException("Opening context conflict");
  }else{
   ContentValues baseline=new ContentValues();baseline.put("id",e.id());baseline.put("canonical",draft.signal().canonical());baseline.put("revision",draft.receivedAt());
   getWritableDatabase().insertOrThrow("opening_edit",null,baseline);
  }
 }
 OpeningContext opening(String account,long chat,long message){
  try(Cursor c=getReadableDatabase().query("opening_context",new String[]{"id","symbol","side","received"},"account=? AND chat=? AND message=?",new String[]{account,Long.toString(chat),Long.toString(message)},null,null,null)){
   if(!c.moveToFirst())return null;
   return new OpeningContext(c.getString(0),account,chat,message,c.getString(1),c.getString(2),c.getLong(3));
  }
 }
 Entry entry(String id,String account){return read(getReadableDatabase(),id,account);}
 private ContentValues values(Entry e){ContentValues v=new ContentValues();v.put("id",e.id());v.put("account",e.accountKey());v.put("state",e.state().name());v.put("ticket",e.brokerTicket());v.put("volume",e.volume().toPlainString());v.put("updated",System.currentTimeMillis());return v;}
 public boolean insertValidated(Entry e){if(e.state()!=State.VALIDATED)throw new IllegalArgumentException();return getWritableDatabase().insertWithOnConflict("execution",null,values(e),SQLiteDatabase.CONFLICT_IGNORE)!=-1;}
 Entry read(SQLiteDatabase db,String id,String account){try(Cursor c=db.query("execution",new String[]{"state","ticket","volume"},"id=? AND account=?",new String[]{id,account},null,null,null)){if(!c.moveToFirst())throw new IllegalArgumentException("Unknown order in account");return new Entry(id,account,State.valueOf(c.getString(0)),c.getString(1),new BigDecimal(c.getString(2)));}}
 public Entry advance(String id,String account,Evidence evidence,String ticket){
  SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
  try{Entry old=read(db,id,account);Entry next=ExecutionLifecycle.advance(old,evidence,account,ticket);
   if(db.update("execution",values(next),"id=? AND account=? AND state=?",new String[]{id,account,old.state().name()})!=1)throw new IllegalStateException("Concurrent update");
   db.setTransactionSuccessful();return next;
  }finally{db.endTransaction();}
 }
 /** Export only confirmed openings, not raw Telegram IDs or credentials. */
 org.json.JSONArray confirmedOpeningReferences() throws org.json.JSONException {
  org.json.JSONArray out=new org.json.JSONArray();
  try(Cursor c=getReadableDatabase().rawQuery("SELECT e.id,e.account,e.ticket,e.volume,e.state,o.symbol,o.side,o.received FROM execution e JOIN opening_context o ON e.id=o.id AND e.account=o.account WHERE e.state IN ('OPEN','CLOSED') ORDER BY o.received LIMIT 20001",null)){
   while(c.moveToNext()){
    if(out.length()>=20000)throw new IllegalStateException("Export limit exceeded");
    org.json.JSONObject row=new org.json.JSONObject();
    row.put("source",c.getString(0));row.put("account",c.getString(1));row.put("ticket",c.getString(2));row.put("volume",c.getString(3));row.put("state",c.getString(4));row.put("symbol",c.getString(5));row.put("side",c.getString(6));row.put("received",c.getLong(7));out.put(row);
   }
  }
  return out;
 }
 java.util.List<OpeningContext> openContexts(String account){
  var out=new java.util.ArrayList<OpeningContext>();
  try(Cursor c=getReadableDatabase().rawQuery("SELECT o.id,o.chat,o.message,o.symbol,o.side,o.received FROM opening_context o JOIN execution e ON e.id=o.id AND e.account=o.account WHERE o.account=? AND e.state='OPEN' ORDER BY o.received LIMIT 6",new String[]{account})){
   while(c.moveToNext())out.add(new OpeningContext(c.getString(0),account,c.getLong(1),c.getLong(2),c.getString(3),c.getString(4),c.getLong(5)));
  }
  return out;
 }
 java.util.List<OpeningContext> pendingContexts(String account){
  var out=new java.util.ArrayList<OpeningContext>();
  try(Cursor c=getReadableDatabase().rawQuery("SELECT o.id,o.chat,o.message,o.symbol,o.side,o.received FROM opening_context o JOIN execution e ON e.id=o.id AND e.account=o.account JOIN opening_edit b ON b.id=o.id WHERE o.account=? AND e.state IN ('PENDING','ACKNOWLEDGED') ORDER BY o.received LIMIT 6",new String[]{account})){
   while(c.moveToNext())out.add(new OpeningContext(c.getString(0),account,c.getLong(1),c.getLong(2),c.getString(3),c.getString(4),c.getLong(5)));
  }
  return out;
 }
 boolean hasUnresolved(String account){
  try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM execution WHERE account=? AND state IN (?,?,?,?) LIMIT 1",new String[]{account,State.RESERVED.name(),State.SUBMISSION_UNKNOWN.name(),State.ACKNOWLEDGED.name(),State.FILLED_UNRECONCILED.name()})){return c.moveToFirst();}
 }
 /** Called before any future executor starts; outstanding reservations become uncertain. */
 int recoverInterrupted(){ContentValues v=new ContentValues();v.put("state",State.SUBMISSION_UNKNOWN.name());v.put("updated",System.currentTimeMillis());return getWritableDatabase().update("execution",v,"state=?",new String[]{State.RESERVED.name()});}
}
