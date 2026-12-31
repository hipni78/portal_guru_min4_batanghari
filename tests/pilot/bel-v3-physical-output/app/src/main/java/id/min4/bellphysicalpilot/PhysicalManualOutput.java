package id.min4.bellphysicalpilot;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** User-confirmed, foreground-only native diagnostic. No alarm, FGS, lease or routine claim.
 * Same real driver as scheduled playback, with independent evidence and cancellation. */
final class PhysicalManualOutput {
    private final Context c;
    private final BooleanSupplier visible;
    private final Consumer<String> result;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Set<String> trace=new HashSet<>();
    private final String session="manual-"+UUID.randomUUID();
    private final NativeAudioDriver driver;
    private boolean active,evidenceOk=true,completed;
    private final long generation=1;
    private final Runnable guard=new Runnable(){public void run(){
        if(!active)return;
        if(!safe())finish("STATE_CHANGED",false);
        else main.postDelayed(this,250);
    }};
    PhysicalManualOutput(Context ctx,BooleanSupplier isVisible,Consumer<String> onResult){
        c=ctx.getApplicationContext();visible=isVisible;result=onResult;
        driver=new NativeAudioDriver(c,this::nativeLog);
    }
    boolean active(){return active;}
    boolean canObserve(){return completed&&!active&&evidenceOk;}
    boolean observe(String observation){if(!canObserve()||!PhysicalTestPolicy.validObservation(observation))return false;
        log("PHYSICAL_MANUAL_USER_OBSERVATION "+observation);return evidenceOk;}

    private boolean safe(){try(PhysicalEvidence e=new PhysicalEvidence(c)){
        return PhysicalTestPolicy.manualAllowed(true,e.read()==null,visible.getAsBoolean(),
            PhysicalConditions.screenOn(c),PhysicalConditions.offline(c),driver.allowed());
    }catch(RuntimeException ex){return false;}}
    private void log(String marker){
        android.util.Log.i("MIN4PhysicalPilot",marker);
        try(PhysicalEvidence e=new PhysicalEvidence(c)){e.manualLog(session,marker);}
        catch(RuntimeException ex){evidenceOk=false;android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_MANUAL_STORAGE_ERROR");}
    }
    private void nativeLog(String marker){trace.add(marker);log("PHYSICAL_MANUAL_NATIVE "+marker);}
    void start(){
        if(active||!safe()){result.accept("DIBLOKIR");return;}
        try(PhysicalEvidence e=new PhysicalEvidence(c)){if(!e.manualBegin(session)){result.accept("DIBLOKIR");return;}}
        catch(RuntimeException ex){result.accept("BUKTI TIDAK TERSIMPAN");return;}
        android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_MANUAL_CONFIRMED");
        active=true;
        try{
            log("PHYSICAL_MANUAL_STARTED interactive=1 offline=1");
            if(!evidenceOk||!safe()){finish("PRECHECK",false);return;}
            if(!driver.focus(generation,why->finish(why,false))){finish("FOCUS_DENIED",false);return;}
            if(!active)return;
            if(!evidenceOk||!safe()){finish("POLICY_CHANGED",false);return;}
            driver.timeout(generation,()->finish("WATCHDOG",false));
            main.postDelayed(guard,250);
            if(!driver.tone(generation,()->{
                if(!active)return;
                if(!evidenceOk||!safe()){finish("POLICY_CHANGED",false);return;}
                try{if(!driver.speech(generation,(ok,why)->finish(why,ok)))finish("TTS_REJECTED",false);}
                catch(RuntimeException ex){finish("TTS_EXCEPTION",false);}
            }))finish("TONE_REJECTED",false);
        }catch(RuntimeException ex){finish("DRIVER_EXCEPTION",false);}
    }
    void stop(){if(active)finish("USER_OR_ACTIVITY_STOP",false);}
    private boolean has(String s){return trace.contains(generation+" "+s);}
    private void finish(String why,boolean callback){
        if(!active)return;active=false;main.removeCallbacks(guard);
        boolean safeEnd=safe(),released=true;
        try{driver.release(generation);}catch(RuntimeException ex){released=false;}
        boolean pass=evidenceOk&&safeEnd&&released&&callback&&"TTS_COMPLETE".equals(why)&&has("FOCUS_GRANTED")
            &&has("ANDROID_TONE_ACCEPTED")&&has("ANDROID_TONE_MEDIA_COMPLETED")&&has("ANDROID_TTS_ON_START")&&has("ANDROID_TTS_ON_DONE")&&has("ANDROID_RELEASED")
            &&trace.stream().anyMatch(x->x.startsWith(generation+" ANDROID_TTS_SELECTED locale=id")&&x.endsWith("network_required=0 not_installed=0"));
        log("PHYSICAL_MANUAL_TERMINAL reason="+why+" callbacks="+(pass?1:0)+" released="+(has("ANDROID_RELEASED")?1:0)+" witness=NOT_RECORDED");
        if(pass&&evidenceOk){log("PASS_PHYSICAL_MANUAL_OUTPUT");}
        if(!pass||!evidenceOk){log("PHYSICAL_MANUAL_NOT_PASS");}
        completed=true;
        result.accept(pass&&evidenceOk?"TEKNIS LULUS (suara fisik belum dicatat)":"GAGAL / DIHENTIKAN");
    }
}
