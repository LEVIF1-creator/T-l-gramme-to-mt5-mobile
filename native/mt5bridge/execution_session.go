package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "sync"
 "time"
)

// Candidate session boundary, exercised with a fake broker. Production
// activation is intentionally unavailable until on-device qualification.
// No credential is stored in this layer.
type executionSession struct {
 mu sync.Mutex
 ctx context.Context
 cancel context.CancelFunc
 client tradeClient
 binding demoBinding
 seen map[string]bool
 busy,stopped bool
}
func newExecutionSession(c tradeClient,b demoBinding)*executionSession{
 ctx,cancel:=context.WithCancel(context.Background())
 return &executionSession{ctx:ctx,cancel:cancel,client:c,binding:b,seen:map[string]bool{}}
}
func(s *executionSession) stop(){
 s.mu.Lock();defer s.mu.Unlock()
 s.stopped=true;s.cancel()
}
func(s *executionSession) submit(i tradeIntent)(tradeOutcome,error){
 refused:=tradeOutcome{state:"NOT_SENT"}
 s.mu.Lock()
 if s.stopped||s.busy||s.seen[i.sourceID]||len(s.seen)>=20000{
  s.mu.Unlock();return refused,errors.New("stopped, busy, duplicate or journal capacity reached")
 }
 s.seen[i.sourceID]=true;s.busy=true
 ctx,cancel:=context.WithTimeout(s.ctx,25*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 o,err:=brokerExecute(ctx,s.client,s.binding,i)
 if o.state=="SUBMISSION_UNKNOWN"{s.stop()}
 return o,err
}

type wireIntent struct{
 Action string `json:"action"`
 Side string `json:"side"`
 Kind string `json:"kind"`
 Symbol string `json:"symbol"`
 SourceID string `json:"source_id"`
 Ticket int64 `json:"ticket"`
 Volume float64 `json:"volume"`
 Entry float64 `json:"entry"`
 SL float64 `json:"sl"`
 TP float64 `json:"tp"`
 Timestamp int64 `json:"timestamp"`
}
func(w wireIntent) intent()tradeIntent{
 return tradeIntent{action:w.Action,side:w.Side,kind:w.Kind,symbol:w.Symbol,sourceID:w.SourceID,ticket:w.Ticket,volume:w.Volume,entry:w.Entry,sl:w.SL,tp:w.TP,timestamp:time.UnixMilli(w.Timestamp)}
}
type executionReceipt struct{
 State string `json:"state"`
 Ticket int64 `json:"ticket"`
 Retcode int `json:"retcode"`
}

// Only the capability gate is exported to Android in this candidate.
// Qualification cannot be achieved by toggling a preference or guessing a
// broker's account type. A future release must bind a qualified live session.
func ExecutionCapability()string{
 return "LOCKED_PENDING_BROKER_AND_DEVICE_QUALIFICATION"
}

// Encode the same response contract used by the future mobile sender.
// No credentials or raw broker replies appear in this contract.
func(s *executionSession) submitJSON(raw string)(string,error){
 var w wireIntent
 if len(raw)>4096||json.Unmarshal([]byte(raw),&w)!=nil{return "",errors.New("invalid execution request")}
 o,err:=s.submit(w.intent())
 if err!=nil&&o.state==""{o.state="NOT_SENT"}
 b,e:=json.Marshal(executionReceipt{State:o.state,Ticket:o.ticket,Retcode:o.retcode})
 return string(b),e
}
