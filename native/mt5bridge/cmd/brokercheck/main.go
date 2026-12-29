// Public, credential-free broker discovery diagnostic. No trading or login.
package main

import (
 "context"
 "crypto/rand"
 "crypto/sha1"
 "encoding/base64"
 "io"
 "net/url"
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
 for _,query:=range []string{"PUPrime-Live 6","PU Prime"}{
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
     }}else{fmt.Printf("  %s: TLS verified; protocol and account type not yet verified\n",endpoint);c.Close();probeWebsocket(endpoint,host)}
    stop()
   }
  }
 }
 // The observed name is not yet a broker-attested identity. Probe only,
 // with normal CA and hostname verification, never sending credentials.

 // Corroborate candidate DNS with the exact official-directory access point.
 route:="acd69554582594acd.awsglobalaccelerator.com"
 identity:="www7.pumt5web.com"
 if !seen[route+":700"]{fmt.Println("Route no longer listed; stop");return}
 dnsCtx,done:=context.WithTimeout(context.Background(),10*time.Second);defer done()
 a,errA:=net.DefaultResolver.LookupHost(dnsCtx,route)
 b,errB:=net.DefaultResolver.LookupHost(dnsCtx,identity)
 cname,errC:=net.DefaultResolver.LookupCNAME(dnsCtx,identity)
 fmt.Printf("Directory route DNS: %v (error %v); candidate DNS: %v (error %v); candidate CNAME: %q (error %v)\n",a,errA,b,errB,cname,errC)
 same:=false
 for _,x:=range a{for _,y:=range b{if x==y{same=true}}}
 fmt.Printf("DNS address overlap: %t; direct CNAME match: %t\n",same,strings.EqualFold(strings.TrimSuffix(cname,"."),route))
 probeWebsocket(identity+":700",identity)
 probeWebsocket(route+":700",identity)
 // No account credentials or authentication sent.
 if count==0{fmt.Println("No matching access point found; request broker-confirmed endpoint.")}
}

func probeWebsocket(endpoint,identity string){
 ctx,cancel:=context.WithTimeout(context.Background(),9*time.Second);defer cancel()
 key:=make([]byte,16);if _,err:=rand.Read(key);err!=nil{return}
 encoded:=base64.StdEncoding.EncodeToString(key)
 // Route address and certificate identity are distinct; both must
 // eventually be independently authorized before any account login.
 transport:=&http.Transport{TLSClientConfig:&tls.Config{ServerName:identity,MinVersion:tls.VersionTLS12},DialContext:func(ctx context.Context,network,addr string)(net.Conn,error){return (&net.Dialer{Timeout:4*time.Second}).DialContext(ctx,network,endpoint)},TLSHandshakeTimeout:4*time.Second,ResponseHeaderTimeout:4*time.Second,DisableKeepAlives:true,ForceAttemptHTTP2:false}
 defer transport.CloseIdleConnections()
 client:=&http.Client{Transport:transport,Timeout:8*time.Second,CheckRedirect:func(r *http.Request,v []*http.Request)error{return http.ErrUseLastResponse}}
 u:=url.URL{Scheme:"https",Host:identity,Path:"/terminal"}
 req,err:=http.NewRequestWithContext(ctx,"GET",u.String(),nil);if err!=nil{return}
 req.Header.Set("Connection","Upgrade");req.Header.Set("Upgrade","websocket");req.Header.Set("Sec-WebSocket-Key",encoded);req.Header.Set("Sec-WebSocket-Version","13");req.Header.Set("Origin","https://"+identity)
 r,err:=client.Do(req);if err!=nil{fmt.Printf("Verified identity probe %s: %v\n",endpoint,err);return};defer r.Body.Close()
 hash:=sha1.Sum([]byte(encoded+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
 verified:=r.TLS!=nil&&len(r.TLS.VerifiedChains)>0
 upgrade:=verified&&r.StatusCode==101&&r.Header.Get("Sec-WebSocket-Accept")==base64.StdEncoding.EncodeToString(hash[:])
 fmt.Printf("Verified identity probe %s: TLS=%t HTTP=%d WebSocket=%t; no login attempted\n",endpoint,verified,r.StatusCode,upgrade)
 if r.StatusCode!=101{io.Copy(io.Discard,io.LimitReader(r.Body,1024))}
}
