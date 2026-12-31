package fr.levif.rikomobile;
public final class ContinuityPolicyTest {
 public static void main(String[] args){
  int checks=0;
  for(int m=0;m<32;m++){
   boolean a=(m&1)!=0,b=(m&2)!=0,c=(m&4)!=0,d=(m&8)!=0,e=(m&16)!=0;
   if(ContinuityPolicy.restore(a,b,c,d,e)!=(m==31))throw new AssertionError(m);checks++;
  }
  if(ContinuityPolicy.restart(false,true)||ContinuityPolicy.restart(true,false)||!ContinuityPolicy.restart(true,true))throw new AssertionError("STOP");
  if(ContinuityPolicy.retryDelay(0)!=60000||ContinuityPolicy.retryDelay(10)!=480000)throw new AssertionError("backoff");
  System.out.println("Continuity policy: "+(checks+5)+" checks passed; no real trade authorization");
 }
}
