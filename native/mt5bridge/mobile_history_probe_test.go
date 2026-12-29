package mt5bridge

import (
 "bufio"
 "context"
 "fmt"
 "os"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

// No trading calls, no account identifiers, deal IDs or monetary amounts printed.
func TestMobileHistoryReadOnly(t *testing.T) {
 if os.Getenv("RIKO_HISTORY_LOCAL")!="1" {t.Skip("explicit local history check only")}
 in:=bufio.NewScanner(os.Stdin)
 read:=func()string{if !in.Scan(){t.Fatal("RIKO_HISTORY=INPUT_MISSING")};return in.Text()}
 login,pwd,server,host:=read(),read(),read(),read()
 cfg,e:=config(login,pwd,server,host,"REAL_READ_ONLY")
 if e!=nil{t.Fatal("RIKO_HISTORY=INPUT_INVALID")}
 cfg.Execution=mtapi.ExecutionMarket
 ctx,cancel:=context.WithTimeout(context.Background(),45*time.Second);defer cancel()
 c,e:=mtapi.Dial(ctx,cfg)
 if e!=nil{t.Fatal("RIKO_HISTORY=CONNECTION_FAILED")}
 defer c.Close()
 a,e:=c.Account(ctx)
 if e!=nil||!verifyAccount(a,cfg)||a.Group==""{t.Fatal("RIKO_HISTORY=IDENTITY_UNVERIFIED")}
 now:=time.Now()
 deals,e:=c.Deals(ctx,now.Add(-30*24*time.Hour),now)
 if e!=nil{t.Fatal("RIKO_HISTORY=READ_FAILED")}
 total,opens,closes,other,invalid:=0,0,0,0,0
 seen:=map[int64]bool{}
 for _,d:=range deals{
  if !strings.EqualFold(d.Symbol,"XAUUSD.s"){continue}
  total++
  if d.Ticket<=0||d.Position<=0||d.Volume<=0||d.Time.Before(now.Add(-31*24*time.Hour))||d.Time.After(now.Add(time.Hour))||seen[d.Ticket]{invalid++;continue}
  seen[d.Ticket]=true
  switch d.Entry {case 0:opens++;case 1,3:closes++;default:other++}
 }
 fmt.Printf("RIKO_HISTORY_COUNTS: all_account_deals=%d gold_deals=%d opens=%d closes=%d other=%d invalid=%d\n",len(deals),total,opens,closes,other,invalid)
 if invalid>0{t.Fatal("RIKO_HISTORY=RECORDS_REQUIRE_REVIEW")}
 if total==0{fmt.Println("RIKO_HISTORY=NO_GOLD_RECORDS_RETURNED");return}
 fmt.Println("RIKO_HISTORY=RECORDS_RETURNED_READ_ONLY")
 // This does not certify completeness, fees, or ownership by RIKO.
}
