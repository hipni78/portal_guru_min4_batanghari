package id.kemenag.min4batanghari.portal;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.WebView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.AccountPicker;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;

/** Android-only authorization and upload. No OAuth credential crosses the JS bridge. */
final class SkpDriveAndroid {
    private static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String PORTAL = "file:///android_asset/index.html";
    private static final int MAX = 15 * 1024 * 1024;
    private static final String API = "https://www.googleapis.com/drive/v3/files";
    private static final String UPLOAD = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,webViewLink";
    private final MainActivity activity;
    private final WebView web;
    private final ActivityResultLauncher<Intent> chooseAccount;
    private final ActivityResultLauncher<IntentSenderRequest> consent;
    private final ActivityResultLauncher<String[]> chooseDocument;
    private String session = "";
    private Account account;
    private Selected selected;
    private Pending pending;
    private boolean destroyed;

    private static final class Selected {
        final Uri uri;
        final String id, name, mime;
        final long size;
        Selected(Uri uri, String name, String mime, long size) {
            this.uri = uri; this.name = name; this.mime = mime; this.size = size;
            this.id = UUID.randomUUID().toString();
        }
    }
    private static final class Pending {
        final String id, session, op;
        final JavaScriptReplyProxy reply;
        final JSONObject args;
        Account target;
        Pending(JSONObject args, JavaScriptReplyProxy reply) throws Exception {
            this.args = args; this.reply = reply;
            id = args.getString("id"); session = args.getString("session"); op = args.getString("op");
        }
    }

    SkpDriveAndroid(MainActivity activity, WebView web) {
        this.activity = activity; this.web = web;
        chooseAccount = activity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
            Pending p = pending;
            if (p == null || !"connect".equals(p.op)) return;
            if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
            Intent data = result.getData();
            if (result.getResultCode() != Activity.RESULT_OK || data == null) {
                finish(p, null, "Pemilihan akun Google dibatalkan."); return;
            }
            String name = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            String type = data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE);
            if (name == null || name.trim().isEmpty() || !"com.google".equals(type)) {
                finish(p, null, "Akun Google tidak tersedia."); return;
            }
            p.target = new Account(name, "com.google");
            authorize(p);
        });
        consent = activity.registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
            Pending p = pending;
            if (p == null || !("connect".equals(p.op) || "upload".equals(p.op))) return;
            if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                finish(p, null, "Izin Google Drive dibatalkan."); return;
            }
            try {
                authorized(p, Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.getData()));
            } catch (Exception e) { failAuth(p, e); }
        });
        chooseDocument = activity.registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            Pending p = pending;
            if (p == null || !"pick".equals(p.op)) return;
            if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
            if (uri == null) { finish(p, null, "Pemilihan berkas dibatalkan."); return; }
            try {
                selected = inspect(uri);
                finish(p, new JSONObject().put("fileId", selected.id).put("name", selected.name).put("size", selected.size), null);
            } catch (Exception e) { selected = null; finish(p, null, publicError(e)); }
        });
        // Local file origins are opaque. Reject every message except the main bundled asset.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "Min4DriveNative", Collections.singleton("*"),
                (view, message, sourceOrigin, isMainFrame, reply) -> {
                    if (!isMainFrame || view != this.web || !trustedPage()
                        || !("null".equals(sourceOrigin.toString()) || "file://".equals(sourceOrigin.toString()))) return;
                    try {
                        String raw = message.getData();
                        if (raw == null || raw.length() > 12000) return;
                        handle(new JSONObject(raw), reply);
                    } catch (Exception ignored) {}
                });
        }
    }
    private boolean trustedPage() {
        return !destroyed && !activity.isFinishing() && PORTAL.equals(web.getUrl());
    }
    private boolean current(Pending p) {
        return pending == p && !destroyed && session.equals(p.session) && trustedPage();
    }
    private void handle(JSONObject args, JavaScriptReplyProxy reply) throws Exception {
        String key = args.getString("session"), op = args.getString("op"), id = args.getString("id");
        if (!key.matches("[A-Za-z0-9_-]{16,100}") || !id.matches("[A-Za-z0-9_-]{1,80}")) return;
        if ("reset".equals(op)) {
            if (session.equals(key)) { session = ""; account = null; selected = null; }
            return;
        }
        if (!"connect".equals(op) && !"pick".equals(op) && !"upload".equals(op)) return;
        Pending p = new Pending(args, reply);
        if (!session.equals(key)) { session = key; account = null; selected = null; }
        if (pending != null) { respond(p, null, "Tunggu proses sebelumnya selesai, lalu coba lagi."); return; }
        pending = p;
        try {
            if ("connect".equals(op)) {
                account = null;
                chooseAccount.launch(AccountPicker.newChooseAccountIntent(new AccountPicker.AccountChooserOptions.Builder()
                    .setAllowableAccountsTypes(Collections.singletonList("com.google"))
                    .setAlwaysShowAccountPicker(true).build()));
            } else if ("pick".equals(op)) {
                selected = null;
                chooseDocument.launch(new String[]{
                    "application/pdf", "application/msword", "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-powerpoint", "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    "image/jpeg", "image/png", "image/webp", "application/octet-stream"});
            } else {
                if (account == null) { finish(p, null, "Hubungkan Google Drive terlebih dahulu."); return; }
                if (selected == null || !selected.id.equals(args.optString("fileId"))) { finish(p, null, "Pilih ulang berkas bukti."); return; }
                if (!args.optString("tahun").matches("[0-9]{4}") || !args.optString("triwulan").matches("TW[1-4]|TAHUNAN")
                    || args.optString("rhkKegiatan").trim().isEmpty()) {
                    finish(p, null, "Lengkapi tahun, periode, dan RHK."); return;
                }
                p.target = account;
                authorize(p);
            }
        } catch (Exception e) { finish(p, null, "Proses Android tidak dapat dibuka. Coba lagi atau perbarui Google Play Services."); }
    }
    private void authorize(Pending p) {
        if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
        try {
            AuthorizationRequest request = AuthorizationRequest.builder().setAccount(p.target)
                .setRequestedScopes(Collections.singletonList(new Scope(SCOPE))).build();
            Identity.getAuthorizationClient(activity).authorize(request)
                .addOnSuccessListener(activity, result -> {
                    if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
                    if (result.hasResolution()) {
                        try { consent.launch(new IntentSenderRequest.Builder(result.getPendingIntent()).build()); }
                        catch (Exception e) { finish(p, null, "Tidak dapat membuka izin Google Drive."); }
                    } else authorized(p, result);
                }).addOnFailureListener(activity, e -> failAuth(p, e));
        } catch (Exception e) { failAuth(p, e); }
    }
    private void failAuth(Pending p, Exception e) {
        String suffix = e instanceof ApiException ? " (kode " + ((ApiException)e).getStatusCode() + ")" : "";
        finish(p, null, "Otorisasi Android gagal" + suffix + ". Periksa OAuth Android (package dan SHA-1), akun uji, serta Google Play Services.");
    }
    private void authorized(Pending p, AuthorizationResult result) {
        if (!current(p)) { finish(p, null, "Sesi berubah."); return; }
        String token = result.getAccessToken();
        if (token == null || token.isEmpty() || result.getGrantedScopes() == null || !result.getGrantedScopes().contains(SCOPE)) {
            finish(p, null, "Izin akses berkas Google Drive belum diberikan."); return;
        }
        if ("connect".equals(p.op)) {
            account = p.target;
            JSONObject out = new JSONObject();
            try { out.put("email", account.name); } catch (Exception ignored) {}
            finish(p, out, null); return;
        }
        final Selected file = selected;
        new Thread(() -> {
            JSONObject out = null; String error = null;
            try {
                byte[] content = readFile(file.uri);
                String root = folder(token, "Bukti Dukung SKP MIN4", null);
                String year = folder(token, p.args.getString("tahun"), root);
                String period = folder(token, p.args.getString("triwulan"), year);
                String dest = folder(token, cleanRhk(p.args.getString("rhkKegiatan")), period);
                JSONObject metadata = new JSONObject().put("name", file.name).put("mimeType", file.mime).put("parents", new JSONArray().put(dest));
                String boundary = "min4skp" + UUID.randomUUID().toString().replace("-", "");
                byte[] head = ("--" + boundary + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + metadata
                    + "\r\n--" + boundary + "\r\nContent-Type: " + file.mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
                byte[] end = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
                JSONObject uploaded = request(token, "POST", UPLOAD, "multipart/related; boundary=" + boundary, head, content, end);
                String fid = uploaded.optString("id");
                if (!fid.matches("[A-Za-z0-9_-]+")) throw new IOException("Google Drive tidak mengembalikan identitas berkas.");
                String link = uploaded.optString("webViewLink");
                if (!link.startsWith("https://drive.google.com/") && !link.startsWith("https://docs.google.com/"))
                    link = "https://drive.google.com/file/d/" + fid + "/view";
                out = new JSONObject().put("link", link);
            } catch (Exception e) { error = publicError(e); }
            final JSONObject completed = out; final String failure = error;
            activity.runOnUiThread(() -> finish(p, completed, failure));
        }, "min4-skp-drive").start();
    }
    private Selected inspect(Uri uri) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IOException("Pilih berkas dari pemilih dokumen Android.");
        String name = ""; long size = -1;
        try (Cursor c = activity.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                name = c.getString(0);
                if (!c.isNull(1)) size = c.getLong(1);
            }
        }
        if (name == null || name.trim().isEmpty() || name.length() > 255
            || !name.toLowerCase(Locale.ROOT).matches(".+\\.(pdf|doc|docx|xls|xlsx|ppt|pptx|jpg|jpeg|png|webp)"))
            throw new IOException("Gunakan PDF, dokumen Office, JPG, PNG, atau WEBP.");
        if (size > MAX) throw new IOException("Ukuran maksimal berkas 15 MB.");
        String mime = activity.getContentResolver().getType(uri);
        if (mime == null || !mime.matches("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) mime = "application/octet-stream";
        return new Selected(uri, name, mime, size);
    }
    private byte[] readFile(Uri uri) throws Exception {
        try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Berkas tidak dapat dibaca. Pilih ulang.");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[32768]; int n;
            while ((n = in.read(buf)) != -1) {
                if (out.size() + n > MAX) throw new IOException("Ukuran maksimal berkas 15 MB.");
                out.write(buf, 0, n);
            }
            if (out.size() == 0) throw new IOException("Berkas kosong.");
            return out.toByteArray();
        }
    }
    private static String cleanRhk(String text) {
        String s = text.replaceAll("[\\\\/:*?\"<>|#%{}~&]", " ").replaceAll("\\s+", " ").trim();
        if (s.length() > 70) s = s.substring(0, 70);
        return s.isEmpty() ? "RHK" : s;
    }
    private static String escapeQuery(String s) { return s.replace("\\", "\\\\").replace("'", "\\'"); }
    private static String folder(String token, String name, String parent) throws Exception {
        String q = "mimeType='application/vnd.google-apps.folder' and name='" + escapeQuery(name) + "' and trashed=false"
            + (parent == null ? "" : " and '" + escapeQuery(parent) + "' in parents");
        JSONObject response = request(token, "GET", API + "?q=" + URLEncoder.encode(q, "UTF-8") + "&fields=files(id)&pageSize=10", null);
        JSONArray files = response.optJSONArray("files");
        if (files != null && files.length() > 0) return files.getJSONObject(0).getString("id");
        JSONObject meta = new JSONObject().put("name", name).put("mimeType", "application/vnd.google-apps.folder");
        if (parent != null) meta.put("parents", new JSONArray().put(parent));
        return request(token, "POST", API + "?fields=id", "application/json; charset=UTF-8",
            meta.toString().getBytes(StandardCharsets.UTF_8)).getString("id");
    }
    private static JSONObject request(String token, String method, String address, String type, byte[]... parts) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(address).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000); conn.setReadTimeout(60000);
            conn.setRequestMethod(method); conn.setRequestProperty("Authorization", "Bearer " + token);
            if (type != null) {
                conn.setRequestProperty("Content-Type", type);
                conn.setDoOutput(true);
                int length = 0; for (byte[] part : parts) length += part.length;
                conn.setFixedLengthStreamingMode(length);
                try (OutputStream out = conn.getOutputStream()) { for (byte[] part : parts) out.write(part); }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300)
                throw new IOException("Google Drive menolak permintaan (HTTP " + status + "). Periksa izin, jaringan, atau ruang Drive.");
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] b = new byte[4096]; int n;
                while ((n = in.read(b)) != -1) {
                    if (buffer.size() + n > 1024 * 1024) throw new IOException("Respons Google Drive terlalu besar.");
                    buffer.write(b, 0, n);
                }
                return new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally { conn.disconnect(); }
    }
    private static String publicError(Exception e) {
        String m = e.getMessage();
        if (m != null && (m.startsWith("Google Drive ") || m.startsWith("Ukuran maksimal") || m.startsWith("Berkas ")
            || m.startsWith("Gunakan PDF") || m.startsWith("Pilih berkas") || m.startsWith("Respons Google Drive"))) return m;
        return "Proses berkas atau Google Drive gagal. Periksa koneksi dan coba lagi.";
    }
    private void finish(Pending p, JSONObject data, String error) {
        boolean send = current(p);
        if (pending == p) pending = null;
        if (send) respond(p, data, error);
    }
    private void respond(Pending p, JSONObject data, String error) {
        if (!trustedPage() || !session.equals(p.session)) return;
        try {
            JSONObject out = data == null ? new JSONObject() : data;
            out.put("id", p.id).put("ok", error == null);
            if (error != null) out.put("error", error);
            p.reply.postMessage(out.toString());
        } catch (Exception ignored) {}
    }
    void destroy() { destroyed = true; session = ""; account = null; selected = null; pending = null; }
}
