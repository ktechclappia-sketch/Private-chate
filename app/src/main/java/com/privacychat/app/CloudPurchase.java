package com.privacychat.app;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONObject;
import org.json.JSONArray;
final class CloudPurchase {
 static final class InactiveDeviceException extends java.io.IOException {
  InactiveDeviceException() { super("This device session is inactive. Sign in again."); }
 }
 static String request(String path,String token,JSONObject body)throws Exception{
 if(token==null||token.isEmpty())throw new IllegalArgumentException("Login required");
 HttpsURLConnection c=(HttpsURLConnection)new URL(CloudConfig.URL+path).openConnection();
 try{
 c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(15000);
 c.setRequestProperty("apikey",CloudConfig.PUBLIC_KEY);
 c.setRequestProperty("Authorization","Bearer "+token);
 if(body!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(java.io.OutputStream o=c.getOutputStream()){o.write(body.toString().getBytes(StandardCharsets.UTF_8));}}
 int code=c.getResponseCode();
 if(code<200||code>=300){
  String responseBody=readError(c.getErrorStream());
  if(code==409 && path.equals("/rest/v1/rpc/privacy_chat_action")){
   try{
    if("PT409".equals(new JSONObject(responseBody).optString("code")))
     throw new InactiveDeviceException();
   }catch(org.json.JSONException ignored){ /* Use the server message for non-session conflicts. */ }
  }
  String detail=errorDetail(responseBody);
  throw new java.io.IOException("Cloud request failed ("+code+")"+(detail.isEmpty()?"":": "+detail));
 }
 try(java.io.InputStream in=c.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toString("UTF-8");}
 }finally{c.disconnect();}
 }
 private static String readError(InputStream in) throws java.io.IOException {
  if(in==null)return "";
  byte[] buffer=new byte[2048];
  java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
  int remaining=8192;
  while(remaining>0){
   int read=in.read(buffer,0,Math.min(remaining,buffer.length));
   if(read<0)break;
   out.write(buffer,0,read);
   remaining-=read;
  }
  return out.toString("UTF-8");
 }
 private static String errorDetail(String raw){
  if(raw==null||raw.trim().isEmpty())return "";
  try{
   JSONObject error=new JSONObject(raw);
   String message=error.optString("message",error.optString("msg",error.optString("error_description",error.optString("error",""))));
   String details=error.optString("details","");
   String hint=error.optString("hint","");
   if(!details.isEmpty())message+=(message.isEmpty()?"":" · ")+details;
   if(!hint.isEmpty())message+=(message.isEmpty()?"":" · ")+hint;
   if(!message.isEmpty())return message.length()>500?message.substring(0,500):message;
  }catch(org.json.JSONException ignored){ /* Fall back to the response text. */ }
  String text=raw.trim();
  return text.length()>500?text.substring(0,500):text;
 }
 static JSONArray subscription(String token)throws Exception{return new JSONArray(request("/rest/v1/privacy_subscriptions?select=starts_at,ends_at",token,null));}
 static void requestRenewal(String token)throws Exception{
  request("/rest/v1/rpc/privacy_request_renewal",token,new JSONObject());
 }
 static JSONArray paymentRequests(String token)throws Exception{
  JSONObject body=new JSONObject().put("op","my_requests").put("args",new JSONObject());
  return new JSONArray(request("/rest/v1/rpc/privacy_payment_request_action",token,body));
 }
 static String uploadProof(String token,String userId,String requestId,byte[] jpeg)throws Exception{
  if(!userId.matches("[0-9a-fA-F-]{36}")||!requestId.matches("[0-9a-fA-F-]{36}")||jpeg==null||jpeg.length<4||jpeg.length>5242880)
   throw new IllegalArgumentException("Invalid payment proof");
  String name=UUID.randomUUID().toString()+".jpg";
  String path=userId+"/"+requestId+"/"+name;
  HttpsURLConnection c=(HttpsURLConnection)new URL(CloudConfig.URL+"/storage/v1/object/privacy-payment-proofs/"+path).openConnection();
  try{
   c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(15000);c.setReadTimeout(20000);
   c.setRequestProperty("apikey",CloudConfig.PUBLIC_KEY);c.setRequestProperty("Authorization","Bearer "+token);
   c.setRequestProperty("Content-Type","image/jpeg");c.setRequestProperty("x-upsert","false");
   c.setFixedLengthStreamingMode(jpeg.length);
   try(java.io.OutputStream o=c.getOutputStream()){o.write(jpeg);}
   int code=c.getResponseCode();
   if(code<200||code>=300)throw new java.io.IOException("Screenshot upload failed: "+code);
   return path;
  }finally{c.disconnect();}
 }
 static void submitProof(String token,String userId,String requestId,String utr,byte[] jpeg)throws Exception{
  String path=uploadProof(token,userId,requestId,jpeg);
  JSONObject args=new JSONObject().put("request_id",requestId).put("utr_number",utr.trim()).put("screenshot_path",path);
  JSONObject body=new JSONObject().put("op","submit_proof").put("args",args);
  request("/rest/v1/rpc/privacy_payment_request_action",token,body);
 }
 static String createPaymentLink(String token)throws Exception{
  String response=request("/functions/v1/create-razorpay-payment-link",token,new JSONObject());
  JSONObject result=new JSONObject(response);
  String url=result.optString("checkout_url","");
  if(!url.matches("^https://rzp\\.io/.+"))throw new java.io.IOException("Secure payment link was not returned.");
  return url;
 }

}
