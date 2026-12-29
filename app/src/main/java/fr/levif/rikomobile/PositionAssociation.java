package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.*;

/** Resolves management instructions only from confirmed account-bound
 * position evidence, never from Telegram's profit reports or a guessed ticket.
 * No trade sender. Unlinked messages require exactly one candidate AND an
 * explicit policy enabling that fallback.
 */
final class PositionAssociation {
 record Position(String account,long chat,long openingMessage,long ticket,String symbol,
                 BigDecimal entry,BigDecimal volume,BigDecimal sl,BigDecimal tp,boolean confirmed) {
  Position {
   Objects.requireNonNull(account);Objects.requireNonNull(symbol);Objects.requireNonNull(entry);
   Objects.requireNonNull(volume);Objects.requireNonNull(sl);Objects.requireNonNull(tp);
   if(!account.matches("[a-f0-9]{64}")||chat==0||openingMessage<=0||ticket<=0||entry.signum()<=0||volume.signum()<=0)throw new IllegalArgumentException("Invalid position");
  }
 }
 record Match(Position position,String reason){boolean ok(){return position!=null;}}
 static Match resolve(String account,long chat,long target,List<Position> positions,boolean allowSingleUnlinked){
  if(target<=0&&!allowSingleUnlinked)return new Match(null,"Référence au signal original requise");
  var candidates=positions.stream().filter(p->p.confirmed()&&p.account().equals(account)&&p.chat()==chat&&(target<=0||p.openingMessage()==target)).toList();
  if(candidates.size()!=1)return new Match(null,"Position absente ou ambiguë");
  return new Match(candidates.get(0),"Position confirmée");
 }
 static BigDecimal breakEven(Position position){return position.entry();}
 // Returns only an explicitly configured fraction, rounded down to the
 // broker's step. Never closes the full position or leaves a subminimum lot.
 static Optional<BigDecimal> partialVolume(Position p,BigDecimal fraction,BigDecimal minimum,BigDecimal step){
  if(fraction==null||minimum==null||step==null||fraction.signum()<=0||fraction.compareTo(BigDecimal.ONE)>=0||minimum.signum()<=0||step.signum()<=0)return Optional.empty();
  if(p.volume().remainder(step).signum()!=0)return Optional.empty();
  BigDecimal close=p.volume().multiply(fraction).divide(step,0,java.math.RoundingMode.DOWN).multiply(step);
  return close.compareTo(minimum)>=0&&p.volume().subtract(close).compareTo(minimum)>=0?Optional.of(close):Optional.empty();
 }
 private PositionAssociation(){}
}
