package mt5bridge

import (
 "math"
 "context"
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

// Always use the fresh decoder qualified on the device, not the
// incomplete cached directory and not a locally assumed lot increment.
type freshSymbolReader interface{
 RikoReadSymbolSpec(context.Context,string)(mtapi.Symbol,uint32,error)
}
func readVolumeRules(ctx context.Context,c any,symbol string)(mtapi.Symbol,uint32,bool){
 reader,ok:=c.(freshSymbolReader)
 if !ok||ctx.Err()!=nil{return mtapi.Symbol{},0,false}
 spec,mode,e:=reader.RikoReadSymbolSpec(ctx,symbol)
 if e!=nil||ctx.Err()!=nil||spec.Name!=symbol||spec.MinVolume<=0||spec.MaxVolume<spec.MinVolume||spec.VolumeStep<=0||mode>4{return mtapi.Symbol{},0,false}
 return spec,mode,true
}
func volumeAllowed(spec mtapi.Symbol,lots float64)bool{
 n,ok:=volumeUnits(lots)
 return ok&&spec.VolumeStep>0&&n>=spec.MinVolume&&n<=spec.MaxVolume&&n%spec.VolumeStep==0
}
func openingSizeAllowed(ctx context.Context,c any,symbol,side string,lots float64)bool{
 spec,mode,ok:=readVolumeRules(ctx,c,symbol)
 if !ok||!volumeAllowed(spec,lots){return false}
 return mode==4||(mode==1&&side=="BUY")||(mode==2&&side=="SELL")
}
func partialSizeAllowed(spec mtapi.Symbol,current,close float64)bool{
 if !volumeAllowed(spec,close){return false}
 a,ok:=volumeUnits(current);if !ok{return false}
 b,ok:=volumeUnits(close);if !ok{return false}
 return a>b&&a-b>=spec.MinVolume&&a%spec.VolumeStep==0&&(a-b)%spec.VolumeStep==0
}
