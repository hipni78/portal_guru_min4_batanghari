package id.min4.bellphysicalpilot;

import java.util.Objects;
import java.util.function.Consumer;

/** Single main-thread, fail-closed audio lifecycle. No I/O here: platform supplies real or fake driver.
 * Only consumes trusted arbiter commands after durable authorization. */
final class PlaybackLifecycle implements AudioHub.Sink {
    interface Driver {
        boolean allowed();
        boolean focus(long generation, Consumer<String> lost);
        boolean tone(long generation, Runnable done);
        boolean speech(long generation, SpeechCompletion completion);
        void timeout(long generation, Runnable expired);
        void release(long generation);
    }
    interface SpeechCompletion { void finish(boolean success, String detail); }
    interface Completion {void done(long generation, boolean nextAllowed, String reason);}
    private enum Phase { FOCUS, TONE, SPEECH }
    enum Mode { TONE_AND_TTS, TONE_ONLY_TEST }
    private final Mode mode;
    private final Driver driver;
    private final Completion callback;
    private long newest=-1;
    private Long active;
    private Phase phase;
    PlaybackLifecycle(Driver driver,Completion callback){this(driver,callback,Mode.TONE_AND_TTS);}
    PlaybackLifecycle(Driver driver,Completion callback,Mode mode){this.driver=Objects.requireNonNull(driver);this.callback=Objects.requireNonNull(callback);this.mode=Objects.requireNonNull(mode);}
    Long active(){return active;}
    private boolean current(long generation){return active!=null&&active==generation;}
    private boolean allowed(){try{return driver.allowed();}catch(RuntimeException e){return false;}}
    private void stop(){
        Long old=active;active=null;phase=null;
        if(old!=null)driver.release(old);
    }
    private void end(long generation,boolean success,String why){
        if(!current(generation))return;
        boolean nextAllowed=success&&allowed();
        try{stop();}catch(RuntimeException e){nextAllowed=false;why="RELEASE_FAILED";}
        callback.done(generation,nextAllowed,why);
    }
    private void speech(long generation){
        if(!current(generation)||phase!=Phase.TONE)return;
        if(!allowed()){end(generation,false,"POLICY_CHANGED");return;}
        if(mode==Mode.TONE_ONLY_TEST){end(generation,true,"TONE_TIMER_COMPLETE");return;}
        phase=Phase.SPEECH;
        try{if(!driver.speech(generation,(ok,detail)->{
            if(current(generation)&&phase==Phase.SPEECH)end(generation,ok,ok?"TTS_COMPLETE":detail);
        }))end(generation,false,"TTS_REJECTED");}
        catch(RuntimeException e){end(generation,false,"TTS_EXCEPTION");}
    }
    @Override public void apply(PlaybackArbiter.Outcome o){
        if(o==null||o.generation<newest)return;
        switch(o.action){
            case START:case PREEMPT_START:
                if(o.next==null||o.generation<=newest)return;
                newest=o.generation;
                try{stop();}catch(RuntimeException e){callback.done(o.generation,false,"RELEASE_FAILED");return;}
                active=o.generation;phase=Phase.FOCUS;long generation=o.generation;
                try{
                    if(!allowed()){end(generation,false,"SILENT_POLICY");return;}
                    if(!driver.focus(generation,reason->end(generation,false,reason))){end(generation,false,"FOCUS_DENIED");return;}
                    if(!current(generation))return;
                    driver.timeout(generation,()->end(generation,false,"WATCHDOG"));
                    if(!current(generation))return;
                    phase=Phase.TONE;
                    if(!driver.tone(generation,()->speech(generation)))end(generation,false,"TONE_REJECTED");
                }catch(RuntimeException e){end(generation,false,"DRIVER_EXCEPTION");}
                break;
            case STOP:case IDLE:
                newest=Math.max(newest,o.generation);
                try{stop();}catch(RuntimeException ignored){}
                break;
            case QUEUE:case SKIP:case IGNORE_STALE:break;
        }
    }
}
