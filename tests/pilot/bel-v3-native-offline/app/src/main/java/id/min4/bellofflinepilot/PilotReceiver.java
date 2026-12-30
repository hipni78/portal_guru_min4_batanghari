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
            c.getSharedPreferences("offline-test-result",Context.MODE_PRIVATE).edit()
             .putString("decision",d.reason).putLong("due",at).putLong("actual",t.wall)
             .putLong("delay",t.wall-at).putBoolean("interactive",power!=null&&power.isInteractive()).commit();
            Log.i("MIN4OfflineTest","dry-run="+d.reason+" delayMs="+(t.wall-at)+" interactive="+(power!=null&&power.isInteractive()));
        }catch(Exception e){Log.e("MIN4OfflineTest","dry-run storage failure",e);}
    }
}
