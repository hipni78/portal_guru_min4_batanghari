package id.kemenag.min4batanghari.portal;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import androidx.core.app.NotificationCompat;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Menampilkan notifikasi bel dan membacakan narasi melalui mesin TTS Android. */
public class BellAlarmReceiver extends BroadcastReceiver {
    // ID v2 membuat Android membentuk kanal baru, sehingga pengaturan suara lama
    // dari kanal v1 tidak terus dipakai.
    private static final String CHANNEL_ID = "min4_school_bells_v2";

    @Override public void onReceive(Context context, Intent intent) {
        final String title = valueOr(intent == null ? null : intent.getStringExtra("title"),
            "Pengingat MIN 4 Batang Hari");
        final String message = valueOr(intent == null ? null : intent.getStringExtra("message"),
            "Waktunya kegiatan sekolah.");
        final String id = valueOr(intent == null ? null : intent.getStringExtra("id"), "bell");

        showNotification(context, title, message, id);
        playNativeAlarmChime();
        speakNarration(context, title, message);
    }

    private static String valueOr(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private void showNotification(Context context, String title, String message, String id) {
        NotificationManager nm = (NotificationManager)
            context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "Bel dan Narasi MIN4", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Suara dan narasi jadwal kegiatan MIN 4 Batang Hari");
            channel.setSound(sound, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build());
            channel.enableVibration(true);
            nm.createNotificationChannel(channel);
        }

        Intent open = new Intent(context, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(context, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(content);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) builder.setSound(sound);

        try {
            nm.notify(id.hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Narasi tetap dicoba meskipun izin notifikasi belum diberikan.
        }
    }

    // Bunyi bel native memakai STREAM_ALARM, terpisah dari audio WebView/notifikasi.
    private void playNativeAlarmChime() {
        ToneGenerator tone = null;
        try {
            tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 1400);
        } catch (RuntimeException ignored) {
            if (tone != null) tone.release();
            return;
        }
        final ToneGenerator activeTone = tone;
        new Handler(Looper.getMainLooper()).postDelayed(activeTone::release, 1600L);
    }

    private void speakNarration(Context context, String title, String message) {
        final BroadcastReceiver.PendingResult pending = goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final PowerManager.WakeLock wakeLock;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MIN4:BellNarration");
            wakeLock.acquire(25000L);
        } else {
            wakeLock = null;
        }

        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable finish = () -> {
            if (finished.compareAndSet(false, true)) {
                if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
                pending.finish();
            }
        };
        handler.postDelayed(finish, 22000L);

        final TextToSpeech[] engine = new TextToSpeech[1];
        engine[0] = new TextToSpeech(context.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS || engine[0] == null) {
                android.util.Log.e("MIN4Bell", "TTS engine gagal diinisialisasi; status=" + status);
                finish.run();
                return;
            }

            int languageResult = engine[0].setLanguage(new Locale("id", "ID"));
            if (languageResult == TextToSpeech.LANG_MISSING_DATA
                || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine[0].setLanguage(Locale.getDefault());
            }
            engine[0].setSpeechRate(0.95f);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                engine[0].setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            }
            engine[0].setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { }
                @Override public void onDone(String utteranceId) {
                    handler.post(() -> {
                        if (engine[0] != null) {
                            engine[0].shutdown();
                            engine[0] = null;
                        }
                        finish.run();
                    });
                }
                @Override public void onError(String utteranceId) {
                    handler.post(() -> {
                        if (engine[0] != null) {
                            engine[0].shutdown();
                            engine[0] = null;
                        }
                        finish.run();
                    });
                }
            });

            String narration = title + ". " + message;
            int result = engine[0].speak(narration, TextToSpeech.QUEUE_FLUSH,
                null, "MIN4_BELL_" + System.currentTimeMillis());
            if (result == TextToSpeech.ERROR) {
                android.util.Log.e("MIN4Bell", "TTS speak() mengembalikan ERROR");
                engine[0].shutdown();
                engine[0] = null;
                finish.run();
            }
        });
    }
}
