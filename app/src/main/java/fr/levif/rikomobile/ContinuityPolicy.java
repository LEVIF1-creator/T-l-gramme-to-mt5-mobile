package fr.levif.rikomobile;
/** Pure policy: persistent user intent is separate from runtime admission. */
final class ContinuityPolicy {
 static boolean restart(boolean wanted,boolean notifications){return wanted&&notifications;}
 static boolean restore(boolean wanted,boolean service,boolean authenticated,boolean online,boolean sourcesVerified){return wanted&&service&&authenticated&&online&&sourcesVerified;}
 static long retryDelay(int failures){return 60_000L << Math.min(3,Math.max(0,failures));}
 private ContinuityPolicy(){}
}
