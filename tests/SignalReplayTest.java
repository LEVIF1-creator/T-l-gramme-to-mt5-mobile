package fr.levif.rikomobile;
import java.util.*;
import static fr.levif.rikomobile.SignalReplay.Outcome.*;
public final class SignalReplayTest{
 static SignalReplay.Message m(long chat,long id,long t,long target,String text){return new SignalReplay.Message(chat,id,t,target>0?chat:0,target,text);}
 public static void main(String[] args){
  String market="BUY XAUUSD 3000\nSL 2990\nTP 3050";
  String pending="BUY LIMIT XAUUSD 2990\nSL 2980\nTP 3050";
  var rows=SignalReplay.run(List.of(m(-100,1,1,0,market),m(-100,1,2,0,market),m(-200,1,3,0,market),m(-100,2,4,1,"SL BE"),m(-100,3,5,999,"CLOSE"),m(-100,4,6,0,pending),m(-100,5,7,4,"CLOSE"),m(-100,6,8,0,"CLOSE"),m(-100,7,9,0,"+60 pips"),m(-100,8,10,1,"CANCEL")),Set.of(-100L),Set.of("XAUUSD"));
  var expected=List.of(MARKET_CANDIDATE,DUPLICATE,WRONG_CHAT,MANAGEMENT_CANDIDATE,UNKNOWN_TARGET,PENDING_UNSUPPORTED,UNKNOWN_TARGET,REVIEW,IGNORED,REVIEW);
  if(!rows.stream().map(SignalReplay.Row::outcome).toList().equals(expected))throw new AssertionError(rows);
  try{SignalReplay.run(List.of(m(-100,1,2,0,market),m(-100,2,1,0,market)),Set.of(-100L),Set.of("XAUUSD"));throw new AssertionError("Out-of-order history accepted");}catch(IllegalArgumentException expectedError){}
  System.out.println("SignalReplay: 11 checks passed (offline coverage only)");
 }
}
