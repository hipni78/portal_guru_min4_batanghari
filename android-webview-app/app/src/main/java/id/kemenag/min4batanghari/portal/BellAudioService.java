package id.kemenag.min4batanghari.portal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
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
    private static PowerManager.WakeLock launchWakeLock;
    private PowerManager.WakeLock playbackWakeLock;
    private String simulationToken;
    private boolean toneAccepted;

    // The alarm broadcast's system lock is released on return from onReceive.
    // A short launch lock covers service startup; it never turns on the screen.
    static synchronized void acquireLaunchWakeLock(Context context) {
        releaseLaunchWakeLock();
        try {
            PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            launchWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MIN4:BellLaunch");
            launchWakeLock.setReferenceCounted(false);
            launchWakeLock.acquire(15000L);
        } catch (RuntimeException ex) { Log.w(TAG, "Wake lock startup tidak tersedia", ex); }
    }

    static synchronized void releaseLaunchWakeLock() {
        if (launchWakeLock != null) {
            try { if (launchWakeLock.isHeld()) launchWakeLock.release(); } catch (RuntimeException ignored) { }
            launchWakeLock = null;
        }
    }

    private void acquirePlaybackWakeLock(long timeout) {
        releasePlaybackWakeLock();
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            playbackWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MIN4:BellPlayback");
            playbackWakeLock.setReferenceCounted(false);
            playbackWakeLock.acquire(timeout);
        } catch (RuntimeException ex) { Log.w(TAG, "Wake lock audio tidak tersedia", ex); }
    }

    private void releasePlaybackWakeLock() {
        if (playbackWakeLock != null) {
            try { if (playbackWakeLock.isHeld()) playbackWakeLock.release(); } catch (RuntimeException ignored) { }
            playbackWakeLock = null;
        }
    }

    private void report(String stage, String detail, Boolean accepted) {
        BellSimulation.reportAudio(this, simulationToken, stage, detail, accepted, null, null);
    }

    private void failAudio(String detail) {
        report("FAILED", detail, null);
        finishService();
    }


    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        this.startId = startId;
        if (intent == null) {
            releaseLaunchWakeLock();
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        // A newer bell supersedes a previous playback; stale callbacks must not stop the new bell.
        if (!finished && simulationToken != null) report("FAILED", "Audio test sebelumnya digantikan oleh bel baru", null);
        playbackGeneration++;
        handler.removeCallbacksAndMessages(null);
        releaseTone();
        if(tts!=null){try{tts.stop();tts.shutdown();}catch(RuntimeException ignored){}tts=null;}
        final int generation=playbackGeneration;
        String title = intent.getStringExtra("title");
        String message = intent.getStringExtra("message");
        String id = intent.getStringExtra("id");
        simulationToken = intent.getStringExtra("simulationToken");
        toneAccepted = false;
        long watchdog = id != null && id.startsWith("SPECIAL_") ? 600000L : 90000L;
        finished = false;
        acquirePlaybackWakeLock(watchdog + 5000L);
        releaseLaunchWakeLock();
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (simulationToken != null) {
            Integer vol = null, max = null;
            try { if (am != null) { vol = am.getStreamVolume(AudioManager.STREAM_ALARM); max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM); } }
            catch (RuntimeException ignored) { }
            BellSimulation.reportAudio(this, simulationToken, "SERVICE_STARTED", null, null, vol, max);
        }
        boolean sound = intent.getBooleanExtra("soundEnabled", true);
        boolean voice = intent.getBooleanExtra("voiceEnabled", true);

        try {
            startForeground(NOTIFICATION_ID, buildOngoingNotification(title));
        } catch (RuntimeException ex) {
            Log.e(TAG, "Gagal memulai foreground audio", ex);
            report("FAILED", "Foreground audio gagal dimulai", null);
            releasePlaybackWakeLock();
            finished = true;
            stopSelf(startId);
            return START_NOT_STICKY;
        }

        report("FOREGROUND_READY", null, null);
        // Only special announcements need the extended watchdog; scheduled bells stay at 90s.
        handler.postDelayed(() -> {if(generation==playbackGeneration)failAudio("Audio belum selesai sebelum batas waktu");}, watchdog);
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
            report("TONE_REJECTED", "Mesin nada gagal dibuat", false);
            done.run();
            return;
        }
        int[][] pattern = BellAlarmReceiver.nativeTonePattern(id);
        playToneStep(pattern, 0, done);
    }

    private void playToneStep(int[][] pattern, int index, Runnable done) {
        if (tone == null || index >= pattern.length) {
            releaseTone();
            report(toneAccepted ? "TONE_DONE" : "TONE_REJECTED", toneAccepted ? null : "Tidak ada nada yang diterima Android", toneAccepted);
            done.run();
            return;
        }
        int[] note = pattern[index];
        try {
            boolean started = tone.startTone(note[0], note[1]);
            if (!started) Log.w(TAG, "ToneGenerator menolak nada ke-" + index);
            if (started) toneAccepted = true;
            report("TONE_PLAYING", null, toneAccepted);
            handler.postDelayed(() -> playToneStep(pattern, index + 1, done),
                note[1] + 180L);
        } catch (RuntimeException ex) {
            Log.e(TAG, "Gagal memutar pola nada", ex);
            releaseTone();
            report("TONE_REJECTED", "Pola nada mengalami kesalahan", toneAccepted);
            done.run();
        }
    }

    private void speak(String id, String title, String message) {
        final int generation=playbackGeneration;
        report("TTS_INITIALIZING", null, null);
        try {
            tts = new TextToSpeech(getApplicationContext(), status -> handler.post(() -> {
                if(generation!=playbackGeneration||finished)return;
                try {
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    Log.e(TAG, "Mesin TTS tidak siap, status=" + status);
                    failAudio("Mesin TTS tidak siap (" + status + ")");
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
                    failAudio("Bahasa Indonesia tidak tersedia di mesin TTS");
                    return;
                }
                // Prefer an installed Indonesian voice, if the engine offers one.
                // Avoid requiring a network TTS request when the phone is idle.
                try {
                    android.speech.tts.Voice current = tts.getVoice();
                    java.util.Set<android.speech.tts.Voice> voices = (current == null || current.isNetworkConnectionRequired()) ? tts.getVoices() : null;
                    if (voices != null) for (android.speech.tts.Voice candidate : voices) {
                        if (candidate != null && candidate.getLocale() != null
                                && "id".equals(candidate.getLocale().getLanguage())
                                && !candidate.isNetworkConnectionRequired()
                                && (candidate.getFeatures() == null || !candidate.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) {
                            if (tts.setVoice(candidate) == TextToSpeech.SUCCESS) break;
                        }
                    }
                } catch (RuntimeException ignored) { }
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
                        handler.post(() -> {if(generation==playbackGeneration && !finished)report("TTS_STARTED", null, null);});
                    }
                    @Override public void onDone(String utteranceId) {
                        if(lastUtterance.equals(utteranceId)){
                            Log.i(TAG, "Narasi selesai seluruhnya");
                            handler.post(() -> {if(generation==playbackGeneration && !finished){report("COMPLETE", null, null);finishService();}});
                        }
                    }
                    @Override public void onError(String utteranceId) {
                        Log.e(TAG, "TTS mengalami kesalahan");
                        handler.post(() -> {if(generation==playbackGeneration && !finished)failAudio("Mesin TTS gagal memutar narasi");});
                    }
                    @Override public void onError(String utteranceId, int errorCode) {
                        Log.e(TAG, "TTS error code=" + errorCode);
                        handler.post(() -> {if(generation==playbackGeneration && !finished)failAudio("TTS error code=" + errorCode);});
                    }
                });
                android.os.Bundle params = new android.os.Bundle();
                params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
                params.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, 0.0f);
                for(int part=0;part<parts.size();part++){
                    int result = tts.speak(parts.get(part), part==0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, params, utterancePrefix+part);
                    if(result==TextToSpeech.ERROR){Log.e(TAG,"TTS speak() gagal pada bagian "+part);failAudio("Android menolak permintaan narasi");return;}
                }
                } catch (RuntimeException ex) {
                    Log.e(TAG, "Konfigurasi/pemutaran TTS gagal", ex);
                    if(generation==playbackGeneration && !finished)failAudio("Konfigurasi/pemutaran TTS gagal");
                }
            }));
        } catch (RuntimeException ex) {
            Log.e(TAG, "Tidak dapat membuat mesin TTS", ex);
            failAudio("Tidak dapat membuat mesin TTS");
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
        releasePlaybackWakeLock();
        stopForeground(true);
        stopSelf(startId);
    }

    @Override public void onDestroy() {
        if (!finished && simulationToken != null) report("FAILED", "Layanan audio dihentikan sebelum selesai", null);
        playbackGeneration++;
        releasePlaybackWakeLock();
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
