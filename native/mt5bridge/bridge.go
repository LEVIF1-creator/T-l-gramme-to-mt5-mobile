// Package mt5bridge exposes an experimental read-only MT5 connector.
// No order methods are exported. No credentials, account IDs or server replies are logged.
package mt5bridge

import (
 "context"
 "crypto/tls"
 "encoding/json"
 "errors"
 "net"
 "regexp"
 "strconv"
 "strings"
 "time"

 "github.com/voorz/mtapi"
)

var hostnamePattern=regexp.MustCompile(`^[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?:\.[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$`)

func config(login, investorPassword, server, endpoint, mode string)(mtapi.Config,error){
 id,err:=strconv.ParseUint(strings.TrimSpace(login),10,63)
 if err!=nil||id==0||investorPassword==""||len(investorPassword)>512||strings.TrimSpace(server)=="" {return mtapi.Config{},errors.New("invalid account configuration")}
 if mode!="DEMO"&&mode!="REAL_READ_ONLY"{return mtapi.Config{},errors.New("invalid account profile")}
 host,port,err:=net.SplitHostPort(strings.TrimSpace(endpoint))
 if err!=nil||!hostnamePattern.MatchString(host)||net.ParseIP(host)!=nil||strings.HasSuffix(strings.ToLower(host),".local"){return mtapi.Config{},errors.New("broker verified DNS hostname and port required")}
 p,err:=strconv.ParseUint(port,10,16);if err!=nil||p==0{return mtapi.Config{},errors.New("invalid port")}
 // This endpoint must be independently supplied by the broker. We never
 // fall back to third-party directories or unauthenticated IP endpoints.
 return mtapi.Config{Login:id,Password:investorPassword,Server:strings.TrimSpace(server),Host:net.JoinHostPort(host,port),
 TLSConfig:&tls.Config{MinVersion:tls.VersionTLS12,ServerName:host,InsecureSkipVerify:false},
 Timeout:10*time.Second,AutoReconnect:false},nil
}

// Snapshot makes a bounded connection, fetches the account and positions,
// and closes the session. Use an investor password. The profile label is
// user-selected, NOT evidence that the broker account is a demo account.
// Check the authenticated session identity and reported server before using quotes.
// The pinned library fills Account.Login from its authenticated config, not an
// independent broker response field. This check is not a trade-permission attestation.
func verifyAccount(a mtapi.Account,cfg mtapi.Config)bool{
 return a.Login>0&&uint64(a.Login)==cfg.Login&&a.Server!=""&&strings.EqualFold(strings.TrimSpace(a.Server),cfg.Server)
}

func Snapshot(login, investorPassword, server, endpoint, mode string)(string,error){
 cfg,err:=config(login,investorPassword,server,endpoint,mode);if err!=nil{return "",err}
 ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
 c,err:=mtapi.Dial(ctx,cfg);if err!=nil{return "",errors.New("MT5 connection refused, unavailable, or certificate not verified")}
 defer c.Close()
 a,err:=c.Account(ctx);if err!=nil{return "",errors.New("account read failed")}
 if !verifyAccount(a,cfg){return "",errors.New("account identity mismatch or unavailable")}
 pos,err:=c.Positions(ctx);if err!=nil{return "",errors.New("positions read failed")}
 orders,err:=c.Orders(ctx);if err!=nil{return "",errors.New("orders read failed")}
 out,err:=json.Marshal(struct{
 Profile string `json:"profile"`
 BrokerModeVerified bool `json:"broker_mode_verified"`
 ReadOnly bool `json:"read_only"`
 Balance float64 `json:"balance"`
 Equity float64 `json:"equity"`
 Currency string `json:"currency"`
 Positions []mtapi.Position `json:"positions"`
 Orders []mtapi.Order `json:"orders"`
 }{mode,false,true,a.Balance,a.Equity,a.Currency,pos,orders})
 if err!=nil{return "",errors.New("account snapshot unavailable")}
 return string(out),nil
}

 // QuoteSnapshot is read-only. It obtains a fresh quote for an exact broker
 // symbol through the same verified TLS policy as Snapshot.
 func QuoteSnapshot(login, investorPassword, server, endpoint, mode, symbol string)(string,error){
  cfg,err:=config(login,investorPassword,server,endpoint,mode);if err!=nil{return "",err}
  if !regexp.MustCompile(`^[A-Za-z0-9._-]{3,32}$`).MatchString(symbol){return "",errors.New("invalid symbol")}
  ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
  c,err:=mtapi.Dial(ctx,cfg);if err!=nil{return "",errors.New("verified MT5 connection unavailable")}
  defer c.Close()
  a,err:=c.Account(ctx);if err!=nil||!verifyAccount(a,cfg){return "",errors.New("account identity mismatch or unavailable")}
  q,err:=c.SubscribeQuote(ctx,symbol);if err!=nil||q.Symbol!=symbol||q.Bid<=0||q.Ask<q.Bid||q.Time.IsZero(){return "",errors.New("valid quote unavailable")}
  age:=time.Since(q.Time);if age<0||age>5*time.Second{return "",errors.New("stale quote")}
  out,err:=json.Marshal(struct{
   Symbol string `json:"symbol"`
   Bid float64 `json:"bid"`
   Ask float64 `json:"ask"`
   ReceivedAt int64 `json:"received_at"`
   ReadOnly bool `json:"read_only"`
   Profile string `json:"profile"`
  }{q.Symbol,q.Bid,q.Ask,q.Time.UnixMilli(),true,mode})
  if err!=nil{return "",errors.New("quote serialization failed")};return string(out),nil
 }
