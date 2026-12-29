package mt5bridge
import (
 "testing"
 "github.com/voorz/mtapi"
)
func TestVerifyAccountIdentity(t *testing.T){
 cfg:=mtapi.Config{Login:123,Server:"PUPrime-Live 6"}
 for _,x:=range []struct{a mtapi.Account;want bool}{
 {mtapi.Account{Login:123,Server:"PUPrime-Live 6"},true},
 {mtapi.Account{Login:123,Server:"puprime-live 6"},true},
 {mtapi.Account{Login:124,Server:"PUPrime-Live 6"},false},
 {mtapi.Account{Login:123,Server:"PUPrime-Live 5"},false},
 {mtapi.Account{Login:123},false},
 {mtapi.Account{Server:"PUPrime-Live 6"},false},
 }{if verifyAccount(x.a,cfg)!=x.want{t.Fatal("identity verification mismatch")}}
}
