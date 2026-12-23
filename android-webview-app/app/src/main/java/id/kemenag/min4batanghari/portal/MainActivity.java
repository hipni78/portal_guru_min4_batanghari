
package id.kemenag.min4batanghari.portal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.webkit.PermissionRequest;
import android.webkit.JsPromptResult;
import android.widget.EditText;
import android.text.InputType;
import androidx.appcompat.app.AlertDialog;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private SkpDriveAndroid skpDrive;
    private ApkUpdater apkUpdater;
    private static final int PERM_REQUEST_CODE = 101;
    private static final String PREFS_NAME = "PortalMin4AutoUpdatePrefs";
    private static final String KEY_CACHED_HTML = "cached_server_html";
    private static final String KEY_CACHED_VER = "cached_server_version";
    private static final String CURRENT_VERSION = "14.9.81-DEV";

    private PermissionRequest pendingWebPermissionRequest;

    private static final String[] VERSION_URLS = new String[]{
        "https://hipni78.github.io/portal-guru-min4/version.json",
        "https://hipni78.github.io/SIM-PTK/version.json"
    };

    private static final String[] HTML_URLS = new String[]{
        "https://hipni78.github.io/portal-guru-min4/index.html",
        "https://hipni78.github.io/SIM-PTK/index.html"
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Izin notifikasi diperlukan Android 13+ agar alarm dapat terlihat.
        if (Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, 202);
        }

        // Jangan meminta izin kamera/mikrofon sebelum Activity dan WebView siap.
        webView = new WebView(this);
        // The WebView fills the available content area; update prompts are native dialogs.
        setContentView(webView);
        apkUpdater = new ApkUpdater(this);
        webView.addJavascriptInterface(new NativeBellBridge(this), "AndroidBell");
        // Restrict the new Drive flow to the DEV bundled portal. Existing WebView state stays intact.
        skpDrive = new SkpDriveAndroid(this, webView);
        new RememberedPortalSession(this, webView);
        new SpecialBellBridge(this, webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        // Enable native two-finger pinch zoom without floating zoom buttons.
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(
                WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            );
        }

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (isBundledPortal(url) && isBundledPortal(view.getUrl())) {
                    view.evaluateJavascript(
                        "(function(){var a=document.getElementById('portalAppSettingsLink');if(a)a.removeAttribute('hidden');})()", null);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request != null && "min4portal".equals(request.getUrl().getScheme())) {
                    // Consume the internal URL, but only open settings for a real
                    // user tap in the bundled portal's main frame.
                    if (request.isForMainFrame() && request.hasGesture()
                        && isBundledPortal(view.getUrl())
                        && "min4portal://app-settings".equals(request.getUrl().toString())) {
                        showAppSettings();
                    }
                    return true;
                }
                return super.shouldOverrideUrlLoading(view, request);
            }

            @Override
            public void onReceivedError(
                WebView view,
                WebResourceRequest request,
                WebResourceError error
            ) {
                super.onReceivedError(view, request, error);

                if (request != null && request.isForMainFrame()) {
                    loadBundledOrCachedFallback();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsPrompt(
                WebView view,
                String url,
                String message,
                String defaultValue,
                JsPromptResult result
            ) {
                // Tampilkan dialog native untuk window.prompt() dari portal.
                EditText pinInput = new EditText(MainActivity.this);
                pinInput.setSingleLine(true);
                pinInput.setInputType(
                    InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_VARIATION_PASSWORD
                );
                pinInput.setHint("Masukkan PIN akses");
                pinInput.setText(defaultValue == null ? "" : defaultValue);
                pinInput.setPadding(48, 24, 48, 24);

                AlertDialog dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Verifikasi Akses")
                    .setMessage(message)
                    .setView(pinInput)
                    .setPositiveButton("OK", (d, which) ->
                        result.confirm(pinInput.getText().toString().trim())
                    )
                    .setNegativeButton("Batal", (d, which) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel())
                    .create();

                dialog.setOnShowListener(d -> {
                    pinInput.requestFocus();
                    pinInput.setSelection(pinInput.getText().length());
                });
                dialog.show();
                return true;
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingWebPermissionRequest == request) {
                    pendingWebPermissionRequest = null;
                }
            }
        });

        loadInitialBundle();
        requestExactAlarmAccessIfNeeded();

        // Pemeriksaan jaringan berjalan setelah tampilan siap.
        checkServerUpdateInBackground();
    }

    private static boolean isBundledPortal(String url) {
        return "file:///android_asset/index.html".equals(url);
    }

    private void showAppSettings() {
        if (isFinishing() || isDestroyed() || apkUpdater == null) return;
        new AlertDialog.Builder(this)
            .setTitle("Pengaturan aplikasi")
            .setMessage("Portal Guru MIN 4 Batang Hari\nVersi terpasang: " + CURRENT_VERSION
                + "\n\nPembaruan diperiksa otomatis ketika aplikasi dibuka dan secara berkala saat digunakan.")
            .setPositiveButton("Cek pembaruan APK", (d, which) -> {
                if (apkUpdater != null) apkUpdater.manualCheck();
            })
            .setNegativeButton("Tutup", null)
            .show();
    }

    private void requestExactAlarmAccessIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            android.app.AlarmManager alarmManager =
                (android.app.AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (alarmManager != null && !alarmManager.canScheduleExactAlarms()) {
                try {
                    Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                    intent.setData(Uri.parse("package:" + getPackageName()));
                    startActivity(intent);
                } catch (Exception ignored) {
                    // Jika layar izin tidak tersedia, scheduler memakai alarm inexact.
                }
            }
        }
    }

    private void handleWebPermissionRequest(PermissionRequest request) {
        if (request == null || isFinishing()) {
            if (request != null) request.deny();
            return;
        }

        List<String> androidPermissions = new ArrayList<>();

        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) {
                if (!androidPermissions.contains(Manifest.permission.CAMERA)) {
                    androidPermissions.add(Manifest.permission.CAMERA);
                }
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                if (!androidPermissions.contains(Manifest.permission.RECORD_AUDIO)) {
                    androidPermissions.add(Manifest.permission.RECORD_AUDIO);
                }
            } else {
                request.deny();
                return;
            }
        }

        boolean allGranted = true;

        for (String permission : androidPermissions) {
            if (ContextCompat.checkSelfPermission(this, permission)
                != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (allGranted) {
            request.grant(request.getResources());
        } else {
            if (pendingWebPermissionRequest != null) {
                pendingWebPermissionRequest.deny();
            }

            pendingWebPermissionRequest = request;

            ActivityCompat.requestPermissions(
                this,
                androidPermissions.toArray(new String[0]),
                PERM_REQUEST_CODE
            );
        }
    }

    @Override
    public void onRequestPermissionsResult(
        int requestCode,
        @NonNull String[] permissions,
        @NonNull int[] grantResults
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        );

        if (requestCode != PERM_REQUEST_CODE
            || pendingWebPermissionRequest == null) {
            return;
        }

        boolean granted = grantResults.length > 0;

        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                granted = false;
                break;
            }
        }

        PermissionRequest request = pendingWebPermissionRequest;
        pendingWebPermissionRequest = null;

        if (granted && webView != null && !isFinishing()) {
            request.grant(request.getResources());
        } else {
            request.deny();
        }
    }

    private void loadInitialBundle() {
        // Build DEV selalu memakai HTML bawaan APK, bukan cache portal lama.
        if (CURRENT_VERSION.contains("-DEV")) {
            webView.loadUrl("file:///android_asset/index.html");
            return;
        }

        // Build DEV selalu memakai HTML bawaan APK, bukan cache portal lama.
        if (CURRENT_VERSION.contains("-DEV")) {
            webView.loadUrl("file:///android_asset/index.html");
            return;
        }

        if (CURRENT_VERSION.contains("-DEV")) {
            webView.loadUrl("file:///android_asset/index.html");
            return;
        }

        SharedPreferences prefs =
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        String cachedHtml = prefs.getString(KEY_CACHED_HTML, null);

        if (isUsableHtml(cachedHtml)) {
            webView.loadDataWithBaseURL(
                "https://hipni78.github.io/portal-guru-min4/",
                cachedHtml,
                "text/html",
                "UTF-8",
                null
            );
        } else {
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    private void loadBundledOrCachedFallback() {
        if (webView == null) return;
        if (CURRENT_VERSION.contains("-DEV")) { webView.loadUrl("file:///android_asset/index.html"); return; }

        SharedPreferences prefs =
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        String cachedHtml = prefs.getString(KEY_CACHED_HTML, null);

        if (isUsableHtml(cachedHtml)) {
            webView.loadDataWithBaseURL(
                "https://hipni78.github.io/portal-guru-min4/",
                cachedHtml,
                "text/html",
                "UTF-8",
                null
            );
        } else {
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    private boolean isUsableHtml(String html) {
        return html != null
            && html.length() > 50000
            && html.contains("bootPortalApp");
    }

    private boolean isNetworkAvailable() {
        try {
            ConnectivityManager cm =
                (ConnectivityManager) getSystemService(
                    Context.CONNECTIVITY_SERVICE
                );

            if (cm == null) return false;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network activeNetwork = cm.getActiveNetwork();

                if (activeNetwork == null) return false;

                NetworkCapabilities capabilities =
                    cm.getNetworkCapabilities(activeNetwork);

                return capabilities != null
                    && capabilities.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET
                    );
            }

            @SuppressWarnings("deprecation")
            NetworkInfo active = cm.getActiveNetworkInfo();

            return active != null && active.isConnected();

        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void checkServerUpdateInBackground() {
        // APK cabang pengembangan harus memakai HTML yang dibundel; jangan ditimpa
        // otomatis oleh versi produksi dari GitHub Pages.
        if (CURRENT_VERSION.contains("-DEV")) return;
        if (!isNetworkAvailable()) return;

        new Thread(() -> {
            try {
                String remoteVer =
                    fetchFirstAvailableText(VERSION_URLS);

                String extractedVer = extractJsonVersion(remoteVer);

                SharedPreferences prefs =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

                String lastSavedVer =
                    prefs.getString(KEY_CACHED_VER, CURRENT_VERSION);

                if (extractedVer != null
                    && !extractedVer.isEmpty()
                    && !extractedVer.equals(lastSavedVer)) {

                    String latestHtml =
                        fetchFirstAvailableText(HTML_URLS);

                    if (isUsableHtml(latestHtml)) {
                        prefs.edit()
                            .putString(KEY_CACHED_HTML, latestHtml)
                            .putString(KEY_CACHED_VER, extractedVer)
                            .apply();

                        runOnUiThread(() -> {
                            if (!isFinishing() && webView != null) {
                                webView.loadDataWithBaseURL(
                                    "https://hipni78.github.io/portal-guru-min4/",
                                    latestHtml,
                                    "text/html",
                                    "UTF-8",
                                    null
                                );
                            }
                        });
                    }
                }

            } catch (Exception ignored) {
                // Kegagalan server update tidak boleh menutup aplikasi.
            }
        }).start();
    }

    private String extractJsonVersion(String jsonStr) {
        if (jsonStr == null) return null;

        int idx = jsonStr.indexOf("\"version\"");
        if (idx == -1) return null;

        int colon = jsonStr.indexOf(":", idx);
        if (colon == -1) return null;

        int q1 = jsonStr.indexOf("\"", colon);
        if (q1 == -1) return null;

        int q2 = jsonStr.indexOf("\"", q1 + 1);
        if (q2 == -1) return null;

        return jsonStr.substring(q1 + 1, q2).trim();
    }

    private String fetchFirstAvailableText(String[] urls) {
        for (String baseUrl : urls) {
            HttpURLConnection conn = null;

            try {
                String sep = baseUrl.contains("?") ? "&" : "?";

                URL url = new URL(
                    baseUrl + sep + "_ts=" + System.currentTimeMillis()
                );

                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Cache-Control", "no-cache");

                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(
                            conn.getInputStream(),
                            "UTF-8"
                        )
                    )) {
                        StringBuilder sb = new StringBuilder();
                        String line;

                        while ((line = br.readLine()) != null) {
                            sb.append(line).append("\n");
                        }

                        if (sb.length() > 0) {
                            return sb.toString();
                        }
                    }
                }

            } catch (Exception ignored) {
                // Coba URL berikutnya.
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }

        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (apkUpdater != null) apkUpdater.resume();
    }

    @Override
    protected void onPause() {
        if (apkUpdater != null) apkUpdater.pause();
        super.onPause();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (apkUpdater != null) apkUpdater.result(requestCode, resultCode);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (apkUpdater != null) { apkUpdater.destroy(); apkUpdater = null; }
        if (skpDrive != null) { skpDrive.destroy(); skpDrive = null; }
        if (pendingWebPermissionRequest != null) {
            pendingWebPermissionRequest.deny();
            pendingWebPermissionRequest = null;
        }

        if (webView != null) {
            webView.stopLoading();
            webView.setWebChromeClient(null);
            webView.setWebViewClient(null);
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
