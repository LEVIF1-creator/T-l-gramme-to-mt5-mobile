package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Set;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

/** Offline test: actual parser, draft, dispatcher, plan and journal transitions.
 * The broker is simulated; this proves neither transport nor execution on a real account.
 */
public final class EssentialCopyCycleTest {
 static final long CHAT=-100;
 static final Set<String> SYMBOLS=Set.of("XAUUSD");
 static int checks;
 static BigDecimal d(String x){return new BigDecimal(x);}
 static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
 static ChannelFilter.Decision message(String raw,long id,long target){return ChannelFilter.classify(CHAT,id,target>0?CHAT:0,target,raw,SYMBOLS);}
 static final class FakePosition {
  long ticket=23; String side;
  BigDecimal entry,sl,tp,volume;
  int submissions;
  boolean open;
  ExecutionDispatcher.Receipt open(OrderDraft draft){
   if(open)throw new AssertionError("Duplicate position");
   side=draft.signal().side();entry=draft.signal().entry();sl=draft.signal().sl();tp=draft.signal().tp();volume=draft.volume();open=true;submissions++;
   return new ExecutionDispatcher.Receipt(ExecutionDispatcher.Result.ACKNOWLEDGED,Long.toString(ticket));
  }
  ManagementPlan.Evidence evidence(){return open?new ManagementPlan.Evidence(ticket,"XAUUSD",side,entry,volume,sl,tp,true,d(".01"),d(".01")):null;}
  ManagementDispatch.Receipt manage(ManagementPlan.Plan plan){
   if(!open||plan.ticket()!=ticket)throw new AssertionError("Wrong position");
   submissions++;
   switch(plan.action()){
    case "MODIFY","BREAK_EVEN" -> {sl=plan.sl();tp=plan.tp();}
    case "PARTIAL" -> volume=volume.subtract(plan.volume());
    case "CLOSE" -> {volume=BigDecimal.ZERO;open=false;}
    default -> throw new AssertionError("Unsupported action");
   }
   return new ManagementDispatch.Receipt(ManagementDispatch.Result.MANAGEMENT_CONFIRMED,Long.toString(ticket));
  }
 }
 static void cycle(String side){
  String account=SignalEngine.hash("synthetic/"+side);long now=System.currentTimeMillis();
  var j=new ExecutionDispatcherTest.MemoryJournal();var broker=new FakePosition();
  String stop=side.equals("BUY")?"2990":"3010",take=side.equals("BUY")?"3050":"2950";
  var cmd=message("XAUUSD "+side+" 3000\nSL "+stop+"\nTP "+take,1,0);
  check(cmd.kind()==ChannelFilter.Kind.OPEN,"opening parsed "+side);
  var draft=new OrderDraft(cmd.command().opening(),d(".03"),now);
  var dispatcher=new ExecutionDispatcher(j,(e,dr)->{
   check(e.state()==State.RESERVED,"reservation before send");
   return broker.open(dr);
  });
  dispatcher.arm();
  check(dispatcher.submit(account,CHAT,1,draft,now)==ExecutionDispatcher.Result.ACKNOWLEDGED,"opening acknowledged");
  String id=create(account,CHAT,1,draft).id();
  check(j.entries.get(id).state()==State.ACKNOWLEDGED,"ACK is not OPEN");
  check(broker.evidence()!=null&&broker.sl.compareTo(d(stop))==0&&broker.tp.compareTo(d(take))==0,"SL TP retained");
  j.advance(id,account,Evidence.BROKER_OPEN,"23");
  check(j.entries.get(id).state()==State.OPEN,"open evidence recorded");
  check(dispatcher.submit(account,CHAT,1,draft,now)==ExecutionDispatcher.Result.DUPLICATE&&broker.submissions==1,"no duplicate");
  String newTake=side.equals("BUY")?"3060":"2940";
  String[] commands={"TP "+newTake,"SL BE","Take partial profits now","CLOSE"};
  String[] actions={"MODIFY","BREAK_EVEN","PARTIAL","CLOSE"};
  for(int n=0;n<commands.length;n++){
   long msg=n+2;
   var decision=message(commands[n],msg,1);
   var plan=ManagementPlan.plan(decision,broker.evidence(),d(".5"),d(".01"),d(".01"));
   check(plan.allowed()&&plan.action().equals(actions[n]),"plan "+actions[n]);
   int before=broker.submissions;
   var result=ManagementDispatch.dispatch(j,account,CHAT,msg,1,System.currentTimeMillis(),plan,broker.volume,()->true,key->broker.manage(plan));
   check(result==ManagementDispatch.Result.MANAGEMENT_CONFIRMED,"management confirmed "+actions[n]);
   check(j.entries.get(SignalEngine.hash(account+"|"+CHAT+"|"+msg)).state()==State.MANAGEMENT_CONFIRMED,"management journal "+actions[n]);
   if(n==0)check(broker.tp.compareTo(d(newTake))==0&&broker.sl.compareTo(d(stop))==0,"TP modified, SL unchanged");
   if(n==1)check(broker.sl.compareTo(broker.entry)==0,"break-even uses entry");
   if(n==2)check(broker.volume.compareTo(d(".02"))==0,"partial honors lot step");
   if(n==3){check(!broker.open&&broker.volume.signum()==0,"closed");j.advance(id,account,Evidence.BROKER_CLOSED,"23");}
   check(ManagementDispatch.dispatch(j,account,CHAT,msg,1,System.currentTimeMillis(),plan,d(".03"),()->true,key->broker.manage(plan))==ManagementDispatch.Result.DUPLICATE&&broker.submissions==before+1,"management no duplicate");
  }
  check(j.entries.get(id).state()==State.CLOSED&&broker.submissions==5,"full lifecycle");
  check(!ManagementPlan.plan(message("CLOSE",7,1),broker.evidence(),null,null,null).allowed(),"closed target refused");
  check(!ManagementPlan.plan(message("SL BE",8,0),null,null,null,null).allowed(),"ambiguous target refused");
  dispatcher.stop();
  check(dispatcher.submit(account,CHAT,9,draft,now)==ExecutionDispatcher.Result.NOT_ARMED,"STOP");
 }
 public static void main(String[] args){cycle("BUY");cycle("SELL");System.out.println("EssentialCopyCycle: "+checks+" checks passed — synthetic broker only");}
}
