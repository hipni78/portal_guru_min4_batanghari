package id.kemenag.min4batanghari.portal;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** APK-only SMART transport; portal tokens never enter the browser URL. */
final class SmartApkBridge {
    private static final String PAGE = "file:///android_asset/index.html";
    private static final String ENDPOINT = "https://script.google.com/macros/s/AKfycbxicZqTCwpNBHtru8wDMrhWPjpztb3OfZXOzPZZ4jP6yvnTn3eacGdYX5wrDVDgkEjVdg/exec";
    private static final String GATEWAY = "https://smart-min4-portal-gtk.hipni78.chatgpt.site";
    private static final String PROTOCOL = "MIN4_SMART_APK_V1";
    private final Activity activity;
    private final WebView web;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private long epoch;
    private String pendingId, pendingGrant, pendingHash;
    private String scanEnabledFor;
    private long pendingUntil;
    private boolean closed;

    SmartApkBridge(Activity activity, WebView web) {
        this.activity = activity; this.web = web;
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        WebViewCompat.addWebMessageListener(web, "Min4SmartNative", Collections.singleton("*"),
            (view, message, origin, mainFrame, reply) -> {
                if (closed || !mainFrame || view != web || !PAGE.equals(view.getUrl())
                    || !("null".equals(origin.toString()) || "file://".equals(origin.toString()))) return;
                JSONObject req;
                try {
                    String raw = message.getData();
                    if (raw == null || raw.length() > 4096) return;
                    req = new JSONObject(raw);
                } catch (Exception e) { return; }
                String id = req.optString("id"), action = req.optString("action"), app = req.optString("app");
                if (!id.matches("smartapk_[0-9a-f]{48}")) return;
                if ("clear".equals(action)) { epoch++; scanEnabledFor=null; clear(); reply.postMessage(result(id,true,"").toString()); return; }
                String token = req.optString("token");
                if (!token.matches("[A-Fa-f0-9]{96}")) { reply.postMessage(result(id,false,"Sesi Portal Guru tidak sah.").toString()); return; }
                if ("open".equals(action)) {
                    boolean ok = open(req.optString("handle"), token);
                    reply.postMessage(result(id,ok,ok?"":"Izin sudah berakhir atau browser tidak tersedia. Pilih aplikasi kembali.").toString());
                    return;
                }
                if (!("auth_smart_status".equals(action)||"auth_smart_launch".equals(action)||"auth_smart_logout".equals(action))
                    || ("auth_smart_launch".equals(action)&&!("pdf".equals(app)||"tte".equals(app)||("scan".equals(app)&&scanAllowed(token))))) {
                    reply.postMessage(result(id,false,"Operasi tidak diizinkan.").toString()); return;
                }
                if ("auth_smart_status".equals(action)||"auth_smart_logout".equals(action)) scanEnabledFor=null;
                final long captured = epoch;
                if (!running.compareAndSet(false,true)) {
                    // Logout must never wait for an earlier launch; the existing portal
                    // fallback can revoke the parent session while the signer fails closed.
                    reply.postMessage(result(id,false,"SMART sedang memproses.").toString()); return;
                }
                if (!"auth_smart_status".equals(action)) clear();
                executor.execute(() -> {
                    JSONObject response;
                    try {
                        JSONObject payload = new JSONObject().put("protocol", PROTOCOL).put("action", action).put("token", token).put("app", app);
                        response = call(payload);
                    } catch (Exception e) { response = result(id,false,"Koneksi SMART belum terkonfirmasi."); }
                    final JSONObject received = response;
                    activity.runOnUiThread(() -> {
                        running.set(false);
                        if (closed || captured != epoch || !PAGE.equals(web.getUrl())) return;
                        JSONObject res = result(id,false,"SMART belum terkonfirmasi.");
                        try {
                            if (received.optBoolean("ok")) {
                                if ("auth_smart_status".equals(action)) {
                                    boolean enabled=received.optBoolean("enabled")&&GATEWAY.equals(received.optString("origin"));
                                    // New server capability is explicitly opt-in; old gateway keeps PDF/TTE only.
                                    boolean scan=enabled&&received.optBoolean("scanEnabled")&&"MIN4_SCAN_GATEWAY_V1".equals(received.optString("scanProtocol"));
                                    scanEnabledFor=scan?hash(token):null;
                                    res = result(id,true,"").put("enabled",enabled).put("scanEnabled",scan);
                                } else if ("auth_smart_launch".equals(action)) {
                                    String grant = received.optString("grant");
                                    if (GATEWAY.equals(received.optString("origin")) && app.equals(received.optString("app"))
                                        && grant.matches("[A-Za-z0-9_-]{1,4096}\\.[A-Za-z0-9_-]{342}")) {
                                        pendingId=id;pendingGrant=grant;pendingHash=hash(token);pendingUntil=System.currentTimeMillis()+45000;
                                        res=result(id,true,"").put("handle",id);
                                    }
                                } else if ("auth_smart_logout".equals(action)) {
                                    clear();res=result(id,true,"").put("smartGatewayConfirmed",received.optBoolean("smartGatewayConfirmed"));
                                }
                            } else {
                                // Do not surface arbitrary network or server details.
                                res=result(id,false,"Sesi SMART belum tersedia. Coba kembali melalui Portal Guru.");
                            }
                        } catch (Exception ignored) { clear(); }
                        reply.postMessage(res.toString());
                    });
                });
            });
    }

    private boolean scanAllowed(String token) {
        try { return scanEnabledFor!=null&&scanEnabledFor.equals(hash(token)); }
        catch(Exception e) { return false; }
    }

    private boolean open(String handle, String token) {
        try {
            if (pendingId==null || !pendingId.equals(handle) || !hash(token).equals(pendingHash)
                || System.currentTimeMillis()>=pendingUntil) { clear();return false; }
            String grant=pendingGrant;clear();
            // The only value passed to the device browser is a short-lived signed SMART grant.
            Uri uri=Uri.parse(GATEWAY+"/#grant="+Uri.encode(grant));
            Intent i=new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE);
            Intent chrome=new Intent(i).setPackage("com.android.chrome");
            try { activity.startActivity(chrome); }
            catch(android.content.ActivityNotFoundException e) { activity.startActivity(i); }
            return true;
        } catch(Exception ignored) { clear();return false; }
    }

    private static String hash(String value) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP);
    }
    private void clear() { pendingId=null;pendingGrant=null;pendingHash=null;pendingUntil=0; }
    void destroy() { closed=true;epoch++;scanEnabledFor=null;clear();executor.shutdownNow(); }
    private static JSONObject result(String id, boolean ok, String error) {
        JSONObject j=new JSONObject();
        try { j.put("id",id);j.put("ok",ok);if(!ok)j.put("error",error); }
        catch(Exception ignored) {}
        return j;
    }
    private static JSONObject call(JSONObject request) throws Exception {
        URL url=new URL(ENDPOINT);
        byte[] data=request.toString().getBytes(StandardCharsets.UTF_8);
        boolean post=true;
        for(int n=0;n<4;n++) {
            String host=url.getHost();
            if(!"https".equals(url.getProtocol())||url.getUserInfo()!=null||(url.getPort()!=-1&&url.getPort()!=443)
                || !(post?"script.google.com".equals(host):"script.googleusercontent.com".equals(host))) throw new Exception("Untrusted endpoint");
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            try {
                c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(20000);
                c.setRequestProperty("Accept","application/json");
                if(post) {
                    c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                    c.setFixedLengthStreamingMode(data.length);
                    try(OutputStream stream=c.getOutputStream()){stream.write(data);}
                }
                int status=c.getResponseCode();
                if(status==301||status==302||status==303) {
                    String location=c.getHeaderField("Location"); if(location==null)throw new Exception("Redirect");
                    URL next=new URL(url,location);
                    // ContentService redirects to a Google-owned temporary GET response.
                    // Never forward the POST body/token to a redirected host.
                    if(!"https".equals(next.getProtocol())||!"script.googleusercontent.com".equals(next.getHost()))throw new Exception("Redirect");
                    post=false;url=next;continue;
                }
                if(status!=200)throw new Exception("HTTP");
                try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] b=new byte[4096];int k,total=0;while((k=in.read(b))!=-1){total+=k;if(total>16384)throw new Exception("Response size");out.write(b,0,k);}
                    return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
                }
            } finally { c.disconnect(); }
        }
        throw new Exception("Redirect limit");
    }
}
