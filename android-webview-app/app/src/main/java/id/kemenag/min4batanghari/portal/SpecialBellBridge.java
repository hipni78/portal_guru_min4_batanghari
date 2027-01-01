package id.kemenag.min4batanghari.portal;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;
import org.json.JSONObject;
import java.util.Collections;
import java.util.UUID;
import java.security.SecureRandom;

/** FCM registration only exposed to the locally bundled main-frame portal. */
final class SpecialBellBridge {
    static final String PREFS = "min4_special_bell_v1";
    private static final String PAGE = "file:///android_asset/index.html";
    static SharedPreferences prefs(Context c) { return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
    private static String hex(byte[] data) {
        StringBuilder b = new StringBuilder();
        for (byte v : data) b.append(String.format(java.util.Locale.ROOT, "%02x", v & 255));
        return b.toString();
    }
    static synchronized void ensureIdentity(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getString("deviceId", "").matches("[a-f0-9]{32}") && p.getString("proof", "").matches("[a-f0-9]{64}")) return;
        byte[] b = new byte[32]; new SecureRandom().nextBytes(b);
        p.edit().putString("deviceId", UUID.randomUUID().toString().replace("-", ""))
            .putString("proof", hex(b)).apply();
    }
    SpecialBellBridge(Context c, WebView web) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        Context app = c.getApplicationContext();
        ensureIdentity(app);
        WebViewCompat.addWebMessageListener(web,"Min4SpecialBellNative",Collections.singleton("*"),(view,msg,origin,mainFrame,reply)->{
            if (!mainFrame || view!=web || !PAGE.equals(view.getUrl()) || !("null".equals(origin.toString()) || "file://".equals(origin.toString()))) return;
            JSONObject res=new JSONObject();
            try {
                String raw=msg.getData(); if(raw==null||raw.length()>20000)return;
                JSONObject req=new JSONObject(raw);res.put("id",req.getString("id"));
                String op=req.getString("op");
                SharedPreferences p=prefs(app);
                if ("clear".equals(op)) {
                    p.edit().remove("ptk").remove("expiresAt").remove("gasUrl").apply();
                    res.put("ok",true);
                } else if ("bind".equals(op)) {
                    String ptk=req.optString("ptk"), gas=req.optString("gasUrl");
                    long expiry=req.optLong("expiresAt");
                    if (!ptk.matches("(?:GR|TK|KM)-[A-Za-z0-9_-]{1,20}") || !gas.matches("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec") || expiry<=System.currentTimeMillis() || expiry>System.currentTimeMillis()+8L*86400000) throw new IllegalArgumentException();
                    p.edit().putString("ptk",ptk).putLong("expiresAt",expiry).putString("gasUrl",gas).apply();
                    res.put("ok",true);
                    if (c instanceof MainActivity) ((MainActivity)c).onSpecialBellBound();
                } else if ("token".equals(op)) {
                    if(FirebaseApp.getApps(app).isEmpty()){res.put("ok",false);res.put("error","Firebase belum dikonfigurasi.");reply.postMessage(res.toString());return;}
                    FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task->{
                        try {
                            res.put("ok",task.isSuccessful()&&task.getResult()!=null);
                            if(task.isSuccessful()&&task.getResult()!=null){
                                res.put("fcmToken",task.getResult());res.put("deviceId",p.getString("deviceId",""));res.put("proof",p.getString("proof",""));
                            } else res.put("error","Token Firebase belum tersedia.");
                            reply.postMessage(res.toString());
                        }catch(Exception ignored){}
                    });
                    return;
                } else if ("preview".equals(op)) {
                    String tone=req.optString("tone"),title=req.optString("title"),message=req.optString("message");
                    if(!tone.matches("PULANG|RAPAT|PENTING|KHUSUS|UMUM")||title.isEmpty()||title.length()>80||message.isEmpty()||message.length()>3000)throw new IllegalArgumentException();
                    android.content.Intent i=new android.content.Intent(app,BellAlarmReceiver.class);
                    i.putExtra("id","SPECIAL_"+tone+"_TEST");i.putExtra("title",title);i.putExtra("message",message);
                    new BellAlarmReceiver().onReceive(app,i);
                    res.put("ok",true);
                } else throw new IllegalArgumentException();
            } catch(Exception e){try{res.put("ok",false);res.put("error","Operasi bel khusus gagal.");}catch(Exception ignored){}}
            reply.postMessage(res.toString());
        });
    }
}
