package id.kemenag.min4batanghari.portal;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** DEV-only APK updater. No web bridge, no credentials, no change to WebView storage. */
final class ApkUpdater {
    static final int INSTALL_REQUEST = 417;
    static final int PERMISSION_REQUEST = 418;
    private static final String PACKAGE = "com.min4batanghari.portal.dev";
    private static final String REPO = "hipni78/portal_guru_min4_batanghari";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=100";
    private static final String PREFIX = "portal-min4-dev-";
    private static final String APK = "Portal-Guru-MIN4-Batang-Hari.apk";
    private static final String META = "portal-min4-dev-update.json";
    private static final long MAX_APK = 150L * 1024 * 1024;
    private static final long CHECK_INTERVAL_MS = 30 * 60 * 1000L;
    private final android.os.Handler autoHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable autoCheck = new Runnable() {
        @Override public void run() {
            if (!resumed || destroyed) return;
            if (ready == null && !busy && !installing && !waitingPermission
                && System.currentTimeMillis() - lastCheck >= CHECK_INTERVAL_MS) check(false);
            autoHandler.postDelayed(this, CHECK_INTERVAL_MS);
        }
    };
    private final Activity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean destroyed;
    private volatile boolean cancelDownload;
    private boolean resumed, busy, installing, waitingPermission, prompted, readyPrompted;
    private long lastCheck;
    private Release available;
    private File ready;
    private AlertDialog dialog;
    private ProgressDialog progress;

    ApkUpdater(Activity activity) { this.activity = activity; }

    private static final class Release {
        final long code, bytes;
        final String name, url, sha, notes;
        final boolean mandatory;
        Release(long code, JSONObject j, String url) throws Exception {
            this.code = code;
            this.url = url;
            if (!PACKAGE.equals(j.getString("packageName")) ||
                !"dev".equals(j.getString("channel")) ||
                j.getLong("versionCode") != code ||
                !url.equals(j.getString("apkUrl"))) throw new IOException("Metadata pembaruan tidak cocok.");
            name = j.getString("versionName");
            bytes = j.getLong("sizeBytes");
            sha = j.getString("sha256").toLowerCase(java.util.Locale.ROOT);
            notes = j.optString("notes", "");
            mandatory = j.getBoolean("mandatory");
            if (bytes <= 0 || bytes > MAX_APK || !sha.matches("[0-9a-f]{64}"))
                throw new IOException("Ukuran atau checksum tidak valid.");
        }
    }

    void resume() {
        resumed = true;
        autoHandler.removeCallbacks(autoCheck);
        if (!destroyed) autoHandler.postDelayed(autoCheck, CHECK_INTERVAL_MS);
        if (destroyed || busy || installing || waitingPermission) return;
        if (ready != null) {
            if (!readyPrompted || (available != null && available.mandatory)) offerInstall();
            return;
        }
        if (available != null && (!prompted || available.mandatory)) { offer(); return; }
        if (System.currentTimeMillis() - lastCheck >= CHECK_INTERVAL_MS) check(false);
    }
    void pause() {
        resumed = false;
        autoHandler.removeCallbacks(autoCheck);
    }
    void manualCheck() {
        if (ready != null) { offerInstall(); return; }
        check(true);
    }

    private boolean active() { return !destroyed && !activity.isFinishing() && !activity.isDestroyed(); }
    private void ui(Runnable action) {
        activity.runOnUiThread(() -> { if (active()) action.run(); });
    }
    private void toast(String s) { Toast.makeText(activity, s, Toast.LENGTH_LONG).show(); }
    private long installedVersion() throws Exception {
        return version(activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0));
    }
    private static long version(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private void check(boolean manual) {
        if (!PACKAGE.equals(activity.getPackageName())) return;
        if (busy || installing || waitingPermission || (dialog != null && dialog.isShowing())) {
            if (manual) toast("Pemeriksaan atau pembaruan sedang berjalan.");
            return;
        }
        busy = true;
        lastCheck = System.currentTimeMillis();
        if (manual) toast("Memeriksa versi APK…");
        worker.execute(() -> {
            try {
                long current = installedVersion();
                Release release = findRelease(current);
                ui(() -> {
                    boolean alreadyPrompted = prompted && available != null && release != null
                        && available.code == release.code && available.mandatory == release.mandatory;
                    busy = false; available = release; prompted = !manual && alreadyPrompted;
                    if (release == null) {
                        if (manual) toast("APK sudah versi terbaru; tidak ada pembaruan DEV.");
                    } else if (resumed && (!prompted || release.mandatory)) offer();
                });
            } catch (Exception e) {
                ui(() -> { busy = false; if (manual) toast("Tidak dapat memeriksa pembaruan. Coba lagi nanti."); });
            }
        });
    }

    private static String assetUrl(JSONObject release, String name, String tag) throws Exception {
        JSONArray assets = release.getJSONArray("assets");
        String expected = "https://github.com/" + REPO + "/releases/download/" + tag + "/" + name;
        for (int i=0; i<assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (name.equals(asset.optString("name")) && expected.equals(asset.optString("browser_download_url"))
                && "uploaded".equals(asset.optString("state"))) return expected;
        }
        return null;
    }

    private Release findRelease(long current) throws Exception {
        JSONArray releases = new JSONArray(readText(API, 4 * 1024 * 1024));
        long best = current;
        JSONObject selected = null;
        String tag = null;
        for (int i=0; i<releases.length(); i++) {
            JSONObject r = releases.getJSONObject(i);
            String t = r.optString("tag_name");
            if (r.optBoolean("draft") || !t.matches(PREFIX + "[0-9]{1,10}")) continue;
            long v = Long.parseLong(t.substring(PREFIX.length()));
            if (v > best && assetUrl(r, APK, t) != null && assetUrl(r, META, t) != null) {
                best = v; selected = r; tag = t;
            }
        }
        if (selected == null) return null;
        return new Release(best, new JSONObject(readText(assetUrl(selected, META, tag), 64 * 1024)),
            assetUrl(selected, APK, tag));
    }

    // Follow only HTTPS GitHub redirects; never send credentials.
    private static HttpURLConnection connect(String address) throws Exception {
        URL url = new URL(address);
        for (int i=0; i<6; i++) {
            String host = url.getHost().toLowerCase(java.util.Locale.ROOT);
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null ||
                (url.getPort() != -1 && url.getPort() != 443) ||
                !(host.equals("api.github.com") || host.equals("github.com") ||
                  host.equals("release-assets.githubusercontent.com") ||
                  host.equals("objects.githubusercontent.com") ||
                  host.equals("github-releases.githubusercontent.com"))) throw new IOException("Sumber tidak diizinkan.");
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000); c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Portal-Guru-MIN4-DEV");
            c.setRequestProperty("Cache-Control", "no-cache");
            int status = c.getResponseCode();
            if (status == 200) return c;
            String next = c.getHeaderField("Location");
            c.disconnect();
            if (status < 300 || status >= 400 || next == null) throw new IOException("HTTP " + status);
            url = new URL(url, next);
        }
        throw new IOException("Terlalu banyak pengalihan.");
    }
    private static String readText(String url, int max) throws Exception {
        HttpURLConnection c = connect(url);
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) != -1) {
                if (out.size() + n > max) throw new IOException("Metadata terlalu besar.");
                out.write(b, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally { c.disconnect(); }
    }

    private void offer() {
        if (!active() || !resumed || available == null || busy ||
                (dialog != null && dialog.isShowing())) return;
        Release r = available;
        prompted = true;
        dialog = new AlertDialog.Builder(activity)
            .setTitle(r.mandatory ? "Pembaruan APK wajib" : "Pembaruan APK tersedia")
            .setMessage("Versi DEV " + r.name + "\n\n" + r.notes +
                "\n\nData lokal tetap dipertahankan oleh pembaruan normal. Android akan meminta persetujuan instalasi.")
            .setCancelable(!r.mandatory)
            .setPositiveButton("Perbarui", (d,w) -> download(r))
            .setNegativeButton(r.mandatory ? "Keluar" : "Nanti", (d,w) -> {
                if (r.mandatory) activity.finish();
            }).create();
        dialog.show();
    }

    private void download(Release r) {
        if (busy || !active()) return;
        busy = true; cancelDownload = false;
        progress = new ProgressDialog(activity);
        progress.setTitle("Mengunduh APK DEV");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100); progress.setCancelable(false);
        if (!r.mandatory) progress.setButton(ProgressDialog.BUTTON_NEGATIVE, "Batal",
            (d,w) -> cancelDownload = true);
        progress.show();
        worker.execute(() -> {
            File temp = null;
            try {
                File dir = new File(activity.getCacheDir(), "apk-updates");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Penyimpanan tidak tersedia.");
                temp = File.createTempFile("portal-", ".apk", dir);
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                HttpURLConnection c = connect(r.url);
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(temp)) {
                    byte[] b = new byte[32768]; int n, prior = -1; long total = 0;
                    while ((n = in.read(b)) != -1) {
                        if (cancelDownload || destroyed) throw new IOException("Unduhan dibatalkan.");
                        total += n;
                        if (total > r.bytes) throw new IOException("Ukuran APK tidak cocok.");
                        digest.update(b, 0, n); out.write(b, 0, n);
                        int pct = (int)(total * 100 / r.bytes);
                        if (pct != prior) {
                            prior = pct;
                            ui(() -> { if (progress != null) progress.setProgress(pct); });
                        }
                    }
                    out.getFD().sync();
                    if (total != r.bytes || !r.sha.equals(hex(digest.digest())))
                        throw new IOException("Checksum APK tidak cocok.");
                } finally { c.disconnect(); }
                validatePackage(temp, r);
                if (destroyed || cancelDownload) throw new IOException("Dibatalkan.");
                File verified = temp;
                temp = null;
                activity.runOnUiThread(() -> {
                    if (!active()) { verified.delete(); return; }
                    endProgress(); ready = verified; available = r; readyPrompted = false;
                    if (resumed) offerInstall();
                });
            } catch (Exception e) {
                ui(() -> {
                    endProgress();
                    if (!cancelDownload) toast("Unduhan gagal atau APK tidak valid. Coba lagi.");
                    if (r.mandatory && resumed) offer();
                });
            } finally { if (temp != null) temp.delete(); }
        });
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x & 255));
        return s.toString();
    }
    @SuppressWarnings("deprecation")
    private void validatePackage(File file, Release r) throws Exception {
        PackageManager pm = activity.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo incoming = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        PackageInfo installed = pm.getPackageInfo(activity.getPackageName(), flags);
        if (incoming == null || !PACKAGE.equals(incoming.packageName) ||
            version(incoming) != r.code || version(incoming) <= version(installed))
            throw new IOException("Paket atau versi APK tidak cocok.");
        Signature[] a = Build.VERSION.SDK_INT >= 28 ?
            (incoming.signingInfo == null ? null : incoming.signingInfo.getApkContentsSigners()) : incoming.signatures;
        Signature[] b = Build.VERSION.SDK_INT >= 28 ?
            (installed.signingInfo == null ? null : installed.signingInfo.getApkContentsSigners()) : installed.signatures;
        if (a == null || b == null || a.length == 0 ||
            !new HashSet<>(Arrays.asList(a)).equals(new HashSet<>(Arrays.asList(b))))
            throw new IOException("Tanda tangan APK tidak cocok.");
    }

    private void endProgress() {
        if (progress != null) { progress.dismiss(); progress = null; }
        busy = false;
    }
    private void offerInstall() {
        if (!active() || !resumed || ready == null || (dialog != null && dialog.isShowing())) return;
        boolean mandatory = available != null && available.mandatory;
        readyPrompted = true;
        dialog = new AlertDialog.Builder(activity).setTitle("APK siap dipasang")
            .setMessage("Ukuran, checksum, paket, versi dan tanda tangan sudah diperiksa.")
            .setCancelable(!mandatory)
            .setPositiveButton("Pasang pembaruan", (d,w) -> install())
            .setNegativeButton(mandatory ? "Keluar" : "Nanti", (d,w) -> {
                if (mandatory) activity.finish();
            }).create();
        dialog.show();
    }
    private void install() {
        if (ready == null || !active()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                waitingPermission = true;
                activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())), PERMISSION_REQUEST);
                return;
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".apkupdates", ready);
            Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            intent.setData(uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(Intent.EXTRA_RETURN_RESULT, true);
            installing = true;
            activity.startActivityForResult(intent, INSTALL_REQUEST);
        } catch (Exception e) {
            installing = false; waitingPermission = false;
            toast("Installer tidak dapat dibuka. Gunakan menu cek pembaruan untuk mencoba lagi.");
            if (available != null && available.mandatory) activity.getWindow().getDecorView().post(this::offerInstall);
        }
    }

    void result(int request, int result) {
        if (request == PERMISSION_REQUEST) {
            waitingPermission = false;
            if (Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls()) install();
            else { toast("Izin pemasangan belum diberikan."); if (resumed && available != null && available.mandatory) offerInstall(); }
        } else if (request == INSTALL_REQUEST) {
            installing = false;
            if (result != Activity.RESULT_OK) toast("Pembaruan belum dipasang.");
            if (resumed && available != null && available.mandatory) offerInstall();
        }
    }
    void destroy() {
        destroyed = true; cancelDownload = true; autoHandler.removeCallbacks(autoCheck); worker.shutdownNow();
        if (dialog != null) dialog.dismiss();
        if (progress != null) progress.dismiss();
        // Installer may still be reading the granted URI; cache is private and OS may clean it.
        if (ready != null && !installing) ready.delete();
    }
}
