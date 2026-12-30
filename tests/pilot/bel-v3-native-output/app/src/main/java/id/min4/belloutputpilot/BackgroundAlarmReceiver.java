package id.min4.belloutputpilot;
import android.content.*;
import android.os.*;
import android.util.Log;

/** Private, emulator-only exact alarm receiver in a separate process. */
public final class BackgroundAlarmReceiver extends BroadcastReceiver {
    static final String TAG="MIN4BackgroundPilot", SESSION="bg-output-test", ACCOUNT="TEST-BG-ACCOUNT";
    static final String LEDGER="background-alarm-test-ledger";
    static boolean emulator(){
        String s=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.HARDWARE+" "+Build.PRODUCT).toLowerCase(java.util.Locale.ROOT);
        return s.contains("generic")||s.contains("ranchu")||s.contains("goldfish")||s.contains("sdk_gphone")||s.contains("emulator");
    }
    static boolean valid(UnifiedGate.Ticket t){return emulator()&&t!=null&&t.engine==UnifiedGate.Engine.V3&&ACCOUNT.equals(t.account)&&SESSION.equals(t.session);}
    static void log(String s){Log.i(TAG,s);}
    static String states(Context c){
        PowerManager p=c.getSystemService(PowerManager.class);
        if(p==null)return "interactive=-1 idle=-1 power_save=-1";
        return "interactive="+(p.isInteractive()?1:0)+" idle="+(p.isDeviceIdleMode()?1:0)+" power_save="+(p.isPowerSaveMode()?1:0);
    }
    static UnifiedScheduler.AndroidPlatform platform(Context c){return new UnifiedScheduler.AndroidPlatform(c,BackgroundAlarmReceiver.class,LEDGER);}
    @Override public void onReceive(Context c,Intent i){
        UnifiedGate.Ticket t=UnifiedScheduler.ticket(i);
        if(!valid(t)){log("FAIL_ANDROID_BG_OUTPUT invalid_alarm_ticket");return;}
        long late=SystemClock.elapsedRealtime()-t.elapsedAt;
        log("ANDROID_BG_ALARM_RECEIVED pid="+android.os.Process.myPid()+" late_ms="+late+" "+states(c));
        try{
            c.startForegroundService(new Intent(i).setClass(c,BackgroundPlaybackService.class));
        }catch(RuntimeException e){log("FAIL_ANDROID_BG_OUTPUT start_foreground_service "+e.getClass().getSimpleName());}
    }
}
