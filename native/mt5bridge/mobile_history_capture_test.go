package mt5bridge

import (
 "bufio"
 "context"
 "crypto/sha256"
 "encoding/json"
 "fmt"
 "math"
 "os"
 "regexp"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

// Account history only: no order API, only validated RIKO opening tags, no account number in output.
type capturedDeal struct {
 Ticket string `json:"ticket"`
 Position string `json:"position"`
 Entry int `json:"entry"`
 Type int `json:"type"`
 Symbol string `json:"symbol"`
 Time string `json:"time"`
 Volume float64 `json:"volume"`
 Price float64 `json:"price"`
 Profit float64 `json:"profit"`
 Commission float64 `json:"commission"`
 Swap float64 `json:"swap"`
}
func TestMobileHistoryCapture(t *testing.T){
 if os.Getenv("RIKO_HISTORY_LOCAL")!="1"{t.Skip("local explicit read only")}
 in:=bufio.NewScanner(os.Stdin)
 read:=func()string{if !in.Scan(){t.Fatal("INPUT_MISSING")};return in.Text()}
 login,pwd,server,host:=read(),read(),read(),read()
 cfg,e:=config(login,pwd,server,host,"REAL_READ_ONLY")
 if e!=nil{t.Fatal("INPUT_INVALID")}
 cfg.Execution=mtapi.ExecutionMarket
 ctx,cancel:=context.WithTimeout(context.Background(),45*time.Second);defer cancel()
 c,e:=mtapi.Dial(ctx,cfg);if e!=nil{t.Fatal("CONNECTION_FAILED")};defer c.Close()
 a,e:=c.Account(ctx)
 if e!=nil||!verifyAccount(a,cfg)||a.Group==""||len(a.Currency)!=3{t.Fatal("IDENTITY_OR_CURRENCY_UNVERIFIED")}
 now:=time.Now().UTC();from:=now.Add(-30*24*time.Hour)
 deals,e:=c.Deals(ctx,from,now);if e!=nil{t.Fatal("READ_FAILED")}
 if len(deals)>100000{t.Fatal("HISTORY_TOO_LARGE")}
 out:=[]capturedDeal{};seen:=map[int64]bool{};tags:=map[string]string{}
 tagPattern:=regexp.MustCompile(`^RIKO-[a-f0-9]{20}package mt5bridge

import (
 "bufio"
 "context"
 "crypto/sha256"
 "encoding/json"
 "fmt"
 "math"
 "os"
 "regexp"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

// Account history only: no order API, no comments, no account number in output.
type capturedDeal struct {
 Ticket string `json:"ticket"`
 Position string `json:"position"`
 Entry int `json:"entry"`
 Type int `json:"type"`
 Symbol string `json:"symbol"`
 Time string `json:"time"`
 Volume float64 `json:"volume"`
 Price float64 `json:"price"`
 Profit float64 `json:"profit"`
 Commission float64 `json:"commission"`
 Swap float64 `json:"swap"`
}
func TestMobileHistoryCapture(t *testing.T){
 if os.Getenv("RIKO_HISTORY_LOCAL")!="1"{t.Skip("local explicit read only")}
 in:=bufio.NewScanner(os.Stdin)
 read:=func()string{if !in.Scan(){t.Fatal("INPUT_MISSING")};return in.Text()}
 login,pwd,server,host:=read(),read(),read(),read()
 cfg,e:=config(login,pwd,server,host,"REAL_READ_ONLY")
 if e!=nil{t.Fatal("INPUT_INVALID")}
 cfg.Execution=mtapi.ExecutionMarket
 ctx,cancel:=context.WithTimeout(context.Background(),45*time.Second);defer cancel()
 c,e:=mtapi.Dial(ctx,cfg);if e!=nil{t.Fatal("CONNECTION_FAILED")};defer c.Close()
 a,e:=c.Account(ctx)
 if e!=nil||!verifyAccount(a,cfg)||a.Group==""||len(a.Currency)!=3{t.Fatal("IDENTITY_OR_CURRENCY_UNVERIFIED")}
 now:=time.Now().UTC();from:=now.Add(-30*24*time.Hour)
 deals,e:=c.Deals(ctx,from,now);if e!=nil{t.Fatal("READ_FAILED")}
 if len(deals)>100000{t.Fatal("HISTORY_TOO_LARGE")}
 )
 for _,d:=range deals{
  if !strings.EqualFold(d.Symbol,"XAUUSD.s")|| (d.Type!=0&&d.Type!=1){continue}
  if d.Ticket<=0||d.Position<=0||d.Entry<0||d.Entry>3||seen[d.Ticket]||d.Time.Before(from.Add(-time.Hour))||d.Time.After(now.Add(time.Hour))||d.Volume<=0||d.Price<=0{t.Fatal("INVALID_DEAL")}
  for _,v:=range []float64{d.Volume,d.Price,d.Profit,d.Commission,d.Swap}{if math.IsNaN(v)||math.IsInf(v,0){t.Fatal("INVALID_AMOUNT")}}
  seen[d.Ticket]=true
  if d.Entry==0&&tagPattern.MatchString(d.Comment){tags[fmt.Sprint(d.Ticket)]=d.Comment}
  out=append(out,capturedDeal{fmt.Sprint(d.Ticket),fmt.Sprint(d.Position),d.Entry,d.Type,"XAUUSD.s",d.Time.UTC().Format(time.RFC3339),d.Volume,d.Price,d.Profit,d.Commission,d.Swap})
 }
 alias:=fmt.Sprintf("%x",sha256.Sum256([]byte(fmt.Sprintf("%d|%s",cfg.Login,strings.ToLower(strings.TrimSpace(cfg.Server))))))
 journalAlias:=fmt.Sprintf("%x",sha256.Sum256([]byte(strings.ToLower(strings.TrimSpace(cfg.Server))+"|"+strings.TrimSpace(login))))
 data,e:=json.Marshal(map[string]any{"account":alias,"journal_account":journalAlias,"opening_tags":tags,"currency":a.Currency,"deals":out,"all_count":len(deals)})
 if e!=nil{t.Fatal("ENCODE_FAILED")}
 fmt.Println("RIKO_CAPTURE_JSON="+string(data))
}
