package fr.levif.rikomobile;

import java.math.BigDecimal;
import java.util.Objects;

/** Structured, immutable local ticket. No brokerage connection or order placement. */
public record OrderDraft(SignalEngine.Signal signal, BigDecimal volume, long receivedAt) {
    public static final long TTL_MS=300_000;
    public OrderDraft {
        Objects.requireNonNull(signal); Objects.requireNonNull(volume);
        if(receivedAt<=0) throw new IllegalArgumentException("Horodatage invalide");
        volume=SignalEngine.lot(volume.toPlainString());
        var validated=SignalEngine.parse(signal.side()+" "+(signal.type().equals("MARKET")?"":signal.type()+" ")+signal.symbol()+" "+SignalEngine.fmt(signal.entry())+"\nSL "+SignalEngine.fmt(signal.sl())+"\nTP "+SignalEngine.fmt(signal.tp()),java.util.Set.of(signal.symbol()));
        if(!validated.ok()||!validated.signal().canonical().equals(signal.canonical()))throw new IllegalArgumentException("Signal non canonique");
    }
    public boolean usable(long now){return SignalEngine.fresh(now,receivedAt,TTL_MS);}
    public String id(){return SignalEngine.hash(signal.canonical()+"|"+receivedAt+"|"+SignalEngine.fmt(volume));}
    public String display(){return signal.ticket(volume);}
    public enum Field { SYMBOL, SIDE, TYPE, ENTRY, SL, TP, VOLUME }
    public String field(Field f){return switch(f){
        case SYMBOL -> signal.symbol();case SIDE -> signal.side();case TYPE -> signal.type();
        case ENTRY -> SignalEngine.fmt(signal.entry());case SL -> SignalEngine.fmt(signal.sl());case TP -> SignalEngine.fmt(signal.tp());case VOLUME -> SignalEngine.fmt(volume);
    };}
    public record Assessment(boolean eligible,String reason,BigDecimal indicativePrice){}
    /** Offline quote check, never a promise of execution. Tolerances are explicit, not inferred. */
    public Assessment assess(BigDecimal bid,BigDecimal ask,BigDecimal maxSpread,BigDecimal maxDeviation,long now){
        if(!usable(now))return new Assessment(false,"Ticket expiré",null);
        if(bid==null||ask==null||maxSpread==null||maxDeviation==null||bid.signum()<=0||ask.compareTo(bid)<0||maxSpread.signum()<0||maxDeviation.signum()<0)return new Assessment(false,"Cotation ou tolérance invalide",null);
        if(ask.subtract(bid).compareTo(maxSpread)>0)return new Assessment(false,"Spread supérieur à la tolérance",null);
        boolean buy=signal.side().equals("BUY"); BigDecimal current=buy?ask:bid,entry=signal.entry();
        String type=signal.type();
        if(type.equals("MARKET")&&current.subtract(entry).abs().compareTo(maxDeviation)>0)return new Assessment(false,"Écart au prix du signal trop élevé",current);
        if(type.equals("LIMIT")&&(buy?entry.compareTo(ask)>=0:entry.compareTo(bid)<=0))return new Assessment(false,"Ordre LIMIT du mauvais côté du marché",entry);
        if(type.equals("STOP")&&(buy?entry.compareTo(ask)<=0:entry.compareTo(bid)>=0))return new Assessment(false,"Ordre STOP du mauvais côté du marché",entry);
        BigDecimal price=type.equals("MARKET")?current:entry;
        if(buy?signal.sl().compareTo(price)>=0||signal.tp().compareTo(price)<=0:signal.tp().compareTo(price)>=0||signal.sl().compareTo(price)<=0)return new Assessment(false,"SL/TP incompatibles avec le prix indicatif",price);
        // A market trade closes on the opposite quote; reject already crossed protection levels.
        if(type.equals("MARKET")&&(buy?signal.sl().compareTo(bid)>=0||signal.tp().compareTo(bid)<=0:signal.sl().compareTo(ask)<=0||signal.tp().compareTo(ask)>=0))return new Assessment(false,"Protection déjà franchie au cours de clôture",price);
        return new Assessment(true,"Contrôles locaux réussis — aucun ordre transmis",price);
    }
}
