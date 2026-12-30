package id.min4.bellaudiopilot;
import android.content.*;
import android.util.Log;

/** Single in-process Android receiver hub. Only dummy dry-run commands; no sound. */
final class AndroidAudioHub {
    static final String EVIDENCE="audio-pilot-receipts";
    private static DryRunAudioProbe probe=new DryRunAudioProbe();
    private static AudioHub hub=new AudioHub(probe);
    private AndroidAudioHub(){}
    static synchronized void reset(Context c){hub.revoke();probe=new DryRunAudioProbe();hub=new AudioHub(probe);if(!c.getSharedPreferences(EVIDENCE,Context.MODE_PRIVATE).edit().clear().commit())throw new IllegalStateException("Evidence reset");}
    static synchronized void routine(Context c,UnifiedGate.Ticket ticket){
        try(SqliteStore db=new SqliteStore(c)){
            AudioHub.Result r=hub.routine(new UnifiedGate(db),ticket,UnifiedScheduler.now(c),true);
            record(c,"routine-"+ticket.at,r);
        }catch(RuntimeException e){Log.e("MIN4AudioTest","Routine dry-run failed; no output",e);}
    }
    static synchronized void special(Context c,String payload,String signature,String receiptLabel){
        try(SqliteStore db=new SqliteStore(c)){
            AudioHub.Result r=hub.special(new UnifiedGate(db),payload,signature,UnifiedScheduler.now(c),true);
            record(c,"special-"+receiptLabel,r);
        }catch(RuntimeException e){Log.e("MIN4AudioTest","Special dry-run failed; no output",e);}
    }
    // Deliberately test-only: callbacks come from emulated completion, not real TTS.
    static synchronized PlaybackArbiter.Outcome complete(Context c,long generation){
        try(SqliteStore db=new SqliteStore(c)){return hub.complete(new UnifiedGate(db),generation,UnifiedScheduler.now(c),true);}
    }
    static synchronized String logout(Context c){
        try(SqliteStore db=new SqliteStore(c)){
            String status=new AlarmController(new UnifiedGate(db),new UnifiedScheduler.AndroidPlatform(c)).logout();
            hub.revoke();return status;
        }catch(RuntimeException e){hub.revoke();throw e;}
    }
    static synchronized long generation(){return hub.generation();}
    static synchronized PlaybackArbiter.Kind active(){return hub.activeKind();}
    static synchronized int queue(){return hub.queued();}
    static synchronized int starts(){return probe.starts;}
    static synchronized int routineStarts(){return probe.routineStarts;}
    static synchronized int urgentStarts(){return probe.urgentStarts;}
    static synchronized int preemptions(){return probe.preemptions;}
    private static void record(Context c,String label,AudioHub.Result r){
        SharedPreferences p=c.getSharedPreferences(EVIDENCE,Context.MODE_PRIVATE);
        boolean saved=p.edit().putString(label+"-claim",r.claim).putString(label+"-action",r.action.name())
            .putString(label+"-verdict",r.verdict).putInt(label+"-receipts",p.getInt(label+"-receipts",0)+1).commit();
        if(!saved)throw new IllegalStateException("Evidence record");
        Log.i("MIN4AudioTest",label+" claim="+r.claim+" action="+r.action+" verdict="+r.verdict);
    }
}
