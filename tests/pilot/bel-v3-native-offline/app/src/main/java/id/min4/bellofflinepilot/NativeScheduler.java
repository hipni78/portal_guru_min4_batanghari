package id.min4.bellofflinepilot;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.*;

/** Actual Android exact alarm scheduling, DRY RUN. No inexact fallback or audio. */
public final class NativeScheduler {
    static final String ACTION="id.min4.bellofflinepilot.EXACT_DRY_RUN",PREF="offline-test-alarms";
    private NativeScheduler(){}
    public static LocalGate.Time now(Context c){
        long boot=-1;
        try{boot=Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT);}
        catch(Exception ignored){}
        return new LocalGate.Time(System.currentTimeMillis(),SystemClock.elapsedRealtime(),boot);
    }
    private static Intent intent(Context c,String digest,long at){
        return new Intent(c,PilotReceiver.class).setAction(ACTION)
            .setData(Uri.parse("min4test://offline/"+digest+"/"+at))
            .putExtra("digest",digest).putExtra("at",at);
    }
    private static PendingIntent pending(Context c,String digest,long at,int flags){
        return PendingIntent.getBroadcast(c,0,intent(c,digest,at),flags|PendingIntent.FLAG_IMMUTABLE);
    }
    public static synchronized void cancel(Context c){
        AlarmManager manager=c.getSystemService(AlarmManager.class);
        SharedPreferences prefs=c.getSharedPreferences(PREF,Context.MODE_PRIVATE);
        for(String key:prefs.getStringSet("armed",Collections.emptySet())){
            try{String[] p=key.split("\\|",-1);PendingIntent pi=pending(c,p[0],Long.parseLong(p[1]),PendingIntent.FLAG_NO_CREATE);
                if(pi!=null){if(manager!=null)manager.cancel(pi);pi.cancel();}
            }catch(Exception ignored){}
        }
        prefs.edit().remove("armed").commit();
    }
    public static synchronized String reschedule(Context c,LocalGate gate){
        cancel(c);
        AlarmManager manager=c.getSystemService(AlarmManager.class);
        if(manager==null)return "NO_ALARM_MANAGER";
        // Denied permission is a visible failure, not a silently delayed inexact alarm.
        if(Build.VERSION.SDK_INT>=31&&!manager.canScheduleExactAlarms())return "EXACT_PERMISSION_REQUIRED";
        List<LocalGate.Arm> arms=gate.armable(now(c));
        Set<String> ids=new HashSet<>();
        for(LocalGate.Arm a:arms)ids.add(a.digest+"|"+a.at);
        if(!c.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putStringSet("armed",ids).commit())return "ARM_LEDGER_FAILED";
        try{
            for(LocalGate.Arm a:arms)manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,a.elapsedAt,
                pending(c,a.digest,a.at,PendingIntent.FLAG_UPDATE_CURRENT));
            return "ARMED_"+arms.size();
        }catch(RuntimeException e){cancel(c);return "ARM_FAILED";}
    }
}
