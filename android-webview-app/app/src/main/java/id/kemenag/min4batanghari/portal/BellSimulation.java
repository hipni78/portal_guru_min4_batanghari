package id.kemenag.min4batanghari.portal;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.UUID;

/** One-shot, device-local alarm test. Deliberately independent of school schedule,
 *  Kaldik, FCM and NativeBellScheduler's cancel/restore window. */
final class BellSimulation {
    static final String ACTION = "id.kemenag.min4batanghari.portal.BELL_SIMULATION";
    private static final int REQUEST_CODE = 14989;
    private static final String PREFS = "min4_bell_simulation";
    private static final long MAX_LATE_MS = 600000L;
    private BellSimulation() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Intent intent(Context context) {
        return new Intent(context, BellAlarmReceiver.class).setAction(ACTION);
    }

    static boolean isSimulation(Intent intent) {
        return intent != null && ACTION.equals(intent.getAction());
    }

    private static void cancelAlarm(Context context, AlarmManager manager) {
        PendingIntent previous = PendingIntent.getBroadcast(context, REQUEST_CODE, intent(context),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);
        if (previous != null) {
            if (manager != null) manager.cancel(previous);
            previous.cancel();
        }
    }

    private static String result(boolean ok, String message, Context context) {
        try {
            JSONObject obj = new JSONObject(status(context));
            obj.put("ok", ok);
            obj.put("message", message);
            return obj.toString();
        } catch (Exception e) { return "{\"ok\":false,\"message\":\"Status simulasi tidak dapat dibaca.\"}"; }
    }

    static synchronized String schedule(Context context, int minutes) {
        Context app = context.getApplicationContext();
        if (minutes != 1 && minutes != 3 && minutes != 5)
            return result(false, "Pilih jeda 1, 3, atau 5 menit.", app);
        AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return result(false, "Layanan alarm tidak tersedia.", app);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !manager.canScheduleExactAlarms())
            return result(false, "Izinkan Alarm & pengingat terlebih dahulu untuk menguji bel saat layar mati.", app);
        SharedPreferences sp = prefs(app);
        String token = UUID.randomUUID().toString();
        long scheduledElapsed = SystemClock.elapsedRealtime();
        long dueElapsed = scheduledElapsed + minutes * 60000L;
        long dueWall = System.currentTimeMillis() + minutes * 60000L;
        try {
            cancelAlarm(app, manager);
            if (!sp.edit().clear().putString("token", token).putString("status", "PENDING")
                    .putLong("scheduledElapsed", scheduledElapsed).putLong("dueElapsed", dueElapsed)
                    .putLong("dueWall", dueWall).putInt("minutes", minutes).commit()) {
                return result(false, "Gagal menyimpan simulasi.", app);
            }
            Intent event = intent(app);
            event.putExtra("simulationToken", token);
            event.putExtra("id", "PERGANTIAN_JAM_SIMULASI");
            event.putExtra("title", "Simulasi Bel Pergantian Jam");
            event.putExtra("message", "Tes lokal. Bukan pemberitahuan kegiatan madrasah.");
            event.putExtra("soundEnabled", true);
            event.putExtra("voiceEnabled", true);
            PendingIntent pi = PendingIntent.getBroadcast(app, REQUEST_CODE, event,
                    PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE);
            manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, dueElapsed, pi);
            return result(true, "Simulasi dijadwalkan. Silakan kunci layar HP.", app);
        } catch (RuntimeException ex) {
            cancelAlarm(app, manager);
            sp.edit().putString("status", "FAILED").remove("token").commit();
            android.util.Log.e("MIN4BellSimulation", "Gagal menjadwalkan simulasi", ex);
            return result(false, "Gagal menjadwalkan simulasi. Periksa izin alarm.", app);
        }
    }

    static synchronized String cancel(Context context) {
        Context app = context.getApplicationContext();
        AlarmManager manager = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
        cancelAlarm(app, manager);
        SharedPreferences sp = prefs(app);
        if ("PENDING".equals(sp.getString("status", "")))
            sp.edit().putString("status", "CANCELED").remove("token").commit();
        return result(true, "Simulasi tertunda dibatalkan.", app);
    }

    /** Token and one-shot consumption guard against duplicate/stale broadcasts. */
    static synchronized boolean consume(Context context, Intent event) {
        SharedPreferences sp = prefs(context);
        String token = event == null ? null : event.getStringExtra("simulationToken");
        if (token == null || !token.equals(sp.getString("token", "")) || !"PENDING".equals(sp.getString("status", ""))) return false;
        long now = SystemClock.elapsedRealtime();
        long due = sp.getLong("dueElapsed", 0L);
        if (due <= 0L || now < due - 2000L || now > due + MAX_LATE_MS) {
            sp.edit().putString("status", "EXPIRED").remove("token").commit();
            return false;
        }
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        SharedPreferences.Editor editor = sp.edit().putString("status", "RECEIVED")
                .putLong("receivedWall", System.currentTimeMillis()).putLong("delayMs", now - due)
                .remove("token");
        if (pm != null) editor.putBoolean("screenOff", !pm.isInteractive());
        return editor.commit();
    }

    static synchronized void audioFailed(Context context) {
        SharedPreferences sp = prefs(context);
        if ("RECEIVED".equals(sp.getString("status", "")))
            sp.edit().putString("status", "AUDIO_FAILED").apply();
    }

    static synchronized String status(Context context) {
        SharedPreferences sp = prefs(context);
        String state = sp.getString("status", "NONE");
        long now = SystemClock.elapsedRealtime();
        long due = sp.getLong("dueElapsed", 0L);
        if ("PENDING".equals(state) && (now < sp.getLong("scheduledElapsed", 0L) || now > due + MAX_LATE_MS)) {
            state = "EXPIRED";
            sp.edit().putString("status", state).remove("token").commit();
        }
        try {
            JSONObject obj = new JSONObject();
            obj.put("status", state);
            obj.put("dueWall", sp.getLong("dueWall", 0L));
            obj.put("receivedWall", sp.getLong("receivedWall", 0L));
            obj.put("minutes", sp.getInt("minutes", 0));
            obj.put("remainingMs", "PENDING".equals(state) ? Math.max(0L, due - now) : 0L);
            if (sp.contains("delayMs")) obj.put("delayMs", sp.getLong("delayMs", 0L));
            if (sp.contains("screenOff")) obj.put("screenOff", sp.getBoolean("screenOff", false));
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            obj.put("exactAllowed", am != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()));
            return obj.toString();
        } catch (Exception e) { return "{\"status\":\"FAILED\"}"; }
    }
}
