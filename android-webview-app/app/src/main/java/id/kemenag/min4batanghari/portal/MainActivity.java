package id.kemenag.min4batanghari.portal;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private static final int PERM_REQUEST_CODE = 101;
    private static final String PREFS_NAME = "PortalMin4AutoUpdatePrefs";
    private static final String KEY_CACHED_HTML = "cached_server_html";
    private static final String KEY_CACHED_VER = "cached_server_version";
    private static final String CURRENT_VERSION = "14.9.38-STABIL";

    // Ganti URL ini dengan URL GitHub Pages / server utama Bapak bila berbeda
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

        requestMediaPermissionsIfNeeded();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame()) {
                    loadBundledOrCachedFallback();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    request.grant(request.getResources());
                }
            }
        });

        loadInitialBundle();
        checkServerUpdateInBackground();
    }

    private void loadInitialBundle() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String cachedHtml = prefs.getString(KEY_CACHED_HTML, null);
        if (cachedHtml != null && cachedHtml.length() > 50000 && cachedHtml.contains("bootPortalApp")) {
            webView.loadDataWithBaseURL("https://hipni78.github.io/portal-guru-min4/", cachedHtml, "text/html", "UTF-8", null);
        } else {
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    private void loadBundledOrCachedFallback() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String cachedHtml = prefs.getString(KEY_CACHED_HTML, null);
        if (cachedHtml != null && cachedHtml.length() > 50000 && cachedHtml.contains("bootPortalApp")) {
            webView.loadDataWithBaseURL("https://hipni78.github.io/portal-guru-min4/", cachedHtml, "text/html", "UTF-8", null);
        } else {
            webView.loadUrl("file:///android_asset/index.html");
        }
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        NetworkInfo active = cm.getActiveNetworkInfo();
        return active != null && active.isConnected();
    }

    private void checkServerUpdateInBackground() {
        if (!isNetworkAvailable()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String remoteVer = fetchFirstAvailableText(VERSION_URLS);
                    String extractedVer = extractJsonVersion(remoteVer);
                    SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                    String lastSavedVer = prefs.getString(KEY_CACHED_VER, CURRENT_VERSION);

                    if (extractedVer != null && !extractedVer.isEmpty() && !extractedVer.equals(lastSavedVer)) {
                        String latestHtml = fetchFirstAvailableText(HTML_URLS);
                        if (latestHtml != null && latestHtml.length() > 50000 && latestHtml.contains("bootPortalApp")) {
                            prefs.edit()
                                .putString(KEY_CACHED_HTML, latestHtml)
                                .putString(KEY_CACHED_VER, extractedVer)
                                .apply();

                            final String htmlToRender = latestHtml;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (!isFinishing() && webView != null) {
                                        webView.loadDataWithBaseURL("https://hipni78.github.io/portal-guru-min4/", htmlToRender, "text/html", "UTF-8", null);
                                    }
                                }
                            });
                        }
                    }
                } catch (Exception ignored) {
                }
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
                URL url = new URL(baseUrl + sep + "_ts=" + System.currentTimeMillis());
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Cache-Control", "no-cache");
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append("\n");
                    }
                    br.close();
                    if (sb.length() > 0) return sb.toString();
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private void requestMediaPermissionsIfNeeded() {
        String[] needed = new String[]{
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        };
        boolean needAsk = false;
        for (String perm : needed) {
            if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
                needAsk = true;
                break;
            }
        }
        if (needAsk) {
            ActivityCompat.requestPermissions(this, needed, PERM_REQUEST_CODE);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
