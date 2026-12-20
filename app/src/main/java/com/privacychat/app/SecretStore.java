package com.privacychat.app;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
final class SecretStore {
 private final SharedPreferences prefs;
 private final String prefix;
 SecretStore(Context context,String userId){
 if(userId==null||!userId.matches("[0-9a-fA-F-]{36}"))throw new IllegalArgumentException("Invalid account");
 prefs=context.getSharedPreferences("private_lock",Context.MODE_PRIVATE);prefix=userId+":";
 }
 boolean configured(){return prefs.contains(prefix+"owner")&&prefs.contains(prefix+"restricted");}
 boolean usesPins(){return prefs.getBoolean(prefix+"pin4",false);}
 private static boolean validPin(char[] code){
  if(code.length!=4)return false;
  for(char digit:code)if(digit<'0'||digit>'9')return false;
  return true;
 }
 synchronized void configure(char[] owner,char[] restricted,boolean upgrade)throws Exception{
  savePins(owner,restricted,upgrade,false);
 }
 // MainActivity calls this only after fresh cloud authentication for the same account.
 synchronized void replaceAfterReauthentication(char[] owner,char[] restricted)throws Exception{
  savePins(owner,restricted,false,true);
 }
 private void savePins(char[] owner,char[] restricted,boolean upgrade,boolean recovery)throws Exception{
 try{
 if(recovery ? !configured() : (usesPins()||configured()!=upgrade))throw new IllegalStateException("Lock setup has changed");
 if(!validPin(owner)||!validPin(restricted))throw new IllegalArgumentException("Enter exactly four digits for each PIN");
 if(Arrays.equals(owner,restricted))throw new IllegalArgumentException("PINs must differ");
 String a=SecretVerifier.create(owner),b=SecretVerifier.create(restricted);
 if(!prefs.edit().putString(prefix+"owner",a).putString(prefix+"restricted",b).putBoolean(prefix+"pin4",true).remove(prefix+"failures").remove(prefix+"retryAt").commit())throw new IllegalStateException("Save failed");
 }finally{Arrays.fill(owner,'\0');Arrays.fill(restricted,'\0');}
 }
 long retryDelay(){return Math.max(0,Math.min(30000,prefs.getLong(prefix+"retryAt",0)-System.currentTimeMillis()));}
 synchronized int unlock(char[] password)throws Exception{
 try{
 if(!configured()||retryDelay()>0)return 0;
 boolean a=SecretVerifier.verify(password,prefs.getString(prefix+"owner",null));
 boolean b=SecretVerifier.verify(password,prefs.getString(prefix+"restricted",null));
 int failures=a||b?0:prefs.getInt(prefix+"failures",0)+1;
 long retryAt=failures>=5?System.currentTimeMillis()+30000:0;
 if(!prefs.edit().putInt(prefix+"failures",failures).putLong(prefix+"retryAt",retryAt).commit())
     throw new IllegalStateException("Unable to update lock state");
 return a?1:b?2:0;
 }finally{Arrays.fill(password,'\0');}
 }
}

