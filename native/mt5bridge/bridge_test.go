package mt5bridge
import "testing"

func TestVerifiedEndpoint(t *testing.T){
 c,e:=config("123","investor","Example-Demo","broker.example.com:443","DEMO")
 if e!=nil||c.TLSConfig==nil||c.TLSConfig.InsecureSkipVerify||c.TLSConfig.ServerName!="broker.example.com"||c.AutoReconnect{t.Fatal("unsafe TLS defaults")}
}
func TestRejectUnsafe(t *testing.T){
 for _,s:=range []string{"1.2.3.4:443","localhost:443","https://broker.example.com:443","broker.example.com","broker.example.com:0","broker.example.com:65536","broker.local:443"}{
 if _,e:=config("123","investor","Example-Demo",s,"DEMO");e==nil{t.Errorf("accepted unsafe endpoint %q",s)}
 }
}
func TestProfiles(t *testing.T){
 if _,e:=config("123","investor","Example","broker.example.com:443","LIVE");e==nil{t.Fatal("live mode accepted")}
 if _,e:=config("123","investor","Example","broker.example.com:443","REAL_READ_ONLY");e!=nil{t.Fatal(e)}
}
func TestEmptyCredentials(t *testing.T){
 for _,id:=range []string{"","0","-1","bad"}{if _,e:=config(id,"investor","Example","broker.example.com:443","DEMO");e==nil{t.Fatal("bad account")}}
 if _,e:=config("123","","Example","broker.example.com:443","DEMO");e==nil{t.Fatal("empty password")}
}
