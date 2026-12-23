package id.kemenag.min4batanghari.portal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.util.Locale;

/** Layanan foreground khusus agar audio bel dan narasi tetap hidup setelah receiver selesai. */
public class BellAudioService extends Service {
    private static final String TAG = "MIN4BellAudio";
    private static final String CHANNEL = "min4_bell_audio_service";
    private static final int NOTIFICATION_ID = 90457;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ToneGenerator tone;
    private TextToSpeech tts;
    private int startId;
    private boolean finished;
    private volatile int playbackGeneration;

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        this.startId = startId;
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        // A newer bell supersedes a previous playback; stale callbacks must not stop the new bell.
        playbackGeneration++;
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        if(tts!=null){try{tts.stop();tts.shutdown();}catch(RuntimeException ignored){}tts=null;}
        final int generation=playbackGeneration;
        String title = intent.getStringExtra("title");
        String message = intent.getStringExtra("message");
        String id = intent.getStringExtra("id");
        boolean sound = intent.getBooleanExtra("soundEnabled", true);
        boolean voice = intent.getBooleanExtra("voiceEnabled", true);

        try {
            startForeground(NOTIFICATION_ID, buildOngoingNotification(title));
        } catch (RuntimeException ex) {
            Log.e(TAG, "Gagal memulai foreground audio", ex);
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        finished = false;
        // Only special announcements need the extended watchdog; scheduled bells stay at 90s.
        handler.postDelayed(() -> {if(generation==playbackGeneration)finishService();}, id != null && id.startsWith("SPECIAL_") ? 600000L : 90000L);
        if (sound) playTone(id, () -> {
            if (voice) speak(id, title, message);
            else finishService();
        });
        else if (voice) speak(id, title, message);
        else finishService();

        return START_NOT_STICKY;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel channel = new NotificationChannel(
                    CHANNEL, "Layanan audio pengingat MIN4", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("Menjaga proses nada bel dan narasi tetap berjalan.");
                channel.setSound(null, null);
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildOngoingNotification(String title) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 90457, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title == null ? "Pengingat MIN 4 Batang Hari" : title)
            .setContentText("Audio bel dan narasi sedang diputar")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pi)
            .build();
    }

    private void playTone(String id, Runnable done) {
        try {
            tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        } catch (RuntimeException ex) {
            Log.e(TAG, "ToneGenerator gagal dibuat", ex);
            done.run();
            return;
        }
        int[][] pattern = BellAlarmReceiver.nativeTonePattern(id);
        playToneStep(pattern, 0, done);
    }

    private void playToneStep(int[][] pattern, int index, Runnable done) {
        if (tone == null || index >= pattern.length) {
            releaseTone();
            done.run();
            return;
        }
        int[] note = pattern[index];
        try {
            boolean started = tone.startTone(note[0], note[1]);
            if (!started) Log.w(TAG, "ToneGenerator menolak nada ke-" + index);
            handler.postDelayed(() -> playToneStep(pattern, index + 1, done),
                note[1] + 180L);
        } catch (RuntimeException ex) {
            Log.e(TAG, "Gagal memutar pola nada", ex);
            releaseTone();
            done.run();
        }
    }

    private void speak(String id, String title, String message) {
        final int generation=playbackGeneration;
        try {
            tts = new TextToSpeech(getApplicationContext(), status -> {
                if(generation!=playbackGeneration||finished)return;
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    Log.e(TAG, "Mesin TTS tidak siap, status=" + status);
                    finishService();
                    return;
                }
                int language = tts.setLanguage(new Locale("id", "ID"));
                if (language == TextToSpeech.LANG_MISSING_DATA
                    || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                    language = tts.setLanguage(new Locale("id"));
                }
                if (language == TextToSpeech.LANG_MISSING_DATA
                    || language == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.e(TAG, "Bahasa Indonesia tidak tersedia pada mesin TTS");
                }
                tts.setSpeechRate(0.90f);
                tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
                String script = BellAlarmReceiver.buildFullNarration(id, title, message);
                boolean special = id != null && id.startsWith("SPECIAL_");
                java.util.List<String> parts = special ? SpecialBellNarration.split(script, Math.min(350, TextToSpeech.getMaxSpeechInputLength())) : java.util.Collections.singletonList(script);
                final String utterancePrefix = "MIN4_SERVICE_" + System.currentTimeMillis() + "_";
                final String lastUtterance = utterancePrefix + (parts.size()-1);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {
                        Log.i(TAG, "Narasi mulai diputar");
                    }
                    @Override public void onDone(String utteranceId) {
                        if(lastUtterance.equals(utteranceId)){
                            Log.i(TAG, "Narasi selesai seluruhnya");
                            handler.post(() -> {if(generation==playbackGeneration)finishService();});
                        }
                    }
                    @Override public void onError(String utteranceId) {
                        Log.e(TAG, "TTS mengalami kesalahan");
                        handler.post(() -> {if(generation==playbackGeneration)finishService();});
                    }
                    @Override public void onError(String utteranceId, int errorCode) {
                        Log.e(TAG, "TTS error code=" + errorCode);
                        handler.post(() -> {if(generation==playbackGeneration)finishService();});
                    }
                });
                android.os.Bundle params = new android.os.Bundle();
                params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
                params.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, 0.0f);
                for(int part=0;part<parts.size();part++){
                    int result = tts.speak(parts.get(part), part==0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, params, utterancePrefix+part);
                    if(result==TextToSpeech.ERROR){Log.e(TAG,"TTS speak() gagal pada bagian "+part);finishService();return;}
                }
            });
        } catch (RuntimeException ex) {
            Log.e(TAG, "Tidak dapat membuat mesin TTS", ex);
            finishService();
        }
    }

    private void releaseTone() {
        if (tone != null) {
            try { tone.stopTone(); tone.release(); } catch (RuntimeException ignored) { }
            tone = null;
        }
    }

    private void finishService() {
        if (finished) return;
        finished = true;
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (RuntimeException ignored) { }
            tts = null;
        }
        stopForeground(true);
        stopSelf(startId);
    }

    @Override public void onDestroy() {
        playbackGeneration++;
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); } catch (RuntimeException ignored) { }
            tts = null;
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
