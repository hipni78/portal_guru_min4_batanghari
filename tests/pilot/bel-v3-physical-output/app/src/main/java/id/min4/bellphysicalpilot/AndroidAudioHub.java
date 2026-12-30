package id.min4.bellphysicalpilot;

import android.content.*;
import android.os.*;
import android.util.Log;

/** Isolated instrumentation-only process hub. No init outside verified emulator test. */
final class AndroidAudioHub {
    static final String EVIDENCE="output-pilot-evidence";
    private static AudioHub hub;private static NativeAudioDriver driver;private static long epoch;
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static void guard(){if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("main looper required");}
    private static SharedPreferences p(Context c){return c.getSharedPreferences(EVIDENCE,Context.MODE_PRIVATE);}
    private static void save(Context c,String s){
        SharedPreferences p=p(c);String old=p.getString("trace","");
        if(!p.edit().putString("trace",old+"\n"+s).commit())throw new IllegalStateException("Evidence failure");
        Log.i("MIN4OutputPilot",s);
    }
    static void reset(Context ctx,PlaybackLifecycle.Mode mode){
        guard();Context c=ctx.getApplicationContext();if(hub!=null)hub.revoke();long currentEpoch=++epoch;
        if(!p(c).edit().clear().commit())throw new IllegalStateException("Evidence reset");
        driver=new NativeAudioDriver(c,s->save(c,s));
        PlaybackLifecycle lifecycle=new PlaybackLifecycle(driver,(generation,nextAllowed,reason)->{
            // Post after sink returns, preserving order and avoiding reentrant completion.
            main.post(()->{if(hub==null||epoch!=currentEpoch)return;save(c,generation+" TERMINAL "+reason+" nextAllowed="+nextAllowed);
                try(SqliteStore db=new SqliteStore(c)){hub.complete(new UnifiedGate(db),generation,UnifiedScheduler.now(c),nextAllowed&&driver.allowed());}
                catch(RuntimeException e){hub.revoke();save(c,"HUB_COMPLETE_FAILED");}});
        },mode);
        hub=new AudioHub(lifecycle);
    }
    static boolean policyAllowed(){guard();return driver!=null&&driver.allowed();}
    static void mute(boolean value){guard();if(driver!=null)driver.mute(value);}
    private static void record(Context c,String label,AudioHub.Result r){
        if(!p(c).edit().putString(label+"-claim",r.claim).putString(label+"-action",r.action.name()).putLong(label+"-generation",r.generation).putString(label+"-verdict",r.verdict).commit())throw new IllegalStateException("Receipt write failed");
        save(c,label+" "+r.claim+" "+r.action+" "+r.verdict);
    }
    static void routine(Context c,UnifiedGate.Ticket ticket){guard();if(hub==null)return;try(SqliteStore db=new SqliteStore(c)){record(c,"routine-"+ticket.at,hub.routine(new UnifiedGate(db),ticket,UnifiedScheduler.now(c),driver.allowed()));}}
    static void special(Context c,String payload,String sig,String label){guard();if(hub==null)return;try(SqliteStore db=new SqliteStore(c)){record(c,"special-"+label,hub.special(new UnifiedGate(db),payload,sig,UnifiedScheduler.now(c),driver.allowed()));}}
    static String logout(Context c){guard();try(SqliteStore db=new SqliteStore(c)){return new AlarmController(new UnifiedGate(db),new UnifiedScheduler.AndroidPlatform(c)).logout();}finally{if(hub!=null)hub.revoke();++epoch;hub=null;driver=null;}}
}
