// Public, credential-free broker discovery diagnostic. No trading or login.
package main

import (
 "context"
 "crypto/tls"
 "fmt"
 "net"
 "net/http"
 "strings"
 "time"

 "github.com/voorz/mtapi"
)
func main(){
 ctx,cancel:=context.WithTimeout(context.Background(),45*time.Second);defer cancel()
 httpClient:=&http.Client{Timeout:12*time.Second,CheckRedirect:func(req *http.Request, via []*http.Request)error{return http.ErrUseLastResponse}}
 companies,err:=mtapi.SearchMQ(ctx,"PUPrime",httpClient)
 if err!=nil{fmt.Println("Official directory unavailable:",err);return}
 count:=0
 for _,company:=range companies{
  for _,s:=range company.Results{
   if !s.IsDemo||!strings.HasPrefix(strings.ToLower(s.Name),"puprime"){continue}
   fmt.Printf("Listed demo server: %s (%s)\n",s.Name,company.Company)
   for _,address:=range s.Access{
    if count>=12||ctx.Err()!=nil{break}
    count++
    host,port,e:=net.SplitHostPort(address)
    if e!=nil{host=address;port="443"}
    if net.ParseIP(host)!=nil{fmt.Println("  IP endpoint: requires independently verified TLS identity; not used for login");continue}
    if !strings.Contains(host,".")||strings.ContainsAny(host," /\\"){continue}
    endpoint:=net.JoinHostPort(host,port)
    dialCtx,stop:=context.WithTimeout(ctx,4*time.Second)
    c,e:=(&tls.Dialer{NetDialer:&net.Dialer{Timeout:4*time.Second},Config:&tls.Config{ServerName:host,MinVersion:tls.VersionTLS12}}).DialContext(dialCtx,"tcp",endpoint)
    if e!=nil{fmt.Printf("  %s: TLS verification or network failed\n",endpoint)}else{fmt.Printf("  %s: TLS verified; protocol and account type not yet verified\n",endpoint);c.Close()}
    stop()
   }
  }
 }
 if count==0{fmt.Println("No demo access point found; request broker-confirmed endpoint.")}
}
