package mt5bridge

import (
 "bufio"
 "context"
 "encoding/json"
 "errors"
 "fmt"
 "os"
 "regexp"
 "strings"
 "testing"
 "time"

 "github.com/voorz/mtapi"
)

// Only allowlisted stage names are printed. Never print an upstream raw error,
// credentials, account number, balance, or group name.
func connectionFailureStage(err error) string {
 if err==nil{return "OK"}
 msg:=err.Error()
 switch {
 case strings.HasPrefix(msg,"mtapi: load account:"):return "ACCOUNT_INITIAL_READ_FAILED"
 case strings.HasPrefix(msg,"mtapi: load symbols:"):return "SYMBOL_INITIAL_READ_FAILED"
 case strings.Contains(msg,"auth handshake failed")||strings.Contains(msg,"auth response too short"):return "PROTOCOL_HANDSHAKE_FAILED"
 case strings.Contains(msg,"login failed"):return "LOGIN_REJECTED_OR_INVALID_REPLY"
 case errors.Is(err,mtapi.ErrAuth):return "AUTHENTICATION_FAILED"
 case errors.Is(err,mtapi.ErrTimeout)||errors.Is(err,context.DeadlineExceeded):return "PROTOCOL_TIMEOUT"
 case errors.Is(err,mtapi.ErrConnection):return "TRANSPORT_OR_PROTOCOL_DISCONNECTED"
 default:return "UNCLASSIFIED_CONNECTION_FAILURE"
 }
}

func TestConnectionFailureStages(t *testing.T){
 for _,c:=range []struct{err error;want string}{
 {nil,"OK"},
 {fmt.Errorf("mtapi: load account: %w",mtapi.ErrTimeout),"ACCOUNT_INITIAL_READ_FAILED"},
 {fmt.Errorf("mtapi: load symbols: %w",mtapi.ErrTimeout),"SYMBOL_INITIAL_READ_FAILED"},
 {fmt.Errorf("%w: auth handshake failed: response code 1",mtapi.ErrAuth),"PROTOCOL_HANDSHAKE_FAILED"},
 {fmt.Errorf("%w: login failed",mtapi.ErrAuth),"LOGIN_REJECTED_OR_INVALID_REPLY"},
 {mtapi.ErrAuth,"AUTHENTICATION_FAILED"},
 {mtapi.ErrTimeout,"PROTOCOL_TIMEOUT"},
 {mtapi.ErrConnection,"TRANSPORT_OR_PROTOCOL_DISCONNECTED"},
 {errors.New("private account details"),"UNCLASSIFIED_CONNECTION_FAILURE"},
 }{if got:=connectionFailureStage(c.err);got!=c.want{t.Fatalf("expected %s, got %s",c.want,got)}}
}

func TestLocalRealConnectionDiagnostic(t *testing.T){
 if os.Getenv("RIKO_LOCAL_READ_DIAGNOSTIC")!="1"{t.Skip("local read-only diagnostic only")}
 in:=bufio.NewScanner(os.Stdin)
 read:=func()string{if !in.Scan(){t.Fatal("RIKO_RESULT=INPUT_MISSING")};return in.Text()}
 login,pwd,server,host:=read(),read(),read(),read()
 cfg,e:=config(login,pwd,server,host,"REAL_READ_ONLY")
 if e!=nil{t.Fatal("RIKO_RESULT=INPUT_INVALID")}
 raw,e:=ProbeEndpoint(host)
 var probe struct{Stage string;HTTP int;TLS,WebSocket bool}
 if e!=nil||json.Unmarshal([]byte(raw),&probe)!=nil{t.Fatal("RIKO_RESULT=PROBE_INVALID")}
 fmt.Printf("RIKO_TRANSPORT: TLS=%t WEBSOCKET=%t HTTP=%d\n",probe.TLS,probe.WebSocket,probe.HTTP)
 if !probe.TLS||!probe.WebSocket{t.Fatal("RIKO_RESULT=TLS_OR_WEBSOCKET_FAILED")}
 // Same execution configuration as the real-account activation, but
 // only authenticate and read. No order methods are called here.
 cfg.Execution=mtapi.ExecutionMarket
 ctx,cancel:=context.WithTimeout(context.Background(),25*time.Second);defer cancel()
 c,e:=mtapi.Dial(ctx,cfg)
 if e!=nil{t.Fatal("RIKO_RESULT="+connectionFailureStage(e))}
 defer c.Close()
 fmt.Println("RIKO_LOGIN=SESSION_ESTABLISHED")
 a,e:=c.Account(ctx)
 if e!=nil{t.Fatal("RIKO_RESULT=ACCOUNT_SECOND_READ_FAILED")}
 // Server names are not secrets, but refuse unexpected record contents.
 safeServer:=func(s string)string{
  if strings.TrimSpace(s)==""{return "(EMPTY)"}
  if !regexp.MustCompile("^[A-Za-z0-9][A-Za-z0-9 ._-]{0,79}$").MatchString(strings.TrimSpace(s)){return "(UNRECOGNIZED_FORMAT)"}
  return strings.TrimSpace(s)
 }
 fmt.Printf("RIKO_SERVER_EXPECTED=%q\n",safeServer(cfg.Server))
 fmt.Printf("RIKO_SERVER_REPORTED=%q\n",safeServer(a.Server))
 fmt.Printf("RIKO_LOGIN_MATCH=%t GROUP_PRESENT=%t\n",a.Login>0&&uint64(a.Login)==cfg.Login,a.Group!="")
 if !verifyAccount(a,cfg){t.Fatal("RIKO_RESULT=ACCOUNT_SERVER_MISMATCH")}
 if a.Group==""{t.Fatal("RIKO_RESULT=ACCOUNT_GROUP_MISSING")}
 fmt.Println("RIKO_RESULT=CONNECTION_OK_NO_ORDER")
}
