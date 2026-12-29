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
 MinLots float64 `json:"min_lots"`
 MaxLots float64 `json:"max_lots"`
 StepLots float64 `json:"step_lots"`
 PendingOrders int `json:"pending_orders"`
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
 q,_:=c.SubscribeQuote(ctx,symbol)
 spec,ok:=c.Symbol(symbol)
 orders,e:=c.Orders(ctx);if e!=nil{return "",errors.New("pending order snapshot unavailable")}
 b,e:=json.Marshal(assessQualification(a,cfg,symbol,spec,ok,q,orders))
 return string(b),e
}
