package id.kemenag.min4batanghari.portal;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;

public class BellAlarmReceiver extends BroadcastReceiver {
    private static final String CHANNEL_ID = "min4_school_bells_v1";

    @Override public void onReceive(Context context, Intent intent) {
        String title = intent == null ? null : intent.getStringExtra("title");
        String message = intent == null ? null : intent.getStringExtra("message");
        String id = intent == null ? "bell" : intent.getStringExtra("id");
        if (title == null) title = "Pengingat MIN 4 Batang Hari";
        if (message == null) message = "Waktunya kegiatan sekolah.";
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "Bel dan Pengingat MIN4", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Notifikasi jadwal kegiatan MIN 4 Batang Hari");
            channel.setSound(sound, new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM).build());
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
        nm.notify(id == null ? title.hashCode() : id.hashCode(), builder.build());
    }
}
