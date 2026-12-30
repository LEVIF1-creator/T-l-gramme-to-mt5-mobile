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

// Explicitly armed session boundary; offline tests use a fake broker.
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
 openingsBlocked bool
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
 if s.stopped||s.openingsBlocked||s.busy||s.seen[i.sourceID]||len(s.seen)>=20000{
  s.mu.Unlock();return refused,errors.New("stopped, busy, duplicate or journal capacity reached")
 }
 s.seen[i.sourceID]=true;s.busy=true
 ctx,cancel:=context.WithTimeout(s.ctx,25*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 client:=s.client
 if s.binding.livePilot {
  if s.freshManage==nil{return refused,errors.New("fresh broker connection unavailable")}
  c,closeFn,e:=s.freshManage(ctx);if e!=nil{return refused,errors.New("fresh broker connection unavailable")};defer closeFn();client=c
 }
 o,err:=brokerExecute(ctx,client,s.binding,i)
 if o.state=="SUBMISSION_UNKNOWN"{
  // An uncertain opening permanently closes admission for this session.
  // Retain the authenticated read path; management still requires fresh exact ownership evidence.
  s.mu.Lock();s.openingsBlocked=true;s.mu.Unlock()
 }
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
 OriginalTimestamp int64 `json:"original_timestamp"`
}
func(w wireIntent) intent()tradeIntent{
 return tradeIntent{action:w.Action,side:w.Side,kind:w.Kind,symbol:w.Symbol,sourceID:w.SourceID,ticket:w.Ticket,volume:w.Volume,entry:w.Entry,sl:w.SL,tp:w.TP,timestamp:time.UnixMilli(w.Timestamp),originalTimestamp:time.UnixMilli(w.OriginalTimestamp)}
}
type executionReceipt struct{
 State string `json:"state"`
 Ticket int64 `json:"ticket"`
 Retcode int `json:"retcode"`
 Reason string `json:"reason,omitempty"`
}

// Availability is not broker certification. A user must explicitly arm a bound session.
func ExecutionCapability()string{return "EXPERIMENTAL_LIVE_OPT_IN"}

// Encode the same response contract used by the future mobile sender.
// No credentials or raw broker replies appear in this contract.
func(s *executionSession) submitJSON(raw string)(string,error){
 var w wireIntent
 if len(raw)>4096||json.Unmarshal([]byte(raw),&w)!=nil{return "",errors.New("invalid execution request")}
 if w.Action!="OPEN"{return "",errors.New("management requires the owned-position interface")}
 o,err:=s.submit(w.intent())
 if err!=nil&&o.state==""{o.state="NOT_SENT"}
 reason:="";if err!=nil&&o.state=="NOT_SENT"{reason=err.Error()}
 b,e:=json.Marshal(executionReceipt{State:o.state,Ticket:o.ticket,Retcode:o.retcode,Reason:reason})
 return string(b),e
}

// The experimental real-account transport is available only through explicit session activation.

var activeExecution struct{
 mu sync.Mutex
 epoch uint64
 session *executionSession
 close func()
}

// StartExecution accepts an explicitly bound account and policy; not an attested broker API.
func StartExecution(login,password,server,endpoint,group,policy string)(string,error){
 var p struct{
  Consent string `json:"consent"`
  MaxTotalLots float64 `json:"max_total_lots"`
  Filling string `json:"filling"`
  MaxLots float64 `json:"max_lots"`
  MaxSpread float64 `json:"max_spread"`
  MaxDeviation float64 `json:"max_deviation"`
  DeviationPoints uint32 `json:"deviation_points"`
  Execution string `json:"execution"`
  DailyLossCap float64 `json:"daily_loss_cap"`
  DailyLossCurrency string `json:"daily_loss_currency"`
  PendingGTCConsent string `json:"pending_gtc_consent"`
  RiskPercent float64 `json:"risk_percent"`
  RiskCurrency string `json:"risk_currency"`
  RiskConversion float64 `json:"risk_conversion"`
  RiskCostPerLot float64 `json:"risk_cost_per_lot"`
 }
 if len(policy)>2048||json.Unmarshal([]byte(policy),&p)!=nil||p.Consent!="RIKO_V330_REAL_OPT_IN"||!positive(p.MaxLots)||!positive(p.MaxTotalLots)||p.MaxTotalLots<p.MaxLots||!positive(p.MaxSpread)||!positive(p.MaxDeviation)||p.DeviationPoints==0|| (p.Filling!="IOC"&&p.Filling!="FOK"){return "",errors.New("explicit account and limits required")}
 if p.PendingGTCConsent!=""&&p.PendingGTCConsent!="RIKO_PENDING_GTC_OPT_IN"{return "",errors.New("invalid pending authorization")}
 if p.DailyLossCap<0||(p.DailyLossCap!=0&&!positive(p.DailyLossCap)){return "",errors.New("invalid daily loss threshold")}
 risk:=demoBinding{riskPercent:p.RiskPercent,riskCurrency:p.RiskCurrency,riskConversion:p.RiskConversion,riskCostPerLot:p.RiskCostPerLot}
 if !validFixedRiskPolicy(risk){return "",errors.New("invalid fixed risk policy")}
 if p.RiskPercent>0&&p.PendingGTCConsent!=""{return "",errors.New("pending GTC unavailable with estimated risk guard")}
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
 if err!=nil||!verifyAccount(a,cfg)||a.Group==""||(group!=""&&group!=a.Group){c.Close();return "",errors.New("account or group mismatch")}
 if p.DailyLossCap>0&&(len(p.DailyLossCurrency)!=3||a.Currency!=p.DailyLossCurrency){c.Close();return "",errors.New("daily loss currency mismatch")}
 if p.RiskPercent>0&&a.Currency!=p.RiskCurrency{c.Close();return "",errors.New("risk account currency mismatch")}
 b:=demoBinding{login:int64(cfg.Login),server:a.Server,group:a.Group,maxLots:p.MaxLots,maxSpread:p.MaxSpread,maxDeviation:p.MaxDeviation,deviationPoints:p.DeviationPoints,verified:true,livePilot:true,maxTotalLots:p.MaxTotalLots,fillingIOC:p.Filling=="IOC",dailyLossCap:p.DailyLossCap,dailyLossCurrency:p.DailyLossCurrency,allowPendingGTC:p.PendingGTCConsent=="RIKO_PENDING_GTC_OPT_IN",riskPercent:p.RiskPercent,riskCurrency:p.RiskCurrency,riskConversion:p.RiskConversion,riskCostPerLot:p.RiskCostPerLot}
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
