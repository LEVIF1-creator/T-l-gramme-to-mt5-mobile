package fr.levif.rikomobile;
import java.math.BigDecimal;
import static fr.levif.rikomobile.ExecutionLifecycle.*;

public final class ManagementDispatchTest{
 static int n;
 static void check(boolean b){if(!b)throw new AssertionError("case "+(n+1));n++;}
 public static void main(String[] args){
  var j=new ExecutionDispatcherTest.MemoryJournal();String account=SignalEngine.hash("a");
  var plan=new ManagementPlan.Plan("CLOSE",23,"XAUUSD",null,null,null,"");
  var vol=new BigDecimal("0.03");long now=System.currentTimeMillis();int[] calls={0};
  var r=ManagementDispatch.dispatch(j,account,-100,2,1,now,plan,vol,()->true,id->{calls[0]++;check(j.entries.get(id).state()==State.RESERVED);return new ManagementDispatch.Receipt(ManagementDispatch.Result.MANAGEMENT_CONFIRMED,"23");});
  check(r==ManagementDispatch.Result.MANAGEMENT_CONFIRMED);
  check(j.entries.get(SignalEngine.hash(account+"|-100|2")).state()==State.MANAGEMENT_CONFIRMED);
  check(ManagementDispatch.dispatch(j,account,-100,2,1,now,plan,vol,()->true,id->{calls[0]++;return null;})==ManagementDispatch.Result.DUPLICATE);check(calls[0]==1);
  check(ManagementDispatch.dispatch(j,account,-100,3,1,now,plan,vol,()->false,id->{calls[0]++;return null;})==ManagementDispatch.Result.NOT_SENT);
  check(ManagementDispatch.dispatch(j,account,-100,3,1,now-300001,plan,vol,()->true,id->{calls[0]++;return null;})==ManagementDispatch.Result.NOT_SENT);
  check(calls[0]==1);
  check(ManagementDispatch.dispatch(j,account,-100,3,1,now,plan,vol,()->true,id->new ManagementDispatch.Receipt(ManagementDispatch.Result.MANAGEMENT_CONFIRMED,"99"))==ManagementDispatch.Result.SUBMISSION_UNKNOWN);
  check(j.entries.get(SignalEngine.hash(account+"|-100|3")).state()==State.SUBMISSION_UNKNOWN);
  check(ManagementDispatch.dispatch(j,account,-100,4,1,now,plan,vol,()->true,id->{throw new java.io.IOException();})==ManagementDispatch.Result.SUBMISSION_UNKNOWN);
  System.out.println("ManagementDispatch: "+n+" checks passed");
 }
}
