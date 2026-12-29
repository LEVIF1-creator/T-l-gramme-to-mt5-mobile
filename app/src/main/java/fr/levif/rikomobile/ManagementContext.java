package fr.levif.rikomobile;

import java.util.*;
import java.util.regex.Pattern;

/** Simulation-only contextual interpretation. A recent explicit reply
 * to a locally accepted opening may give context to the immediately
 * following standalone instruction. Never turns a P/L report into
 * an order, never routes inferred identities to the real sender.
 */
final class ManagementContext {
 private static final long WINDOW_MS=90_000;
 private static final Pattern BE=Pattern.compile("^(?:[+-]?[0-9]+(?:[.,][0-9]+)?\\s*PIPS\\s+)?(?:SL|STOP LOSS)\\s*(?:=+>|->|→|:|=)?\\s*(?:BE|BREAK[ -]?EVEN)[.!]?$");
 private static final Pattern REPORT=Pattern.compile("^\\+?[0-9]+(?:[.,][0-9]+)?\\s+PIPS(?:\\s*[,]?\\s*RR\\s*:\\s*[0-9]+(?:[.,][0-9]+)?)?$");
 private record Opening(long message,long stamp){}
 private record Anchor(long target,long report,long stamp){}
 private final Map<Long,Map<Long,Opening>> openings=new HashMap<>();
 private final Map<Long,Anchor> anchors=new HashMap<>();
 void clear(){openings.clear();anchors.clear();}
 void accepted(long chat,long message,long stamp){
  if(chat==0||message<=0||stamp<=0)return;
  anchors.remove(chat);
  var known=openings.computeIfAbsent(chat,k->new HashMap<>());
  if(known.size()>=256)known.clear();
  known.put(message,new Opening(message,stamp));
 }
 private static String normalized(String raw){
  return raw.toUpperCase(Locale.ROOT).replace("✅"," ").replace("📌"," ").replace("👑"," ").replace("🤝"," ").replaceAll("\\s+"," ").strip();
 }
 long observe(long chat,long message,long stamp,long replyChat,long replyMessage,String raw,ChannelFilter.Decision decision){
  Anchor prior=anchors.remove(chat); // consume on *any* following message
  if(raw==null||decision==null)return 0;
  var known=openings.get(chat);
  if(known==null)return 0;
  String s=normalized(raw);
  if(replyChat==chat&&replyMessage>0&&message>replyMessage&&decision.kind()==ChannelFilter.Kind.IGNORE&&REPORT.matcher(s).matches()){
   Opening opening=known.get(replyMessage);
   if(opening!=null&&stamp>=opening.stamp())anchors.put(chat,new Anchor(replyMessage,message,stamp));
   return 0;
  }
  if(replyChat!=0||replyMessage!=0||prior==null||message<=prior.report()||stamp<prior.stamp()||stamp-prior.stamp()>WINDOW_MS)return 0;
  if(!known.containsKey(prior.target()))return 0;
  if(decision.kind()==ChannelFilter.Kind.PARTIAL&&decision.target()==0)return prior.target();
  if(decision.kind()==ChannelFilter.Kind.REVIEW&&decision.target()==0&&BE.matcher(s).matches())return prior.target();
  return 0;
 }
}
