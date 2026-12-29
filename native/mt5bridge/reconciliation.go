package mt5bridge

import (
 "context"
 "encoding/json"
 "errors"
 "regexp"
 "time"

 "github.com/voorz/mtapi"
)

// Broker evidence is deliberately distinct from an acknowledgement.
// The pinned protocol can expose a stale position list on long-lived
// sessions, so live reconciliation uses a NEW authenticated connection.
type openingEvidence struct {
 State string `json:"state"`
 Ticket int64 `json:"ticket"`
 Symbol string `json:"symbol"`
 Side string `json:"side"`
 Entry float64 `json:"entry"`
 Volume float64 `json:"volume"`
 SL float64 `json:"sl"`
 TP float64 `json:"tp"`
 MinVolume float64 `json:"min_volume"`
 VolumeStep float64 `json:"volume_step"`
}
func findOwnedPosition(positions []mtapi.Position,sourceID,symbol,side string,ticket int64)(openingEvidence,error){
 absent:=openingEvidence{State:"UNCONFIRMED"}
 if !regexp.MustCompile("^[a-f0-9]{64}$").MatchString(sourceID)||ticket<=0||symbol==""||(side!="BUY"&&side!="SELL"){return absent,errors.New("invalid opening identity")}
 comment:="RIKO-"+sourceID[:20]
 count:=0
 var match mtapi.Position
 for _,p:=range positions {
  if p.Ticket==ticket || p.Comment==comment {
   count++
   match=p
  }
 }
 if count!=1||match.Ticket!=ticket||match.Comment!=comment||match.Symbol!=symbol{return absent,nil}
 if (side=="BUY"&&match.Type!=mtapi.TypeBuy)||(side=="SELL"&&match.Type!=mtapi.TypeSell){return absent,nil}
 if !positive(match.Price)||!positive(match.Volume)||!positive(match.SL)||!positive(match.TP){return absent,nil}
 return openingEvidence{State:"OPEN_CONFIRMED",Ticket:match.Ticket,Symbol:match.Symbol,Side:side,Entry:match.Price,Volume:match.Volume,SL:match.SL,TP:match.TP},nil
}

type positionReader interface{
 Account(context.Context)(mtapi.Account,error)
 Positions(context.Context)([]mtapi.Position,error)
}
func readOpening(ctx context.Context,c positionReader,b demoBinding,sourceID,symbol,side string,ticket int64)(openingEvidence,error){
 a,e:=c.Account(ctx)
 if e!=nil||!accountMatches(a,b){return openingEvidence{State:"UNCONFIRMED"},errors.New("account mismatch")}
 positions,e:=c.Positions(ctx)
 if e!=nil{return openingEvidence{State:"UNCONFIRMED"},errors.New("position evidence unavailable")}
 proof,e:=findOwnedPosition(positions,sourceID,symbol,side,ticket)
 if e==nil&&proof.State=="OPEN_CONFIRMED"{
  if reader,ok:=c.(symbolReader);ok{
   if spec,found:=reader.Symbol(symbol);found&&spec.Name==symbol&&spec.MinVolume>0&&spec.VolumeStep>0&&spec.MaxVolume>=spec.MinVolume{
    proof.MinVolume=float64(spec.MinVolume)/lotUnit
    proof.VolumeStep=float64(spec.VolumeStep)/lotUnit
   }
  }
 }
 return proof,e
}
type freshPositionReader func(context.Context)(positionReader,func(),error)

func(s *executionSession) reconcileOpening(sourceID,symbol,side string,ticket int64)(string,error){
 s.mu.Lock()
 if s.stopped||s.busy||s.freshRead==nil{s.mu.Unlock();return "",errors.New("reconciliation unavailable")}
 s.busy=true
 reader:=s.freshRead
 ctx,cancel:=context.WithTimeout(s.ctx,25*time.Second)
 s.mu.Unlock()
 defer cancel()
 defer func(){s.mu.Lock();s.busy=false;s.mu.Unlock()}()
 c,closeFn,e:=reader(ctx)
 if e!=nil{return "",errors.New("fresh authenticated read unavailable")}
 defer closeFn()
 proof,e:=readOpening(ctx,c,s.binding,sourceID,symbol,side,ticket)
 if e!=nil{return "",e}
 if ctx.Err()!=nil{return "",ctx.Err()}
 raw,e:=json.Marshal(proof)
 return string(raw),e
}

// This interface does not send an order. It reads a new authenticated
// broker snapshot, checks exact ownership, and fails closed on ambiguity.
func ReconcileOpening(token,sourceID,symbol,side string,ticket int64)(string,error){
 if !liveExecutionQualified{return "",errors.New("live execution not qualified")}
 s,e:=activeSession(token)
 if e!=nil{return "",e}
 return s.reconcileOpening(sourceID,symbol,side,ticket)
}
