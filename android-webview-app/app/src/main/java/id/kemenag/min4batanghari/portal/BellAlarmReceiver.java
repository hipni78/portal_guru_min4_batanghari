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
    private static final String CHANNEL_ID = "min4_school_bells_v4";

    @Override public void onReceive(Context context, Intent intent) {
        final boolean simulation = BellSimulation.isSimulation(intent);
        if (simulation && !BellSimulation.consume(context, intent)) return;
        final String title = valueOr(intent == null ? null : intent.getStringExtra("title"),
            "Pengingat MIN 4 Batang Hari");
        final String message = valueOr(intent == null ? null : intent.getStringExtra("message"),
            "Waktunya kegiatan sekolah.");
        final String id = valueOr(intent == null ? null : intent.getStringExtra("id"), "bell");
        final boolean soundEnabled = intent == null || intent.getBooleanExtra("soundEnabled", true);
        final boolean voiceEnabled = intent == null || intent.getBooleanExtra("voiceEnabled", true);

        showNotification(context, title, message, id);
        Intent audio = new Intent(context, BellAudioService.class);
        audio.putExtra("title", title);
        audio.putExtra("message", message);
        audio.putExtra("id", id);
        audio.putExtra("soundEnabled", soundEnabled);
        audio.putExtra("voiceEnabled", voiceEnabled);
        final String runToken = simulation ? intent.getStringExtra("simulationToken") : null;
        if (runToken != null) audio.putExtra("simulationToken", runToken);
        // AlarmManager's wake lock ends when onReceive returns; bridge that gap
        // until the foreground audio service acquires its own bounded CPU lock.
        BellAudioService.acquireLaunchWakeLock(context);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(audio);
            else context.startService(audio);
        } catch (RuntimeException ex) {
            android.util.Log.e("MIN4Bell", "Tidak dapat memulai layanan audio", ex);
            BellAudioService.releaseLaunchWakeLock();
            if (simulation) BellSimulation.reportAudio(context, runToken, "FAILED", "Android menolak memulai layanan audio", null, null, null);
        }
        // Isi ulang jendela alarm setelah bel jadwal (bukan pengujian manual).
        if (id.startsWith("school-")) NativeBellScheduler.restore(context);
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
            // Kanal notifikasi dibuat senyap karena nada bel diputar satu kali
            // oleh BellAudioService melalui STREAM_ALARM. Ini mencegah bunyi ganda.
            channel.setSound(null, null);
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
        // Notifikasi tidak menambahkan suara kedua; audio dijalankan oleh
        // BellAudioService agar nada bel dan narasi berurutan.

        try {
            nm.notify(id.hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Narasi tetap dicoba meskipun izin notifikasi belum diberikan.
        }
    }

    // Pola nada khusus per jenis kegiatan; seluruhnya memakai STREAM_ALARM.
    static int[][] nativeTonePattern(String rawId) {
        String id = rawId == null ? "" : rawId.toUpperCase(Locale.ROOT);
        if (id.startsWith("SPECIAL_RAPAT_")) return new int[][]{{ToneGenerator.TONE_PROP_ACK,450},{ToneGenerator.TONE_PROP_ACK,450},{ToneGenerator.TONE_PROP_PROMPT,600}};
        if (id.startsWith("SPECIAL_PENTING_")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP2,450},{ToneGenerator.TONE_PROP_ACK,200},{ToneGenerator.TONE_PROP_BEEP2,650}};
        if (id.startsWith("SPECIAL_UMUM_")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP,340},{ToneGenerator.TONE_PROP_ACK,520}};
        if (id.startsWith("SPECIAL_KHUSUS_")) return new int[][]{{ToneGenerator.TONE_PROP_PROMPT,300},{ToneGenerator.TONE_PROP_BEEP,400},{ToneGenerator.TONE_PROP_ACK,650}};
        if (id.contains("YASIN")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP,380},{ToneGenerator.TONE_PROP_ACK,420},{ToneGenerator.TONE_PROP_BEEP2,620}};
        if (id.contains("UPACARA")) return new int[][]{{ToneGenerator.TONE_PROP_ACK,240},{ToneGenerator.TONE_PROP_BEEP2,240},{ToneGenerator.TONE_PROP_ACK,240},{ToneGenerator.TONE_PROP_BEEP2,240},{ToneGenerator.TONE_PROP_PROMPT,650}};
        if (id.contains("KEGIATAN_KEAGAMAAN")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP,400},{ToneGenerator.TONE_PROP_ACK,400},{ToneGenerator.TONE_PROP_PROMPT,620}};
        if (id.contains("PERGANTIAN")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP2,240},{ToneGenerator.TONE_PROP_BEEP2,240}};
        if (id.contains("SELESAI_ISOMA")) return new int[][]{{ToneGenerator.TONE_PROP_PROMPT,260},{ToneGenerator.TONE_PROP_ACK,260},{ToneGenerator.TONE_PROP_BEEP2,480}};
        if (id.contains("ISTIRAHAT_2") || id.contains("ISOMA")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP,320},{ToneGenerator.TONE_PROP_ACK,320},{ToneGenerator.TONE_PROP_PROMPT,560}};
        if (id.contains("SELESAI_ISTIRAHAT")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP2,250},{ToneGenerator.TONE_PROP_ACK,250},{ToneGenerator.TONE_PROP_PROMPT,480}};
        if (id.contains("ISTIRAHAT_1")) return new int[][]{{ToneGenerator.TONE_PROP_PROMPT,280},{ToneGenerator.TONE_PROP_ACK,280},{ToneGenerator.TONE_PROP_BEEP,480}};
        if (id.contains("MULAI_KBM")) return new int[][]{{ToneGenerator.TONE_PROP_ACK,300},{ToneGenerator.TONE_PROP_ACK,300},{ToneGenerator.TONE_PROP_PROMPT,560}};
        if (id.contains("BERAKHIR")) return new int[][]{{ToneGenerator.TONE_PROP_PROMPT,300},{ToneGenerator.TONE_PROP_ACK,300},{ToneGenerator.TONE_PROP_BEEP2,300},{ToneGenerator.TONE_PROP_BEEP,520}};
        if (id.contains("PULANG")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP,380},{ToneGenerator.TONE_PROP_ACK,380},{ToneGenerator.TONE_PROP_PROMPT,380},{ToneGenerator.TONE_PROP_BEEP2,700}};
        return new int[][]{{ToneGenerator.TONE_PROP_BEEP,340},{ToneGenerator.TONE_PROP_ACK,380},{ToneGenerator.TONE_PROP_PROMPT,620}};
    }

    private void playNativeAlarmChime(String id, Runnable after) {
        final ToneGenerator tone;
        try { tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100); }
        catch (RuntimeException ex) { if (after != null) after.run(); return; }
        final int[][] pattern = nativeTonePattern(id);
        final Handler handler = new Handler(Looper.getMainLooper());
        final int[] index = {0};
        final Runnable[] next = new Runnable[1];
        next[0] = () -> {
            if (index[0] >= pattern.length) {
                tone.release();
                if (after != null) after.run();
                return;
            }
            int[] note = pattern[index[0]++];
            try {
                tone.startTone(note[0], note[1]);
                handler.postDelayed(next[0], note[1] + 130L);
            } catch (RuntimeException ex) {
                tone.release();
                if (after != null) after.run();
            }
        };
        next[0].run();
    }

    static String reminderKey(String rawId) {
        String id = rawId == null ? "" : rawId.toUpperCase(Locale.ROOT);
        if (id.contains("YASIN")) return "YASINAN_BERSAMA";
        if (id.contains("UPACARA")) return "UPACARA_SENIN";
        if (id.contains("KEGIATAN_KEAGAMAAN")) return "KEGIATAN_KEAGAMAAN";
        if (id.contains("PERGANTIAN")) return "PERGANTIAN_JAM";
        if (id.contains("SELESAI_ISOMA")) return "SELESAI_ISOMA";
        if (id.contains("ISTIRAHAT_2") || id.contains("ISOMA")) return "ISTIRAHAT_2_ISOMA";
        if (id.contains("SELESAI_ISTIRAHAT")) return "SELESAI_ISTIRAHAT_1";
        if (id.contains("ISTIRAHAT_1")) return "ISTIRAHAT_1";
        if (id.contains("MULAI_KBM_SENIN")) return "MULAI_KBM_SENIN";
        if (id.contains("MULAI_KBM_JUMAT")) return "MULAI_KBM_JUMAT";
        if (id.contains("MULAI_KBM")) return "MULAI_KBM";
        if (id.contains("BERAKHIR")) return "BERAKHIR";
        if (id.contains("PULANG")) return "PULANG";
        return "MASUK";
    }

    static String buildFullNarration(String id, String title, String message) {
        if ("PERGANTIAN_JAM_SIMULASI".equals(id)) return "Assalamualaikum warahmatullahi wabarakatuh. Ini hanya simulasi bel pergantian jam pelajaran pada HP ini. Bukan pengumuman kegiatan madrasah. Waalaikumsalam warahmatullahi wabarakatuh.";
        if (id != null && id.startsWith("SPECIAL_")) return valueOr(message, "Pengumuman khusus MIN 4 Batang Hari.");
        String key = reminderKey(id);
        String script;
        switch (key) {
            case "KEGIATAN_KEAGAMAAN":
                script = "Perhatian, perhatian. Kegiatan keagamaan hari Jumat dimulai. Seluruh peserta didik dipersilakan mengikuti kegiatan dengan tertib dan khusyuk. Bapak dan Ibu guru dimohon mendampingi peserta didik sesuai tugas masing-masing.";
                break;
            case "YASINAN_BERSAMA":
                script = "Perhatian, perhatian. Pukul tujuh pagi. Waktu masuk madrasah hari Jumat telah tiba. Kegiatan Yasinan bersama segera dimulai. Bapak dan Ibu guru, tenaga kependidikan, serta seluruh peserta didik Madrasah Ibtidaiyah Negeri 4 Batang Hari dimohon segera mengambil tempat dan mengikuti pembacaan Surah Yasin bersama dengan tertib, khusyuk, dan penuh kekhidmatan.";
                break;
            case "MULAI_KBM_SENIN":
                script = "Perhatian, perhatian. Pukul tujuh lewat lima puluh menit. Kegiatan belajar mengajar hari Senin dimulai. Seluruh peserta didik dipersilakan menuju ruang kelas masing-masing dengan tertib. Bapak dan Ibu guru dimohon menuju kelas sesuai jadwal dan memulai pembelajaran. Mari kita belajar dengan sungguh-sungguh, disiplin, dan penuh semangat.";
                break;
            case "MULAI_KBM_JUMAT":
                script = "Perhatian, perhatian. Pukul tujuh lewat lima puluh menit. Kegiatan Yasinan bersama telah selesai dan kegiatan belajar mengajar hari Jumat dimulai. Seluruh peserta didik dipersilakan menuju ruang kelas masing-masing dengan tertib. Bapak dan Ibu guru dimohon menuju kelas sesuai jadwal dan memulai pembelajaran. Mari kita belajar dengan sungguh-sungguh dan penuh semangat.";
                break;
            case "MULAI_KBM":
                script = "Perhatian, perhatian. Kegiatan belajar mengajar dimulai. Bapak dan Ibu guru serta seluruh peserta didik dipersilakan melaksanakan pembelajaran dengan tertib. Mari mengikuti kegiatan pembelajaran dengan sungguh-sungguh dan penuh semangat.";
                break;
            case "PERGANTIAN_JAM":
                script = "Perhatian, perhatian. Waktu pergantian jam pelajaran. Bapak dan Ibu guru serta peserta didik dimohon bersiap untuk mengikuti pelajaran berikutnya dengan tertib. Guru yang akan mengajar pada jam berikutnya dipersilakan menuju kelas sesuai jadwal.";
                break;
            case "ISTIRAHAT_1":
                script = "Perhatian, perhatian. Waktu istirahat telah tiba. Silakan beristirahat dengan tertib, menjaga kebersihan, dan kembali ke kelas tepat waktu. Peserta didik dimohon menjaga keselamatan dan ketertiban selama waktu istirahat.";
                break;
            case "SELESAI_ISTIRAHAT_1":
                script = "Perhatian, perhatian. Waktu istirahat telah berakhir. Seluruh peserta didik dimohon kembali ke kelas untuk melanjutkan kegiatan pembelajaran. Bapak dan Ibu guru dipersilakan melanjutkan pembelajaran sesuai jadwal.";
                break;
            case "ISTIRAHAT_2_ISOMA":
                script = "Perhatian, perhatian. Waktu istirahat kedua sekaligus ISOMA telah tiba. Silakan melaksanakan istirahat, makan, dan ibadah dengan tertib. Mari menjaga kebersihan serta ketenangan lingkungan madrasah.";
                break;
            case "SELESAI_ISOMA":
                script = "Perhatian, perhatian. Waktu istirahat dan ISOMA telah berakhir. Seluruh peserta didik dimohon kembali ke kelas dan bersiap melanjutkan pembelajaran. Bapak dan Ibu guru dipersilakan melanjutkan kegiatan sesuai jadwal.";
                break;
            case "BERAKHIR":
                script = "Perhatian, perhatian. Kegiatan pembelajaran hari ini telah berakhir. Bapak dan Ibu guru dimohon menutup pembelajaran dengan tertib dan memastikan peserta didik menerima arahan untuk kegiatan berikutnya. Terima kasih atas kerja sama seluruh warga madrasah.";
                break;
            case "UPACARA_SENIN":
                script = "Perhatian, perhatian. Pukul tujuh pagi. Waktu masuk madrasah hari Senin telah tiba. Bapak dan Ibu guru, tenaga kependidikan, serta seluruh peserta didik Madrasah Ibtidaiyah Negeri 4 Batang Hari dimohon segera menuju lapangan upacara dan menempati barisan masing-masing. Petugas upacara dimohon mempersiapkan diri. Mari kita ikuti upacara bendera dengan tertib, disiplin, dan khidmat.";
                break;
            case "PULANG":
                script = "Perhatian, perhatian. Kegiatan pembelajaran hari ini telah selesai. Seluruh peserta didik dipersilakan pulang dengan tertib. Pastikan kelas tetap bersih dan rapi, berhati-hatilah di perjalanan, dan sampai bertemu kembali. Madrasah Ibtidaiyah Negeri 4 Batang Hari mengucapkan terima kasih.";
                break;
            default:
                script = "Perhatian, perhatian. Waktu masuk sekolah telah tiba. Kepada seluruh guru, tenaga kependidikan, dan peserta didik Madrasah Ibtidaiyah Negeri 4 Batang Hari, silakan bersiap mengikuti kegiatan madrasah dengan tertib. Bapak dan Ibu guru dimohon memastikan peserta didik berada di kelas masing-masing.";
                break;
        }
        // Narasi khusus Senin/Jumat sudah memuat pukul dan kegiatan.
        if (!"UPACARA_SENIN".equals(key) && !"MULAI_KBM_SENIN".equals(key)
            && !"YASINAN_BERSAMA".equals(key) && !"MULAI_KBM_JUMAT".equals(key)
            && message != null && !message.trim().isEmpty()) script += " " + message.trim();
        return "Assalamualaikum warahmatullahi wabarakatuh. " + script + " Waalaikumsalam warahmatullahi wabarakatuh.";
    }

    private void speakNarration(Context context, String title, String message, String id,
                                BroadcastReceiver.PendingResult pending) {
        final AtomicBoolean finished = new AtomicBoolean(false);
        final PowerManager.WakeLock wakeLock;
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MIN4:BellNarration");
            wakeLock.acquire(75000L);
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
        handler.postDelayed(finish, 70000L);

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
            engine[0].setSpeechRate(0.90f);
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

            String narration = buildFullNarration(id, title, message);
            android.os.Bundle speechParams = new android.os.Bundle();
            speechParams.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f);
            speechParams.putFloat(TextToSpeech.Engine.KEY_PARAM_PAN, 0.0f);
            int result = engine[0].speak(narration, TextToSpeech.QUEUE_FLUSH,
                speechParams, "MIN4_BELL_" + System.currentTimeMillis());
            if (result == TextToSpeech.ERROR) {
                android.util.Log.e("MIN4Bell", "TTS speak() mengembalikan ERROR");
                engine[0].shutdown();
                engine[0] = null;
                finish.run();
            }
        });
    }
}
