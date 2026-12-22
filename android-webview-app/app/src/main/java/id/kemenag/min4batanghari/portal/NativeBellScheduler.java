package id.kemenag.min4batanghari.portal;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Menjadwalkan notifikasi bel native dari jadwal yang dihitung oleh index.html. */
public final class NativeBellScheduler {
    private static final String TAG = "MIN4Bell";
    private static final String PREFS = "min4_bell";
    private static final String ACTION = "id.kemenag.min4batanghari.portal.BELL";
    // Batas konservatif agar perangkat tidak kelebihan alarm terdaftar.
    private static final int MAX_ARMED = 35;
    private NativeBellScheduler() {}

    public static synchronized void replaceSchedule(Context context, String payload) {
        Context app = context.getApplicationContext();
        String safePayload = payload == null ? "[]" : payload;
        try {
            JSONArray items = new JSONArray(safePayload);
            cancelAll(app);
            AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (manager == null) return;
            List<String> ids = new ArrayList<>();
            long now = System.currentTimeMillis();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "bell-" + i);
                long at = item.optLong("at", 0L);
                if (id.trim().isEmpty() || at <= now) continue;
                if (ids.size() >= MAX_ARMED) break;
                Intent intent = new Intent(app, BellAlarmReceiver.class);
                intent.setAction(ACTION);
                intent.putExtra("id", id);
                intent.putExtra("title", item.optString("title", "Pengingat MIN 4 Batang Hari"));
                intent.putExtra("message", item.optString("message", "Waktunya kegiatan sekolah."));
                intent.putExtra("soundEnabled", item.optBoolean("soundEnabled", true));
                intent.putExtra("voiceEnabled", item.optBoolean("voiceEnabled", true));
                int requestCode = id.hashCode();
                PendingIntent pi = PendingIntent.getBroadcast(app, requestCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !manager.canScheduleExactAlarms()) {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    manager.setExact(AlarmManager.RTC_WAKEUP, at, pi);
                }
                ids.add(id);
            }
            StringBuilder joined = new StringBuilder();
            for (String id : ids) {
                if (joined.length() > 0) joined.append("\n");
                joined.append(id);
            }
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("schedule_json", safePayload)
                .putString("ids", joined.toString())
                .apply();
            Log.i(TAG, "Jadwal bel tersimpan: " + ids.size());
        } catch (Exception e) {
            Log.e(TAG, "Gagal memasang jadwal bel", e);
        }
    }

    public static synchronized void cancelAll(Context context) {
        Context app = context.getApplicationContext();
        android.content.SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String[] ids = prefs.getString("ids", "").split("\\n");
        AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        for (String id : ids) {
            if (id == null || id.isEmpty()) continue;
            Intent intent = new Intent(app, BellAlarmReceiver.class);
            intent.setAction(ACTION);
            PendingIntent pi = PendingIntent.getBroadcast(app, id.hashCode(), intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pi != null) {
                if (manager != null) manager.cancel(pi);
                pi.cancel();
            }
        }
        prefs.edit().remove("ids").remove("schedule_json").apply();
    }

    public static void restore(Context context) {
        android.content.SharedPreferences prefs = context.getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        replaceSchedule(context, prefs.getString("schedule_json", "[]"));
    }
}
