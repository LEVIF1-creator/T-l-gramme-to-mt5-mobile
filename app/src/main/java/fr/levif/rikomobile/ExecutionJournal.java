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
 ExecutionJournal(Context app){super(app.getApplicationContext(),"execution_journal.db",null,1);}
 @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE execution (id TEXT PRIMARY KEY NOT NULL, account TEXT NOT NULL, state TEXT NOT NULL, ticket TEXT NOT NULL, volume TEXT NOT NULL, updated INTEGER NOT NULL)");}
 @Override public void onUpgrade(SQLiteDatabase db,int from,int to){throw new IllegalStateException("Unsupported journal migration");}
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
 boolean hasUnresolved(String account){
  try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM execution WHERE account=? AND state IN (?,?,?) LIMIT 1",new String[]{account,State.RESERVED.name(),State.SUBMISSION_UNKNOWN.name(),State.ACKNOWLEDGED.name()})){return c.moveToFirst();}
 }
 /** Called before any future executor starts; outstanding reservations become uncertain. */
 int recoverInterrupted(){ContentValues v=new ContentValues();v.put("state",State.SUBMISSION_UNKNOWN.name());v.put("updated",System.currentTimeMillis());return getWritableDatabase().update("execution",v,"state=?",new String[]{State.RESERVED.name()});}
}
