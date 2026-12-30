package fr.levif.rikomobile;
import java.util.Set;
import java.math.BigDecimal;
public final class EditedSignalTest{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 static SignalEngine.Signal parse(String s){return SignalEngine.parse(s,Set.of("XAUUSD","EURUSD")).signal();}
 public static void main(String[] args){
  var original=parse("BUY XAUUSD 3000\nSL 2990\nTP 3050");
  var next=parse("BUY XAUUSD 3000\nSL 2995\nTP 3050");
  var change=EditedSignal.compare(original.canonical(),next);
  check(change!=null&&change.sl().compareTo(new BigDecimal("2995"))==0&&change.tp()==null);
  check(EditedSignal.compare(next.canonical(),next).sl()==null);
  check(EditedSignal.compare(original.canonical(),parse("BUY XAUUSD 3001\nSL 2990\nTP 3050"))==null);
  check(EditedSignal.compare(original.canonical(),parse("SELL XAUUSD 3000\nSL 3010\nTP 2950"))==null);
  check(EditedSignal.compare(original.canonical(),parse("BUY LIMIT XAUUSD 3000\nSL 2990\nTP 3050"))==null);
  check(EditedSignal.compare(original.canonical(),parse("BUY EURUSD 3000\nSL 2990\nTP 3050"))==null);
  String account=SignalEngine.hash("test");
  long now=System.currentTimeMillis();
  check(!EditedSignal.id(account,-100,1,now).equals(SignalEngine.hash(account+"|-100|1")));
  var j=new ExecutionDispatcherTest.MemoryJournal();
  var plan=new ManagementPlan.Plan("MODIFY",23,"XAUUSD",null,new BigDecimal("2995"),new BigDecimal("3050"),"");
  int[] calls={0};
  var r=ManagementDispatch.dispatchRevision(j,account,-100,1,now,plan,new BigDecimal(".01"),()->true,id->{calls[0]++;return new ManagementDispatch.Receipt(ManagementDispatch.Result.MANAGEMENT_CONFIRMED,"23");});
  check(r==ManagementDispatch.Result.MANAGEMENT_CONFIRMED);
  check(ManagementDispatch.dispatchRevision(j,account,-100,1,now,plan,new BigDecimal(".01"),()->true,id->{calls[0]++;return null;})==ManagementDispatch.Result.DUPLICATE&&calls[0]==1);
  check(ManagementDispatch.dispatchRevision(j,account,-100,1,now-300001,plan,new BigDecimal(".01"),()->true,id->{calls[0]++;return null;})==ManagementDispatch.Result.NOT_SENT&&calls[0]==1);
  System.out.println("EditedSignal: "+n+" checks passed — synthetic broker");
 }
}
