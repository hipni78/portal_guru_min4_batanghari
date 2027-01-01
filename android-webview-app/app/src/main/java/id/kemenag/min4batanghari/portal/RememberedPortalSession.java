package id.kemenag.min4batanghari.portal;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import android.webkit.WebView;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Collections;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Opt-in, single-device session. Never stores passwords and never exposes a bridge to subframes. */
final class RememberedPortalSession {
    private static final String PAGE = "file:///android_asset/index.html";
    private static final String KEY = "min4.dev.portal.session.v1";
    private static final long MAX_LIFETIME = 7L * 24 * 60 * 60 * 1000;
    private final AtomicFile file;

    RememberedPortalSession(Context context, WebView web) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "remembered_portal_session"));
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return;
        WebViewCompat.addWebMessageListener(web, "Min4RememberNative", Collections.singleton("*"),
            (view, message, origin, mainFrame, reply) -> {
                String source = origin.toString();
                if (!mainFrame || view != web || !PAGE.equals(view.getUrl())
                    || !("null".equals(source) || "file://".equals(source))) return;
                JSONObject result = new JSONObject();
                try {
                    String raw = message.getData();
                    if (raw == null || raw.length() > 4096) return;
                    JSONObject req = new JSONObject(raw);
                    result.put("id", req.getString("id"));
                    String op = req.getString("op");
                    if ("clear".equals(op)) {
                        file.delete();
                        if (file.getBaseFile().exists()) throw new Exception("Clear failed");
                    } else if ("load".equals(op)) {
                        key(); // If encryption is not supported, the opt-in stays hidden.
                        JSONObject record = read();
                        if (record != null) result.put("record", record);
                    } else if ("save".equals(op)) {
                        JSONObject record = req.getJSONObject("record");
                        if (!valid(record)) throw new Exception("Invalid session");
                        write(record);
                    } else throw new Exception("Unsupported operation");
                    result.put("ok", true);
                } catch (Exception e) {
                    try { result.put("ok", false); } catch (Exception ignored) {}
                }
                reply.postMessage(result.toString());
            });
    }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY)) return (SecretKey) store.getKey(KEY, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setKeySize(256).build());
        return generator.generateKey();
    }

    private boolean valid(JSONObject r) {
        long now = System.currentTimeMillis(), expiry = r.optLong("expiresAt", 0);
        return r.optString("token").matches("[a-fA-F0-9]{96}")
            && r.optString("gasUrl").matches("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec")
            && expiry > now && expiry <= now + MAX_LIFETIME + 60000;
    }

    private JSONObject read() {
        if (!file.getBaseFile().exists()) return null;
        try {
            JSONObject sealed = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(sealed.getString("iv"), Base64.NO_WRAP)));
            JSONObject record = new JSONObject(new String(c.doFinal(Base64.decode(sealed.getString("data"), Base64.NO_WRAP)), StandardCharsets.UTF_8));
            if (valid(record)) return record;
        } catch (Exception ignored) { /* Invalidated key, tampered file, or expired session. */ }
        file.delete();
        return null;
    }

    private void write(JSONObject record) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        JSONObject sealed = new JSONObject();
        sealed.put("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP));
        sealed.put("data", Base64.encodeToString(c.doFinal(record.toString().getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP));
        FileOutputStream out = file.startWrite();
        try {
            out.write(sealed.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (Exception e) {
            file.failWrite(out);
            throw e;
        }
    }
}
