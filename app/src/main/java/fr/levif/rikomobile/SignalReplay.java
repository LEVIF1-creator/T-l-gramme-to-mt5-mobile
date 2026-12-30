package fr.levif.rikomobile;
import java.util.*;

/** Offline replay of message coverage, not a financial backtest.
 * No broker, network, credentials, or execution interface.
 */
final class SignalReplay {
 enum Outcome { MARKET_CANDIDATE, PENDING_UNSUPPORTED, MANAGEMENT_CANDIDATE, REVIEW, IGNORED, DUPLICATE, UNKNOWN_TARGET, WRONG_CHAT }
 record Message(long chat,long id,long receivedAt,long replyChat,long replyId,String text){}
 record Row(long id,Outcome outcome){}
 record Key(long chat,long id){}
 static List<Row> run(List<Message> messages,Set<Long> allowedChats,Set<String> symbols){
  if(messages.size()>20000)throw new IllegalArgumentException("Invalid replay bounds");
  Set<Key> seen=new HashSet<>(),openings=new HashSet<>();
  List<Row> results=new ArrayList<>();
  long last=0;
  for(Message m:messages){
   if(m.receivedAt()<=0||m.receivedAt()<last)throw new IllegalArgumentException("Chronological timestamps required");
   last=m.receivedAt();
   Outcome out;
   Key key=new Key(m.chat(),m.id());
   if(!allowedChats.contains(m.chat()))out=Outcome.WRONG_CHAT;
   else if(!seen.add(key))out=Outcome.DUPLICATE;
   else {
    var d=ChannelFilter.classify(m.chat(),m.id(),m.replyChat(),m.replyId(),m.text(),symbols);
    out=switch(d.kind()){
     case IGNORE -> Outcome.IGNORED;
     case REVIEW -> Outcome.REVIEW;
     case OPEN -> {
      if(!d.command().opening().type().equals("MARKET"))yield Outcome.PENDING_UNSUPPORTED;
      openings.add(key);yield Outcome.MARKET_CANDIDATE;
     }
     default -> {
      if(d.target()<=0)yield Outcome.REVIEW;
      if(!openings.contains(new Key(m.chat(),d.target())))yield Outcome.UNKNOWN_TARGET;
      if(d.command()!=null&&d.command().kind()==SignalCommand.Kind.CANCEL)yield Outcome.REVIEW;
      yield Outcome.MANAGEMENT_CANDIDATE;
     }
    };
   }
   results.add(new Row(m.id(),out));
  }
  return List.copyOf(results);
 }
 private SignalReplay(){}
}
