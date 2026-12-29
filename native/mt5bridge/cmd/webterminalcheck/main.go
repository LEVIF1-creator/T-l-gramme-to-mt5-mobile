// Public HTTPS and WebSocket availability check; no account credentials,
// no MT5 protocol authentication and no order requests.
package main

import (
 "context"
 "crypto/rand"
 "crypto/sha1"
 "encoding/base64"
 "fmt"
 "io"
 "net/http"
 "net/url"
 "regexp"
 "strings"
 "time"
)
func main(){
 ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
 client:=&http.Client{Timeout:10*time.Second,CheckRedirect:func(r *http.Request,v []*http.Request)error{return http.ErrUseLastResponse}}
 base:="https://metatraderweb.puprime.com/"
 req,_:=http.NewRequestWithContext(ctx,"GET",base,nil)
 r,e:=client.Do(req)
 if e!=nil{fmt.Println("Official web terminal HTTPS failed");return}
 raw,e:=io.ReadAll(io.LimitReader(r.Body,2<<20));r.Body.Close()
 fmt.Println("Official web terminal HTTPS status:",r.StatusCode)
 if e==nil{
  seen:=map[string]bool{}
  re:=regexp.MustCompile("(?i)<(?:iframe|script)\\b[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']")
  b,_:=url.Parse(base)
  for _,m:=range re.FindAllStringSubmatch(string(raw),50){
   u,e:=url.Parse(m[1]);if e!=nil{continue};u=b.ResolveReference(u)
   if u.Scheme!="https"{continue}
   v:=u.Scheme+"://"+u.Host+u.EscapedPath()
   if !seen[v]{fmt.Println("Public page resource:",v);seen[v]=true}
  }
 }
 key:=make([]byte,16);if _,e:=rand.Read(key);e!=nil{return}
 encoded:=base64.StdEncoding.EncodeToString(key)
 req,_=http.NewRequestWithContext(ctx,"GET",base+"terminal",nil)
 req.Header.Set("Connection","Upgrade");req.Header.Set("Upgrade","websocket")
 req.Header.Set("Sec-WebSocket-Key",encoded);req.Header.Set("Sec-WebSocket-Version","13")
 req.Header.Set("Origin",strings.TrimSuffix(base,"/"))
 r,e=client.Do(req);if e!=nil{fmt.Println("Public WebSocket handshake unavailable");return};defer r.Body.Close()
 fmt.Println("Public /terminal handshake HTTP status:",r.StatusCode)
 h:=sha1.Sum([]byte(encoded+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
 if r.StatusCode==101&&r.Header.Get("Sec-WebSocket-Accept")==base64.StdEncoding.EncodeToString(h[:]){fmt.Println("WebSocket handshake verified; broker protocol and account not verified")}else{fmt.Println("No verified MTAPI-compatible endpoint established")}
}
