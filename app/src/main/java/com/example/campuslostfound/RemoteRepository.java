package com.example.campuslostfound;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.*;
import java.net.*;
import java.io.*;
import java.util.*;

final class RemoteRepository {
    private final Context context;
    private final SharedPreferences prefs;
    static final String DEFAULT_URL="http://10.0.2.2:8765";
    RemoteRepository(Context c){context=c.getApplicationContext();prefs=context.getSharedPreferences("shared_service",Context.MODE_PRIVATE);}
    String url(){return prefs.getString("url",DEFAULT_URL);}
    String lastContact(){return guestPrefs().getString("contact_"+url(),"");}
    void rememberContact(String c){guestPrefs().edit().putString("contact_"+url(),c).apply();}
    private SharedPreferences guestPrefs(){return context.getSharedPreferences("guest_identity",Context.MODE_PRIVATE);}
    private static final Object GUEST_LOCK=new Object();
    private String guestKey(){
        synchronized(GUEST_LOCK){
            SharedPreferences p=guestPrefs();String name="key_"+url();String key=p.getString(name,"");
            if(key.isEmpty()){
                byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);
                key=Base64.encodeToString(bytes,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
                if(!p.edit().putString(name,key).commit())throw new IllegalStateException("無法儲存本機紀錄識別資料");
            }
            return key;
        }
    }
    boolean admin(){return !prefs.getString("token","").isEmpty() && "admin".equals(prefs.getString("role",""));}
    void configure(String address){
        try{
            URL u=new URL(address);
            if(!("https".equals(u.getProtocol())||("http".equals(u.getProtocol()) &&
                    (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0))
                    ||u.getHost().isEmpty()||u.getUserInfo()!=null||u.getQuery()!=null||u.getRef()!=null)throw new Exception();
            String normalized=address.replaceAll("/+$","");if(!normalized.equals(url()))prefs.edit().clear().putString("url",normalized).apply();
        }catch(Exception e){throw new IllegalStateException("請輸入 HTTPS 服務網址；測試版允許 HTTP");}
    }
    static JSONObject obj(Object... kv){
        JSONObject j=new JSONObject();
        try{for(int i=0;i<kv.length;i+=2)j.put((String)kv[i],kv[i+1]==null?JSONObject.NULL:kv[i+1]);}
        catch(JSONException e){throw new IllegalStateException(e);}
        return j;
    }
    private HttpURLConnection connection(String path,boolean post)throws IOException{
        HttpURLConnection c=(HttpURLConnection)new URL(url()+path).openConnection();
        c.setConnectTimeout(8000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);
        c.setRequestMethod(post?"POST":"GET");c.setRequestProperty("Accept","application/json");
        if(path.startsWith("/admin/")||path.equals("/logout")){
            if(admin())c.setRequestProperty("Authorization","Bearer "+prefs.getString("token",""));
        }else if(!path.equals("/login"))c.setRequestProperty("X-Guest-Key",guestKey());
        return c;
    }
    private Object request(String path,JSONObject b){
        HttpURLConnection c=null;
        try{
            c=connection(path,b!=null);
            if(b!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                byte[] data=b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=c.getOutputStream()){out.write(data);}}
            int code=c.getResponseCode();
            InputStream source=code>=200&&code<300?c.getInputStream():c.getErrorStream();
            String raw=source==null?"":new String(read(source,12*1024*1024),java.nio.charset.StandardCharsets.UTF_8);
            if(code<200||code>=300){
                if((code==401||code==403) && path.startsWith("/admin/"))clearSession();
                String msg="伺服器拒絕操作 ("+code+")";try{msg=new JSONObject(raw).optString("error",msg);}catch(Exception ignored){}
                throw new IllegalStateException(msg);
            }
            return new JSONTokener(raw).nextValue();
        }catch(IllegalStateException e){throw e;}
        catch(Exception e){throw new IllegalStateException("暫時無法連線，請確認網路或聯絡管理者後重試",e);}
        finally{if(c!=null)c.disconnect();}
    }
    private static byte[] read(InputStream in,int max)throws IOException{
        try(InputStream src=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=src.read(b))!=-1){if(out.size()+n>max)throw new IOException("資料超出大小限制");out.write(b,0,n);}
            return out.toByteArray();
        }
    }
    void loginAdmin(String user,String pass){
        JSONObject r=(JSONObject)request("/login",obj("username",user,"password",pass));
        if(!"admin".equals(r.optString("role")))throw new IllegalStateException("此帳號沒有管理權限");
        prefs.edit().putString("token",r.optString("token")).putString("username",r.optString("username")).putString("role",r.optString("role")).apply();
    }
    private void clearSession(){prefs.edit().remove("token").remove("username").remove("role").apply();}
    void logout(){try{request("/logout",obj());}finally{clearSession();}}
    private String s(JSONObject j,String key){return j.isNull(key)?null:j.optString(key,null);}
    List<Item> items(String path){
        JSONArray a=(JSONArray)request(path,null);List<Item> list=new ArrayList<>();
        for(int n=0;n<a.length();n++){JSONObject j=a.optJSONObject(n);if(j==null)continue;Item i=new Item();i.id=j.optInt("id");i.type=s(j,"type");i.name=s(j,"name");i.place=s(j,"place");i.category=s(j,"category");i.custody=s(j,"custody");i.publisherContact=s(j,"contact");i.status=s(j,"status");i.timeMillis=j.optLong("timeMillis");i.sourceLostId=j.optInt("sourceLostId");i.closedByFoundId=j.optInt("closedByFoundId");
            String photo=s(j,"photoPath");i.photoPath=photo==null?null:url()+photo;list.add(i);}
        return list;
    }
    List<Claim> claims(String path){
        JSONArray a=(JSONArray)request(path,null);List<Claim> list=new ArrayList<>();
        for(int n=0;n<a.length();n++){JSONObject j=a.optJSONObject(n);if(j==null)continue;Claim c=new Claim();c.id=j.optInt("id");c.itemId=j.optInt("itemId");c.contact=s(j,"contact");c.reason=s(j,"reason");c.appearance=s(j,"appearance");c.color=s(j,"color");c.brand=s(j,"brand");c.specialMark=s(j,"specialMark");c.lostTime=s(j,"lostTime");c.lostPlace=s(j,"lostPlace");c.createdAt=j.optLong("createdAt");c.reviewState=s(j,"reviewState");c.decisionReason=s(j,"decisionReason");c.lostItemId=j.optInt("lostItemId");c.waitingOther=j.optBoolean("waitingOther");c.itemName=s(j,"itemName");c.lostItemName=s(j,"lostItemName");c.lostItemPlace=s(j,"lostItemPlace");c.pickup=s(j,"pickup");c.pickupContact=s(j,"pickupContact");list.add(c);}
        return list;
    }
    List<ItemHistory> history(int id){
        JSONArray a=(JSONArray)request("/admin/items/"+id+"/history",null);List<ItemHistory> list=new ArrayList<>();
        for(int n=0;n<a.length();n++){JSONObject j=a.optJSONObject(n);if(j==null)continue;ItemHistory h=new ItemHistory();h.id=j.optLong("id");h.itemId=id;h.changedAt=j.optLong("changedAt");h.action=j.optString("action");h.oldName=s(j,"oldName");h.newName=s(j,"newName");h.oldPlace=s(j,"oldPlace");h.newPlace=s(j,"newPlace");h.oldStatus=s(j,"oldStatus");h.newStatus=s(j,"newStatus");h.actor=s(j,"actor");h.reason=s(j,"reason");list.add(h);}
        return list;
    }
    long publish(Item i,String contact)throws IOException{
        String photo=null;if(i.photoPath!=null){byte[] bytes=read(new FileInputStream(i.photoPath),5*1024*1024);photo=Base64.encodeToString(bytes,Base64.NO_WRAP);}
        JSONObject r=(JSONObject)request("/items",obj("type",i.type,"name",i.name,"place",i.place,"category",i.category,"custody",i.custody,"contact",contact,"timeMillis",i.timeMillis,"photo",photo,"sourceLostId",i.sourceLostId));rememberContact(contact);return r.optLong("id");
    }
    void submit(Claim c){request("/claims",obj("itemId",c.itemId,"contact",c.contact,"reason",c.reason,"appearance",c.appearance,"color",c.color,"brand",c.brand,"specialMark",c.specialMark,"lostTime",c.lostTime,"lostPlace",c.lostPlace,"lostItemId",c.lostItemId));rememberContact(c.contact);}
    void ownAction(Item i,String action,String name,String place){request("/my/items/"+i.id+"/"+action,obj("name",name,"place",place,"oldName",i.name,"oldPlace",i.place,"oldStatus",i.status));}
    void cancelClaim(int id){request("/my/claims/"+id+"/cancel",obj());}
    void decide(int id,boolean approve,String reason){request("/admin/claims/"+id+"/decide",obj("approve",approve,"reason",reason));}
    void reopen(int id,String expected,String reason){request("/admin/items/"+id+"/reopen",obj("expected",expected,"reason",reason));}
    void returned(int id,String expected,String recipient,String reason){request("/admin/items/"+id+"/return",obj("expected",expected,"recipient",recipient,"reason",reason));}
    void withdraw(int id,String expected,String reason){request("/admin/items/"+id+"/withdraw",obj("expected",expected,"reason",reason));}
    android.graphics.Bitmap adminPhoto(String path,int size)throws IOException{
        String prefix=url()+"/admin/items/";
        if(!path.startsWith(prefix))return photo(path,size);
        String relative=path.substring(url().length());
        if(!relative.matches("/admin/items/[0-9]+/photo"))throw new IOException();
        HttpURLConnection c=connection(relative,false);
        try{if(c.getResponseCode()!=200)throw new IOException();return decodePhoto(read(c.getInputStream(),5*1024*1024),size);}
        finally{c.disconnect();}
    }
    static android.graphics.Bitmap photo(String path,int size)throws IOException{
        byte[] data;
        if(path.startsWith("https://")||path.startsWith("http://")){
            HttpURLConnection c=(HttpURLConnection)new URL(path).openConnection();c.setConnectTimeout(8000);c.setReadTimeout(15000);c.setInstanceFollowRedirects(false);
            try{if(c.getResponseCode()!=200)throw new IOException();data=read(c.getInputStream(),5*1024*1024);}finally{c.disconnect();}
        }else data=read(new FileInputStream(path),5*1024*1024);
        return decodePhoto(data,size);
    }
    private static android.graphics.Bitmap decodePhoto(byte[] data,int size){
        android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();o.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,o);o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>size*2)o.inSampleSize*=2;
        o.inJustDecodeBounds=false;return android.graphics.BitmapFactory.decodeByteArray(data,0,data.length,o);
    }
}
