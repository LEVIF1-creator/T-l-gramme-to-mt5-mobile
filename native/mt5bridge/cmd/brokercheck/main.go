// Public, credential-free broker discovery diagnostic. No trading or login.
package main

import (
 "context"
 "crypto/tls"
 "crypto/x509"
 "errors"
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
 var companies []mtapi.CompanyResults
 for _,query:=range []string{"PUPrime-Live 6","PU Prime","PUPrime"}{
  found,err:=mtapi.SearchMQ(ctx,query,httpClient)
  if err!=nil{fmt.Println("Official directory lookup unavailable for",query);continue}
  fmt.Printf("Official directory lookup %q returned %d companies\n",query,len(found))
  companies=append(companies,found...)
 }
 seen:=map[string]bool{}
 count:=0
 for _,company:=range companies{
  for _,s:=range company.Results{
   if !strings.EqualFold(s.Name,"PUPrime-Live 6"){continue}
   fmt.Printf("Exact server match: %s; directory demo flag: %t\n",s.Name,s.IsDemo)
   fmt.Printf("Listed server: %s (%s)\n",s.Name,company.Company)
   for _,address:=range s.Access{
    if count>=12||ctx.Err()!=nil{break}
    if seen[address]{continue};seen[address]=true;
    count++
    host,port,e:=net.SplitHostPort(address)
    if e!=nil{host=address;port="443"}
    if net.ParseIP(host)!=nil{fmt.Println("  IP endpoint: requires independently verified TLS identity; not used for login");continue}
    if !strings.Contains(host,".")||strings.ContainsAny(host," /\\"){continue}
    endpoint:=net.JoinHostPort(host,port)
    dialCtx,stop:=context.WithTimeout(ctx,4*time.Second)
    c,e:=(&tls.Dialer{NetDialer:&net.Dialer{Timeout:4*time.Second},Config:&tls.Config{ServerName:host,MinVersion:tls.VersionTLS12}}).DialContext(dialCtx,"tcp",endpoint)
    if e!=nil{var hostname x509.HostnameError
     var authority x509.UnknownAuthorityError
     var invalid x509.CertificateInvalidError
     switch {
     case errors.As(e,&hostname):
      fmt.Printf("  %s: certificate hostname mismatch (not trusted for this address)\n",endpoint)
      if cert:=hostname.Certificate;cert!=nil{
       fmt.Printf("  Observed certificate DNS names: %q; subject: %q; issuer: %q\n",cert.DNSNames,cert.Subject.CommonName,cert.Issuer.CommonName)
       fmt.Printf("  Observed validity: %s to %s\n",cert.NotBefore.UTC().Format(time.RFC3339),cert.NotAfter.UTC().Format(time.RFC3339))
       fmt.Println("  Observed certificate names are untrusted evidence, not permission to authenticate.")
      }
     case errors.As(e,&authority):fmt.Printf("  %s: certificate authority not trusted\n",endpoint)
     case errors.As(e,&invalid):fmt.Printf("  %s: certificate invalid: %v\n",endpoint,invalid.Reason)
     default:fmt.Printf("  %s: TLS error: %v\n",endpoint,e)
     }}else{fmt.Printf("  %s: TLS verified; protocol and account type not yet verified\n",endpoint);c.Close()}
    stop()
   }
  }
 }
 if count==0{fmt.Println("No matching access point found; request broker-confirmed endpoint.")}
}
