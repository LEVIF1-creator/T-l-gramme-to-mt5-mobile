package mt5bridge

import (
 "context"
 "crypto/rand"
 "crypto/sha1"
 "crypto/tls"
 "encoding/base64"
 "encoding/json"
 "errors"
 "net"
 "net/http"
 "net/url"
 "regexp"
 "strconv"
 "strings"
 "time"

 "github.com/voorz/mtapi"
)

// DiscoverServer uses only the official MetaQuotes directory, with no
// credentials. A directory entry is not an authenticated trading endpoint.
func DiscoverServer(server string)(string,error){
 server=strings.TrimSpace(server)
 if !regexp.MustCompile("^[A-Za-z0-9][A-Za-z0-9 ._-]{0,79}$").MatchString(server){return "",errors.New("invalid server name")}
 ctx,cancel:=context.WithTimeout(context.Background(),15*time.Second);defer cancel()
 client:=&http.Client{Timeout:12*time.Second,CheckRedirect:func(r *http.Request,v []*http.Request)error{return http.ErrUseLastResponse}}
 companies,err:=mtapi.SearchMQ(ctx,server,client);if err!=nil{return "",errors.New("official directory unavailable")}
 type candidate struct{Endpoint string; DNS bool}
 out:=struct{Server string;Found bool;Candidates []candidate;Warning string}{Server:server,Candidates:[]candidate{},Warning:"Directory entries require independent broker confirmation. No credentials sent."}
 seen:=map[string]bool{}
 for _,company:=range companies{for _,s:=range company.Results{
  if !strings.EqualFold(s.Name,server){continue};out.Found=true
  for _,a:=range s.Access{if seen[a]||len(out.Candidates)>=30{continue};seen[a]=true
   h,p,e:=net.SplitHostPort(a);if e!=nil{continue}
   n,e:=strconv.ParseUint(p,10,16);if e!=nil||n==0{continue}
   dns:=hostnamePattern.MatchString(h)&&net.ParseIP(h)==nil&&!strings.HasSuffix(strings.ToLower(h),".local")
   if !dns&&net.ParseIP(h)==nil{continue}
   out.Candidates=append(out.Candidates,candidate{net.JoinHostPort(h,p),dns})
  }
 }}
 data,e:=json.Marshal(out);return string(data),e
}

// ProbeEndpoint checks DNS/TCP/TLS and the public WebSocket upgrade only.
// It never authenticates, sends an order or bypasses certificate checks.
func ProbeEndpoint(endpoint string)(string,error){
 cfg,e:=config("1","probe-no-credentials","diagnostic",endpoint,"DEMO");if e!=nil{return "",e}
 host,_,_:=net.SplitHostPort(cfg.Host)
 ctx,cancel:=context.WithTimeout(context.Background(),18*time.Second);defer cancel()
 out:=struct{Endpoint,Stage string;HTTP int;TLS,WebSocket bool}{Endpoint:cfg.Host,Stage:"TCP_TLS"}
 tr:=&http.Transport{TLSClientConfig:&tls.Config{ServerName:host,MinVersion:tls.VersionTLS12},DialContext:(&net.Dialer{Timeout:6*time.Second}).DialContext,DisableKeepAlives:true,ForceAttemptHTTP2:false,TLSHandshakeTimeout:6*time.Second,ResponseHeaderTimeout:6*time.Second}
 defer tr.CloseIdleConnections()
 client:=&http.Client{Transport:tr,Timeout:15*time.Second,CheckRedirect:func(r *http.Request,v []*http.Request)error{return http.ErrUseLastResponse}}
 key:=make([]byte,16);if _,e=rand.Read(key);e!=nil{return "",errors.New("probe setup failed")}
 encoded:=base64.StdEncoding.EncodeToString(key)
 u:=url.URL{Scheme:"https",Host:cfg.Host,Path:"/terminal"}
 req,e:=http.NewRequestWithContext(ctx,"GET",u.String(),nil);if e!=nil{return "",errors.New("invalid endpoint")}
 req.Header.Set("Connection","Upgrade");req.Header.Set("Upgrade","websocket")
 req.Header.Set("Sec-WebSocket-Key",encoded);req.Header.Set("Sec-WebSocket-Version","13")
 req.Header.Set("Origin","https://"+cfg.Host)
 r,e:=client.Do(req)
 if e==nil{defer r.Body.Close();out.TLS=r.TLS!=nil&&len(r.TLS.VerifiedChains)>0;out.HTTP=r.StatusCode;out.Stage="HTTP"
  h:=sha1.Sum([]byte(encoded+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
  out.WebSocket=out.TLS&&r.StatusCode==101&&r.Header.Get("Sec-WebSocket-Accept")==base64.StdEncoding.EncodeToString(h[:])
  if out.WebSocket{out.Stage="WEBSOCKET"}
 }
 data,e:=json.Marshal(out);return string(data),e
}
