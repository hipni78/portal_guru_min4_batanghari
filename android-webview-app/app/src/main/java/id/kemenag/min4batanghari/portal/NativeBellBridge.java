package id.kemenag.min4batanghari.portal;

import android.content.Context;
import android.webkit.JavascriptInterface;

/** Jembatan JavaScript khusus WebView aplikasi Android Portal Guru MIN4. */
public class NativeBellBridge {
    private final Context appContext;
    public NativeBellBridge(Context context) { appContext = context.getApplicationContext(); }
    @JavascriptInterface public void replaceSchedule(String json) {
        NativeBellScheduler.replaceSchedule(appContext, json);
    }
    @JavascriptInterface public void cancelSchedule() {
        NativeBellScheduler.replaceSchedule(appContext, "[]");
    }
    @JavascriptInterface public String platform() { return "android-native-alarm"; }
}
