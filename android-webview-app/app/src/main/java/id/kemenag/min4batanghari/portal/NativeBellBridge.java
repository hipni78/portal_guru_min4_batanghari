package id.kemenag.min4batanghari.portal;

import android.content.Context;
import android.webkit.JavascriptInterface;
import android.content.Intent;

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
    @JavascriptInterface public void testNow() {
        Intent intent = new Intent(appContext, BellAlarmReceiver.class);
        intent.setAction("id.kemenag.min4batanghari.portal.BELL_TEST");
        intent.putExtra("id", "bell-test-" + System.currentTimeMillis());
        intent.putExtra("title", "Uji suara bel MIN 4 Batang Hari");
        intent.putExtra("message", "Ini adalah uji bunyi bel dan narasi aplikasi.");
        appContext.sendBroadcast(intent);
    }
    @JavascriptInterface public String platform() { return "android-native-alarm"; }
}
