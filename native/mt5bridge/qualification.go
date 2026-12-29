package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Read-only diagnostic for one user-selected symbol. It cannot certify
// write permission, account execution mode or pending order ownership.
type qualificationEvidence struct {
 AccountIdentity bool `json:"account_identity"`
 GroupAvailable bool `json:"group_available"`
 Symbol string `json:"symbol"`
 QuoteAvailable bool `json:"quote_available"`
 VolumeRulesAvailable bool `json:"volume_rules_available"`
 VolumeRulesReason string `json:"volume_rules_reason"`
 SpecSource string `json:"spec_source"`
 TradeMode string `json:"trade_mode"`
 ContractSize float64 `json:"contract_size"`
 Digits int `json:"digits"`
 MinLots float64 `json:"min_lots"`
 MaxLots float64 `json:"max_lots"`
 StepLots float64 `json:"step_lots"`
 PendingOrders int `json:"pending_orders"`
 PendingSnapshotValid bool `json:"pending_snapshot_valid"`
 PendingReferenceCount int `json:"pending_reference_count"`
 PendingReason string `json:"pending_reason"`
 PendingOwnershipAvailable bool `json:"pending_ownership_available"`
 LiveCapability string `json:"live_capability"`
}
func assessQualification(a mtapi.Account,cfg mtapi.Config,symbol string,spec mtapi.Symbol,found bool,q mtapi.Quote,orders []mtapi.Order)qualificationEvidence{
 out:=qualificationEvidence{AccountIdentity:verifyAccount(a,cfg),GroupAvailable:a.Group!="",Symbol:symbol,QuoteAvailable:q.Symbol==symbol&&positive(q.Bid)&&positive(q.Ask)&&q.Ask>=q.Bid&&fresh(q.Time,5*time.Second),PendingOrders:len(orders),LiveCapability:ExecutionCapability()}
 // The pinned client parses the short symbol directory but does not decode
 // volume constraints in its full specification reader. Zero is unknown.
 out.VolumeRulesReason="Contraintes de volume non décodées par le connecteur actuel"
 if found&&spec.Name==symbol&&spec.MinVolume>0&&spec.MaxVolume>=spec.MinVolume&&spec.VolumeStep>0 {
  out.VolumeRulesAvailable=true;out.VolumeRulesReason="Contraintes de volume renseignées par le connecteur";out.MinLots=float64(spec.MinVolume)/lotUnit;out.MaxLots=float64(spec.MaxVolume)/lotUnit;out.StepLots=float64(spec.VolumeStep)/lotUnit
 }
 // No pending-order comment or history is reliably decoded by this
 // pinned dependency. Absence of an order is not proof of cancellation.
 out.PendingOwnershipAvailable=false
 return out
}
func QualificationSnapshot(login,investorPassword,server,endpoint,mode,symbol string)(string,error){
 cfg,e:=config(login,investorPassword,server,endpoint,mode);if e!=nil{return "",e}
 if !regexp.MustCompile("^[A-Za-z0-9._-]{3,32}$").MatchString(symbol){return "",errors.New("invalid symbol")}
 ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
 c,e:=mtapi.Dial(ctx,cfg);if e!=nil{return "",errors.New("authenticated read unavailable")};defer c.Close()
 a,e:=c.Account(ctx);if e!=nil||!verifyAccount(a,cfg){return "",errors.New("account identity mismatch")}
 spec,tradeMode,specErr:=c.RikoReadSymbolSpec(ctx,symbol)
 q,_:=c.SubscribeQuote(ctx,symbol)
 orders,e:=c.Orders(ctx);if e!=nil{return "",errors.New("pending order snapshot unavailable")}
 evidence:=assessQualification(a,cfg,symbol,spec,specErr==nil,q,orders)
 if specErr!=nil{
  evidence.VolumeRulesReason=specErr.Error()
  evidence.SpecSource="UNAVAILABLE"
 }else{
  evidence.SpecSource="EXPERIMENTAL_READ_ONLY_RESOLVE"
  evidence.TradeMode=[]string{"DISABLED","LONG_ONLY","SHORT_ONLY","CLOSE_ONLY","FULL"}[tradeMode]
  evidence.ContractSize=spec.ContractSize
  evidence.Digits=spec.Digits
  evidence.VolumeRulesReason="Décodage expérimental : comparaison à la référence MT5 requise"
 }
 // Independent strict read: do not infer ownership from a count or tag.
 pending,pendingErr:=c.RikoReadPendingEvidence(ctx)
 if pendingErr!=nil{
  evidence.PendingReason=pendingErr.Error()
 }else{
  evidence.PendingSnapshotValid=true
  evidence.PendingOrders=len(pending)
  for _,o:=range pending{if o.Comment!=""{evidence.PendingReferenceCount++}}
  evidence.PendingReason="Ordres lisibles ; propriété RIKO non attestée"
  if len(pending)==0{evidence.PendingReason="Aucun ordre en attente : identité non testable"}
 }
 b,e:=json.Marshal(evidence)
 return string(b),e
}
