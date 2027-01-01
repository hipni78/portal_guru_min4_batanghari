package id.kemenag.min4batanghari.portal;

import android.content.Context;
import android.webkit.JavascriptInterface;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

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
        // Tes dilakukan saat Activity aktif: tidak bergantung pada batas waktu
        // BroadcastReceiver atau izin penjadwalan alarm.
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
                tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 1400);
                new Handler(Looper.getMainLooper()).postDelayed(tone::release, 1600L);
            } catch (RuntimeException ignored) { }
            final TextToSpeech[] tts = new TextToSpeech[1];
            tts[0] = new TextToSpeech(appContext, status -> {
                if (status != TextToSpeech.SUCCESS || tts[0] == null) return;
                int lang = tts[0].setLanguage(new Locale("id", "ID"));
                if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts[0].setLanguage(Locale.getDefault());
                }
                tts[0].setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
                tts[0].setSpeechRate(0.9f);
                tts[0].setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { new Handler(Looper.getMainLooper()).post(() -> { if (tts[0] != null) { tts[0].shutdown(); tts[0] = null; } }); }
                    @Override public void onError(String id) { new Handler(Looper.getMainLooper()).post(() -> { if (tts[0] != null) { tts[0].shutdown(); tts[0] = null; } }); }
                });
                int result = tts[0].speak("Uji suara Portal Guru MIN 4 Batang Hari. Ini adalah tes nada peringatan dan narasi.", TextToSpeech.QUEUE_FLUSH, null, "MIN4_DIRECT_TEST");
                if (result == TextToSpeech.ERROR) { tts[0].shutdown(); tts[0] = null; }
            });
        });
    }
    @JavascriptInterface public void testEvent(String eventId, String title, String message) {
        // Tes langsung melalui layanan audio foreground: memakai ID kegiatan asli
        // agar pola nada dan naskah narasi sama persis dengan jadwal sebenarnya.
        Intent audio = new Intent(appContext, BellAudioService.class);
        audio.putExtra("id", eventId == null ? "MASUK" : eventId);
        audio.putExtra("title", title == null ? "Tes Audio MIN4" : title);
        audio.putExtra("message", message == null ? "Uji nada dan narasi native Android." : message);
        audio.putExtra("soundEnabled", true);
        audio.putExtra("voiceEnabled", true);
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                appContext.startForegroundService(audio);
            } else {
                appContext.startService(audio);
            }
        } catch (RuntimeException ex) {
            android.util.Log.e("MIN4Bell", "Gagal memulai tes audio per jadwal", ex);
            throw ex;
        }
    }

    @JavascriptInterface public String scheduleSimulation(int minutes) {
        return BellSimulation.schedule(appContext, minutes);
    }
    @JavascriptInterface public String cancelSimulation() {
        return BellSimulation.cancel(appContext);
    }
    @JavascriptInterface public String simulationStatus() {
        return BellSimulation.status(appContext);
    }
    @JavascriptInterface public void openSimulationAlarmPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            try {
                Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                intent.setData(android.net.Uri.parse("package:" + appContext.getPackageName()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                appContext.startActivity(intent);
            } catch (RuntimeException ex) {
                android.util.Log.w("MIN4BellSimulation", "Pengaturan izin alarm tidak tersedia", ex);
            }
        }
    }
    @JavascriptInterface public String platform() { return "android-native-alarm"; }
}
