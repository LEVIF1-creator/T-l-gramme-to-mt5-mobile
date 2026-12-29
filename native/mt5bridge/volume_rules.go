package mt5bridge

import (
 "math"
 "github.com/voorz/mtapi"
)

// Broker volume units are 1e-8 lots in the pinned transport.
// A missing specification is NOT a reason to assume 0.01 lots.
const lotUnit = 100000000.0

func volumeUnits(lots float64)(int64,bool){
 if !positive(lots)||lots>100000{return 0,false}
 raw:=lots*lotUnit
 rounded:=math.Round(raw)
 if math.Abs(raw-rounded)>1e-5||rounded<=0{return 0,false}
 return int64(rounded),true
}

type symbolReader interface{Symbol(string)(mtapi.Symbol,bool)}
func partialSizeAllowed(c symbolReader,symbol string,current,close float64)bool{
 spec,ok:=c.Symbol(symbol)
 if !ok||spec.Name!=symbol||spec.MinVolume<=0||spec.MaxVolume<spec.MinVolume||spec.VolumeStep<=0{return false}
 a,ok:=volumeUnits(current);if !ok{return false}
 b,ok:=volumeUnits(close);if !ok{return false}
 return b>=spec.MinVolume&&b<=spec.MaxVolume&&a-b>=spec.MinVolume&&a%spec.VolumeStep==0&&b%spec.VolumeStep==0&&(a-b)%spec.VolumeStep==0
}
