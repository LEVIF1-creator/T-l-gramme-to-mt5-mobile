package mt5bridge
import (
 "testing"
 "time"
 "github.com/voorz/mtapi"
)
func TestQualificationEvidence(t *testing.T){
 f,b,i:=fixture()
 cfg:=mtapi.Config{Login:uint64(b.login),Server:b.server}
 q:=mtapi.Quote{Symbol:i.symbol,Bid:1.1,Ask:1.1001,Time:time.Now()}
 out:=assessQualification(f.account,cfg,i.symbol,mtapi.Symbol{Name:i.symbol},true,q,f.orders)
 if !out.AccountIdentity||!out.GroupAvailable||!out.QuoteAvailable||out.VolumeRulesAvailable||out.PendingOwnershipAvailable{t.Fatal(out)}
 out=assessQualification(f.account,cfg,i.symbol,mtapi.Symbol{Name:i.symbol,MinVolume:1000000,MaxVolume:100000000,VolumeStep:1000000},true,q,nil)
 if !out.VolumeRulesAvailable||out.MinLots!=.01||out.StepLots!=.01||out.MaxLots!=1||out.PendingOwnershipAvailable{t.Fatal(out)}
}
