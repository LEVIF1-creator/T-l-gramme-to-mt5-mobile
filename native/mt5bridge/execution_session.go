package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "sync"
 "strconv"
 "github.com/voorz/mtapi"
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
 freshRead freshPositionReader
 freshManage freshManagementClient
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
 if liveExecutionQualified{return "QUALIFIED"}
 return "LOCKED_PENDING_BROKER_AND_DEVICE_QUALIFICATION"
}

// Encode the same response contract used by the future mobile sender.
// No credentials or raw broker replies appear in this contract.
func(s *executionSession) submitJSON(raw string)(string,error){
 var w wireIntent
 if len(raw)>4096||json.Unmarshal([]byte(raw),&w)!=nil{return "",errors.New("invalid execution request")}
 if w.Action!="OPEN"{return "",errors.New("management requires the owned-position interface")}
 o,err:=s.submit(w.intent())
 if err!=nil&&o.state==""{o.state="NOT_SENT"}
 b,e:=json.Marshal(executionReceipt{State:o.state,Ticket:o.ticket,Retcode:o.retcode})
 return string(b),e
}

// A production transport candidate, kept inaccessible until independent
// qualification. Never change this gate based on a user-selected mode label.
const liveExecutionQualified = false

var activeExecution struct{
 mu sync.Mutex
 epoch uint64
 session *executionSession
 close func()
}

// StartExecution accepts an explicitly bound account and policy. The public
// build is locked; the code below is a candidate, not an attested broker API.
func StartExecution(login,password,server,endpoint,group,policy string)(string,error){
 if !liveExecutionQualified{return "",errors.New("live execution not qualified")}
 var p struct{
  MaxLots float64 `json:"max_lots"`
  MaxSpread float64 `json:"max_spread"`
  MaxDeviation float64 `json:"max_deviation"`
  DeviationPoints uint32 `json:"deviation_points"`
  Execution string `json:"execution"`
 }
 if len(policy)>2048||json.Unmarshal([]byte(policy),&p)!=nil||group==""||!positive(p.MaxLots)||!positive(p.MaxSpread)||!positive(p.MaxDeviation)||p.DeviationPoints==0{return "",errors.New("explicit account and limits required")}
 cfg,err:=config(login,password,server,endpoint,"REAL_READ_ONLY")
 if err!=nil{return "",err}
 switch p.Execution{case "MARKET":cfg.Execution=mtapi.ExecutionMarket;case "INSTANT":cfg.Execution=mtapi.ExecutionInstant;default:return "",errors.New("explicit execution mode required")}
 // Reserve an epoch before dialing; a STOP during authentication must
 // invalidate the candidate rather than allow it to start afterwards.
 activeExecution.mu.Lock()
 if activeExecution.session!=nil{activeExecution.mu.Unlock();return "",errors.New("session already armed")}
 activeExecution.epoch++
 epoch:=activeExecution.epoch
 activeExecution.mu.Unlock()
 ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
 c,err:=mtapi.Dial(ctx,cfg)
 if err!=nil{return "",errors.New("broker authentication failed")}
 a,err:=c.Account(ctx)
 b:=demoBinding{login:int64(cfg.Login),server:cfg.Server,group:group,maxLots:p.MaxLots,maxSpread:p.MaxSpread,maxDeviation:p.MaxDeviation,deviationPoints:p.DeviationPoints,verified:true}
 if err!=nil||!verifyAccount(a,cfg)||!accountMatches(a,b){c.Close();return "",errors.New("account or group mismatch")}
 session:=newExecutionSession(c,b)
 session.freshRead=func(ctx context.Context)(positionReader,func(),error){
  reader,err:=mtapi.Dial(ctx,cfg)
  if err!=nil{return nil,nil,err}
  return reader,func(){reader.Close()},nil
 }
 session.freshManage=func(ctx context.Context)(managementClient,func(),error){
  reader,err:=mtapi.Dial(ctx,cfg)
  if err!=nil{return nil,nil,err}
  return reader,func(){reader.Close()},nil
 }
 activeExecution.mu.Lock()
 if activeExecution.epoch!=epoch||activeExecution.session!=nil{
  activeExecution.mu.Unlock();session.stop();c.Close();return "",errors.New("activation canceled")
 }
 activeExecution.session=session
 activeExecution.close=func(){c.Close()}
 activeExecution.mu.Unlock()
 return strconv.FormatUint(epoch,10),nil
}

// SubmitExecution uses only a currently armed session token. Credentials
// never travel in an individual order request. No fallback or automatic retry.
func SubmitExecution(token,raw string)(string,error){
 if !liveExecutionQualified{return "",errors.New("live execution not qualified")}
 s,e:=activeSession(token)
 if e!=nil{return "",e}
 return s.submitJSON(raw)
}
func activeSession(token string)(*executionSession,error){
 activeExecution.mu.Lock()
 defer activeExecution.mu.Unlock()
 s:=activeExecution.session
 if s==nil||token!=strconv.FormatUint(activeExecution.epoch,10){return nil,errors.New("execution session inactive")}
 return s,nil
}

// StopExecution invalidates admission immediately. Closing the socket may
// take longer; an order already transmitted can still have executed.
func StopExecution(){
 activeExecution.mu.Lock()
 activeExecution.epoch++
 s,closeFn:=activeExecution.session,activeExecution.close
 activeExecution.session=nil;activeExecution.close=nil
 if s!=nil{s.stop()}
 activeExecution.mu.Unlock()
 if closeFn!=nil{go closeFn()}
}
