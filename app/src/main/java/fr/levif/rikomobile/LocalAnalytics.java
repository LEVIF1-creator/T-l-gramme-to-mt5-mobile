package fr.levif.rikomobile;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
final class LocalAnalytics {
 static JSONObject report(String key,JSONObject refs)throws Exception{
  byte[] body=refs.toString().getBytes(StandardCharsets.UTF_8);
  if(body.length>10000000)throw new IOException("Too large");
  HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:8088/v1/report").openConnection(Proxy.NO_PROXY);
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(3000);c.setReadTimeout(45000);
   c.setRequestMethod("POST");c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
   c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Content-Type","application/json");
   try(OutputStream o=c.getOutputStream()){o.write(body);}
   if(c.getResponseCode()!=200)throw new IOException("Rejected");
   try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
    byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>2000000)throw new IOException("Too large");out.write(b,0,n);}
    JSONObject result=new JSONObject(out.toString("UTF-8"));if(!"OBSERVATION_ONLY".equals(result.optString("mode")))throw new IOException("Invalid mode");return result;
   }
  }finally{c.disconnect();}
 }
}
