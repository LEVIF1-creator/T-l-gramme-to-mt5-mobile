package mt5bridge

// On-device acceptance test. Not compiled into Android, not a live gate.
// No network or orders in ordinary CI. The operator must supply a separate
// demo account, a broker-confirmed TLS endpoint, and explicit test limits.
import (
 "bufio"
 "context"
 "crypto/rand"
 "encoding/hex"
 "encoding/json"
 "fmt"
 "math"
 "net/http"
 "os"
 "strconv"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

func directoryConfirmsDemo(companies []mtapi.CompanyResults, server string) bool {
 if strings.TrimSpace(server)=="" {return false}
 matches:=0
 for _,c:=range companies {
  for _,s:=range c.Results {
   if strings.EqualFold(s.Name,server) {
    if !s.IsDemo {return false}
    matches++
   }
  }
 }
 return matches==1
}

func TestDemoDirectoryGate(t *testing.T) {
 demo:=mtapi.ServerInfo{Name:"Broker-Test",IsDemo:true}
 live:=mtapi.ServerInfo{Name:"Broker-Test",IsDemo:false}
 makeList:=func(s ...mtapi.ServerInfo) []mtapi.CompanyResults {
  return []mtapi.CompanyResults{{Company:"Broker",Results:s}}
 }
 for _,c:=range []struct{name string; list []mtapi.CompanyResults; server string; want bool}{
  {"exact demo",makeList(demo),"Broker-Test",true},
  {"case",makeList(demo),"broker-test",true},
  {"live",makeList(live),"Broker-Test",false},
  {"conflict",makeList(demo,live),"Broker-Test",false},
  {"ambiguous",makeList(demo,demo),"Broker-Test",false},
  {"wrong server",makeList(demo),"Broker-Test2",false},
  {"empty",nil,"Broker-Test",false},
 } {t.Run(c.name,func(t *testing.T){if directoryConfirmsDemo(c.list,c.server)!=c.want{t.Fatal("directory gate mismatch")}})}
}

func demoSourceID(t *testing.T) string {
 t.Helper()
 var b [32]byte
 if _,e:=rand.Read(b[:]);e!=nil{t.Fatal("cannot create unique test reference")}
 return hex.EncodeToString(b[:])
}

func TestOnDeviceDemoQualification(t *testing.T) {
 if os.Getenv("RIKO_DEMO_QUALIFY")!="1" {t.Skip("explicit local demo qualification only")}
 // Script supplies fields over stdin, never command-line arguments, logs,
 // GitHub, or a credential file. The password remains local.
 in:=bufio.NewScanner(os.Stdin)
 in.Buffer(make([]byte,1024),8192)
 read:=func()string{if !in.Scan(){t.Fatal("missing local input")};return in.Text()}
 login,pwd,server,host,group,symbol,side,execution:=read(),read(),strings.TrimSpace(read()),strings.TrimSpace(read()),strings.TrimSpace(read()),strings.TrimSpace(read()),strings.TrimSpace(read()),strings.TrimSpace(read())
 number:=func()float64{v,e:=strconv.ParseFloat(read(),64);if e!=nil||!positive(v){t.Fatal("invalid positive test limit")};return v}
 volume,partial,distSL,distTP,newTP,maxSpread,maxDeviation:=number(),number(),number(),number(),number(),number(),number()
 rawDev,e:=strconv.ParseUint(read(),10,32)
 if e!=nil||rawDev==0||group==""||side!="BUY"&&side!="SELL"||partial>=volume||newTP==distTP{t.Fatal("invalid explicit demo settings")}
 cfg,e:=config(login,pwd,server,host,"DEMO")
 if e!=nil{t.Fatal("invalid local configuration")}
 switch execution{case "MARKET":cfg.Execution=mtapi.ExecutionMarket;case "INSTANT":cfg.Execution=mtapi.ExecutionInstant;default:t.Fatal("unsupported execution mode")}
 ctx,cancel:=context.WithTimeout(context.Background(),60*time.Second)
 defer cancel()
 httpClient:=&http.Client{Timeout:12*time.Second,CheckRedirect:func(*http.Request,[]*http.Request)error{return http.ErrUseLastResponse}}
 directory,e:=mtapi.SearchMQ(ctx,server,httpClient)
 if e!=nil||!directoryConfirmsDemo(directory,server){t.Fatal("STOP: exact demo server not independently confirmed by MetaQuotes directory; no credentials sent to broker")}
 c,e:=mtapi.Dial(ctx,cfg)
 if e!=nil{t.Fatal("STOP: verified TLS or authentication failed; no order")}
 defer c.Close()
 a,e:=c.Account(ctx)
 b:=demoBinding{login:int64(cfg.Login),server:cfg.Server,group:group,maxLots:volume,maxSpread:maxSpread,maxDeviation:maxDeviation,deviationPoints:uint32(rawDev),verified:true}
 if e!=nil||!verifyAccount(a,cfg)||!accountMatches(a,b){t.Fatal("STOP: authenticated demo account/group mismatch; no order")}
 positions,e:=c.Positions(ctx);if e!=nil||len(positions)!=0{t.Fatal("STOP: dedicated empty demo account required; no order")}
 pending,e:=c.RikoReadPendingEvidence(ctx);if e!=nil||len(pending)!=0{t.Fatal("STOP: cannot confirm empty pending-order book; no order")}
 spec,mode,ok:=readVolumeRules(ctx,c,symbol)
 if !ok||mode!=4||!volumeAllowed(spec,volume)||!partialSizeAllowed(spec,volume,partial)||!positive(spec.Point)||spec.Digits<0||spec.Digits>10{t.Fatal("STOP: fresh demo symbol/volume rules not compatible; no order")}
 q,e:=c.SubscribeQuote(ctx,symbol)
 if e!=nil||q.Symbol!=symbol||!fresh(q.Time,5*time.Second)||!positive(q.Bid)||!positive(q.Ask)||q.Ask<q.Bid||q.Ask-q.Bid>maxSpread{t.Fatal("STOP: fresh demo quote unavailable or spread too high; no order")}
 round:=func(v float64)float64{scale:=math.Pow10(spec.Digits);return math.Round(v*scale)/scale}
 entry,sl,tp,changedTP:=q.Ask,round(q.Ask-distSL*spec.Point),round(q.Ask+distTP*spec.Point),round(q.Ask+newTP*spec.Point)
 if side=="SELL"{entry=q.Bid;sl=round(entry+distSL*spec.Point);tp=round(entry-distTP*spec.Point);changedTP=round(entry-newTP*spec.Point)}
 if !validLevels(side,entry,sl,tp)||!validLevels(side,entry,sl,changedTP)||changedTP==tp{t.Fatal("STOP: invalid demo protection levels; no order")}
 tty,e:=os.Open("/dev/tty");if e!=nil{t.Fatal("interactive terminal required; no order")};defer tty.Close()
 fmt.Printf("DEMO ONLY: %s %s %.8f lots, SL %.*f TP %.*f, partial close %.8f lots. Type TEST DEMO to send once: ",symbol,side,volume,spec.Digits,sl,spec.Digits,tp,partial)
 confirmation,e:=bufio.NewReader(tty).ReadString('\n')
 if e!=nil||strings.TrimSpace(confirmation)!="TEST DEMO"{t.Fatal("canceled; no order")}
 // Recheck identity, empty books and fresh quote after operator confirmation.
 before,stopBefore:=context.WithTimeout(context.Background(),20*time.Second)
 defer stopBefore()
 freshClient,e:=mtapi.Dial(before,cfg);if e!=nil{t.Fatal("STOP: fresh account connection failed; no order")};defer freshClient.Close()
 nowAcct,e:=freshClient.Account(before);if e!=nil||!accountMatches(nowAcct,b){t.Fatal("STOP: account changed; no order")}
 pos,e:=freshClient.Positions(before);if e!=nil||len(pos)!=0{t.Fatal("STOP: demo account no longer empty; no order")}
 ord,e:=freshClient.RikoReadPendingEvidence(before);if e!=nil||len(ord)!=0{t.Fatal("STOP: demo pending orders no longer empty; no order")}
 s:=newExecutionSession(freshClient,b);defer s.stop()
 s.freshRead=func(ctx context.Context)(positionReader,func(),error){r,e:=mtapi.Dial(ctx,cfg);if e!=nil{return nil,nil,e};return r,func(){r.Close()},nil}
 s.freshManage=func(ctx context.Context)(managementClient,func(),error){r,e:=mtapi.Dial(ctx,cfg);if e!=nil{return nil,nil,e};return r,func(){r.Close()},nil}
 original:=demoSourceID(t)
 i:=tradeIntent{action:"OPEN",side:side,kind:"MARKET",symbol:symbol,sourceID:original,volume:volume,entry:entry,sl:sl,tp:tp,timestamp:time.Now()}
 o,e:=s.submit(i)
 if e!=nil||o.state!="ACKNOWLEDGED"{t.Fatalf("OPEN: %s (retcode %d). STOP; if submission uncertain inspect dedicated demo terminal manually; no retry.",o.state,o.retcode)}
 t.Log("OPEN acknowledged; checking independently")
 var proof openingEvidence
 for j:=0;j<3;j++{raw,err:=s.reconcileOpening(original,symbol,side,o.ticket);if err==nil&&json.Unmarshal([]byte(raw),&proof)==nil&&proof.State=="OPEN_CONFIRMED"{break};time.Sleep(time.Second)}
 if proof.State!="OPEN_CONFIRMED"||!sameLevel(proof.Volume,volume)||!sameLevel(proof.SL,sl)||!sameLevel(proof.TP,tp){t.Fatal("OPEN unconfirmed or protection/volume mismatch. STOP; inspect dedicated demo terminal manually; no retry")}
 t.Log("OPEN confirmed by fresh broker snapshot")
 step:=func(action string,vol,stop,take float64){t.Helper();m:=tradeIntent{action:action,side:side,symbol:symbol,sourceID:demoSourceID(t),ticket:o.ticket,volume:vol,sl:stop,tp:take,timestamp:time.Now()};r,e:=s.manage(original,m);if e!=nil||r.state!="MANAGEMENT_CONFIRMED"{t.Fatalf("%s: %s (retcode %d). STOP; inspect dedicated demo terminal manually; no retry.",action,r.state,r.retcode)};t.Log(action+" confirmed independently")}
 step("MODIFY",0,sl,changedTP)
 step("PARTIAL",partial,0,0)
 step("CLOSE",0,0,0)
 t.Log("DEMO MARKET OPEN / MODIFY / PARTIAL / CLOSE confirmed; live gate remains locked. Pending orders, break-even, device/Telegram integration and restart still require separate acceptance.")
}
