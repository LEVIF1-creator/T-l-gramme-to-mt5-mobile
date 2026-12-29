package fr.levif.rikomobile;

import java.util.Locale;
import java.util.Objects;

/**
 * Exact broker instrument routing. Preserve Telegram's canonical source
 * symbol in the signal and never apply a suffix globally.
 * The XAUUSD.s mapping was confirmed on the user's PUPrime-Live 6 account.
 * Each broker request must independently verify the returned exact symbol.
 */
final class BrokerSymbols {
 static String resolve(String server,String source){
  Objects.requireNonNull(server);
  Objects.requireNonNull(source);
  String canonical=source.strip().toUpperCase(Locale.ROOT);
  if(!canonical.matches("[A-Z][A-Z0-9._-]{2,19}"))throw new IllegalArgumentException("Instrument invalide");
  if(server.strip().equalsIgnoreCase("PUPrime-Live 6")&&(canonical.equals("XAUUSD")||canonical.equals("XAUUSD.S")))return "XAUUSD.s";
  // No suffix guessing or substitution for an unverified instrument.
  return source.strip();
 }
 private BrokerSymbols(){}
}
