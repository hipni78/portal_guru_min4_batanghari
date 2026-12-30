package id.min4.bellofflinepilot;
import android.content.*;
import android.os.PowerManager;
import android.util.Log;

/** Non-exported receiver. Re-read signed grant and atomically claim; never play a tone. */
public final class PilotReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        if(!NativeScheduler.ACTION.equals(i.getAction()))return;
        long at=i.getLongExtra("at",-1L);String digest=i.getStringExtra("digest");
        LocalGate.Time t=NativeScheduler.now(c);
        try(SqliteStore db=new SqliteStore(c)){
            LocalGate.Decision d=new LocalGate(db).claim(digest,at,t,false,false);
            PowerManager power=c.getSystemService(PowerManager.class);
            SharedPreferences prefs=c.getSharedPreferences("offline-test-result",Context.MODE_PRIVATE);
            String k="event-"+at+"-";
            boolean interactive=power!=null&&power.isInteractive(),idle=power!=null&&power.isDeviceIdleMode(),saver=power!=null&&power.isPowerSaveMode();
            boolean saved=prefs.edit()
             .putString("decision",d.reason).putLong("due",at).putLong("actual",t.wall)
             .putLong("delay",t.wall-at).putBoolean("interactive",interactive)
             .putString(k+"decision",d.reason).putLong(k+"delay",t.wall-at).putLong(k+"elapsed",t.elapsed)
             .putBoolean(k+"interactive",interactive).putBoolean(k+"idle",idle).putBoolean(k+"saver",saver)
             .putInt(k+"count",prefs.getInt(k+"count",0)+1).commit();
            if(!saved)throw new IllegalStateException("Test evidence write failed");
            Log.i("MIN4OfflineTest","dry-run="+d.reason+" delayMs="+(t.wall-at)+" interactive="+interactive+" deepIdle="+idle+" batterySaver="+saver);
        }catch(Exception e){Log.e("MIN4OfflineTest","dry-run storage failure",e);}
    }
}
