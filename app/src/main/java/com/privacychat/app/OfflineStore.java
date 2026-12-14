package com.privacychat.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;

/** Encrypted, app-private chat cache and durable send queue for offline use. */
final class OfflineStore extends SQLiteOpenHelper {
    private static final String DB_NAME = "privacy_chat_offline.db";
    private static final int DB_VERSION = 1;
    private static final String KEY_ALIAS = "privacy_chat_offline_cache_v1";
    private static final long OFFLINE_GRACE_MS = 24L * 60L * 60L * 1000L;
    private SecretKey secretKey;

    OfflineStore(Context context) { super(context.getApplicationContext(), DB_NAME, null, DB_VERSION); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE cache (user_id TEXT NOT NULL, kind TEXT NOT NULL, room_id TEXT NOT NULL, item_key TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(user_id,kind,room_id,item_key))");
        db.execSQL("CREATE TABLE outbox (client_id TEXT PRIMARY KEY, user_id TEXT NOT NULL, room_id TEXT NOT NULL, payload TEXT NOT NULL, created_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX outbox_user_room ON outbox(user_id,room_id,created_at)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {}

    private synchronized SecretKey key() throws Exception {
        if (secretKey != null) return secretKey;
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) {
            secretKey = (SecretKey) store.getKey(KEY_ALIAS, null);
            return secretKey;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        secretKey = generator.generateKey();
        return secretKey;
    }
    private String encrypt(String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] combined = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        return Base64.encodeToString(combined, Base64.NO_WRAP);
    }
    private String decrypt(String value) throws Exception {
        byte[] combined = Base64.decode(value, Base64.NO_WRAP);
        if (combined.length < 29) throw new IOException("Offline cache is unavailable.");
        byte[] iv = new byte[12];
        byte[] encrypted = new byte[combined.length - iv.length];
        System.arraycopy(combined, 0, iv, 0, iv.length);
        System.arraycopy(combined, iv.length, encrypted, 0, encrypted.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }
    private void put(String user,String kind,String room,String item,String payload) throws Exception {
        ContentValues v = new ContentValues();
        v.put("user_id", user); v.put("kind", kind); v.put("room_id", room);
        v.put("item_key", item); v.put("payload", encrypt(payload));
        getWritableDatabase().insertWithOnConflict("cache", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }
    private String get(String user,String kind,String room,String item) throws Exception {
        try (Cursor c=getReadableDatabase().query("cache",new String[]{"payload"},
                "user_id=? AND kind=? AND room_id=? AND item_key=?",
                new String[]{user,kind,room,item},null,null,null)) {
            return c.moveToFirst() ? decrypt(c.getString(0)) : null;
        }
    }
    void saveAccess(String user,JSONObject access) throws Exception {
        JSONObject saved = new JSONObject(access.toString()).put("_offline_cached_at",System.currentTimeMillis());
        put(user,"access","","current",saved.toString());
    }
    JSONObject cachedAccess(String user) throws Exception {
        String raw=get(user,"access","","current");
        if (raw == null) throw new IOException("Connect to the internet once to load this account.");
        JSONObject access=new JSONObject(raw);
        long saved=access.optLong("_offline_cached_at");
        if (saved <= 0 || System.currentTimeMillis()-saved > OFFLINE_GRACE_MS || !access.optBoolean("active"))
            throw new IOException("Offline access is unavailable or expired. Connect to the internet.");
        String end=access.optString("end","");
        try { if (!end.isEmpty() && !"null".equals(end) && Instant.parse(end).toEpochMilli() <= System.currentTimeMillis())
            throw new IOException("Subscription has expired. Connect to the internet to renew."); }
        catch (java.time.format.DateTimeParseException ignored) { }
        access.put("offline",true);
        return access;
    }
    boolean hasFreshActiveAccess(String user) {
        try { cachedAccess(user); return true; } catch(Exception ignored) { return false; }
    }
    void saveRooms(String user,JSONArray rooms) throws Exception { put(user,"rooms","","all",rooms.toString()); }
    JSONArray cachedRooms(String user) throws Exception {
        String raw=get(user,"rooms","","all");
        if(raw==null) throw new IOException("No conversations are saved for offline use yet.");
        return new JSONArray(raw);
    }
    void saveMessages(String user,String room,JSONArray incoming,Long before) throws Exception {
        JSONArray prior;
        String raw=get(user,"messages",room,"all");
        prior=raw==null?new JSONArray():new JSONArray(raw);
        LinkedHashMap<String,JSONObject> merged=new LinkedHashMap<>();
        java.util.HashSet<String> incomingKeys=new java.util.HashSet<>();
        long oldest=Long.MAX_VALUE;
        for(int i=0;i<incoming.length();i++){
            JSONObject m=incoming.getJSONObject(i);
            merged.put(messageKey(m),m);
            incomingKeys.add(messageKey(m));
            long id=m.optLong("id");
            if(id>0&&id<oldest)oldest=id;
        }
        java.util.ArrayList<String> removedPhotoIds=new java.util.ArrayList<>();
        if(before==null){
            for(int i=0;i<prior.length();i++){
                JSONObject m=prior.getJSONObject(i);
                long id=m.optLong("id");
                boolean pending=m.optBoolean("offline_pending")||id<=0;
                boolean keep=pending || (incoming.length()>=40 && id>0 && id<oldest);
                if(keep)merged.put(messageKey(m),m);
                else if(id>0&&!incomingKeys.contains(messageKey(m)))removedPhotoIds.add(Long.toString(id));
            }
        } else {
            for(int i=0;i<prior.length();i++){
                JSONObject m=prior.getJSONObject(i);
                if(!merged.containsKey(messageKey(m)))merged.put(messageKey(m),m);
            }
        }
        JSONArray out=new JSONArray();
        for(Map.Entry<String,JSONObject> entry:merged.entrySet()) out.put(entry.getValue());
        put(user,"messages",room,"all",out.toString());
        for(String id:removedPhotoIds)getWritableDatabase().delete("cache","user_id=? AND kind='photo' AND room_id=? AND item_key=?",new String[]{user,room,id});
    }
    void deleteCachedMessage(String user,String room,String id) throws Exception {
        String raw=get(user,"messages",room,"all");
        if(raw!=null){
            JSONArray prior=new JSONArray(raw), out=new JSONArray();
            for(int i=0;i<prior.length();i++){
                JSONObject m=prior.getJSONObject(i);
                if(!id.equals(m.optString("id")))out.put(m);
            }
            put(user,"messages",room,"all",out.toString());
        }
        getWritableDatabase().delete("cache","user_id=? AND kind='photo' AND room_id=? AND item_key=?",new String[]{user,room,id});
    }
    JSONArray cachedMessages(String user,String room,Long before) throws Exception {
        String raw=get(user,"messages",room,"all");
        if(raw==null) throw new IOException("Open this conversation online once to save it for offline use.");
        JSONArray out=new JSONArray();
        JSONArray prior=new JSONArray(raw);
        for(int i=0;i<prior.length();i++){
            JSONObject m=prior.getJSONObject(i);
            long id=m.optLong("id");
            if(before==null || id==0 || id<before) out.put(m);
        }
        JSONArray pending=pendingForRoom(user,room);
        for(int i=0;i<pending.length();i++) out.put(pending.getJSONObject(i));
        return out;
    }
    private String messageKey(JSONObject m) {
        String client=m.optString("client_id","");
        return client.isEmpty() ? "id:"+m.optString("id","") : "client:"+client;
    }
    void savePhoto(String user,String room,String id,String base64) throws Exception { put(user,"photo",room,id,base64); }
    String cachedPhoto(String user,String room,String id) throws Exception {
        String value=get(user,"photo",room,id);
        if(value==null) throw new IOException("This photo is not saved offline yet. Connect to the internet to open it.");
        return value;
    }
    void enqueue(String user,String email,JSONObject args) throws Exception {
        String client=args.optString("client_id","");
        if(client.isEmpty()) throw new IOException("Could not queue this message. Please try again.");
        String room=args.optString("room","");
        if(room.isEmpty()) throw new IOException("Conversation unavailable offline.");
        JSONObject payload=new JSONObject(args.toString());
        payload.put("_local_email", email);
        long now=System.currentTimeMillis();
        java.text.SimpleDateFormat formatter = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        formatter.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String stamp = formatter.format(new java.util.Date(now));
        JSONObject local=new JSONObject().put("id",-now).put("client_id",client)
                .put("room",room).put("email",email).put("body",payload.optString("body",""))
                .put("photo",!payload.optString("photo","").isEmpty()).put("sent_at",stamp)
                .put("offline_pending",true);
        ContentValues v=new ContentValues();
        v.put("client_id",client);v.put("user_id",user);v.put("room_id",room);
        v.put("payload",encrypt(payload.toString()));v.put("created_at",now);
        getWritableDatabase().insertWithOnConflict("outbox",null,v,SQLiteDatabase.CONFLICT_REPLACE);
        saveMessages(user,room,new JSONArray().put(local),null);
        String photo = payload.optString("photo", "");
        if (!photo.isEmpty()) savePhoto(user, room, Long.toString(-now), photo);
    }
    JSONArray pendingForRoom(String user,String room) throws Exception {
        JSONArray result=new JSONArray();
        try(Cursor c=getReadableDatabase().query("outbox",new String[]{"payload","created_at"},
                "user_id=? AND room_id=?",new String[]{user,room},null,null,"created_at")) {
            while(c.moveToNext()) {
                JSONObject payload=new JSONObject(decrypt(c.getString(0)));
                long created=c.getLong(1);
                java.text.SimpleDateFormat formatter = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
                formatter.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                JSONObject local=new JSONObject().put("id",-created).put("client_id",payload.optString("client_id"))
                        .put("room",room).put("email",payload.optString("_local_email","Member"))
                        .put("body",payload.optString("body","")).put("photo",!payload.optString("photo","").isEmpty())
                        .put("sent_at",formatter.format(new java.util.Date(created))).put("offline_pending",true);
                result.put(local);
            }
        }
        return result;
    }
    JSONArray pending(String user) throws Exception {
        JSONArray result=new JSONArray();
        try(Cursor c=getReadableDatabase().query("outbox",new String[]{"payload"},
                "user_id=?",new String[]{user},null,null,"created_at")) {
            while(c.moveToNext()) result.put(new JSONObject(decrypt(c.getString(0))));
        }
        return result;
    }
    void removePending(String clientId) { getWritableDatabase().delete("outbox","client_id=?",new String[]{clientId}); }
    void clearUser(String user) {
        getWritableDatabase().delete("cache","user_id=?",new String[]{user});
        getWritableDatabase().delete("outbox","user_id=?",new String[]{user});
    }
}