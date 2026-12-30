package id.min4.bellphysicalpilot;
import java.util.*;

public final class PlaybackLifecycleTest {
 static int count;
 static class Fake implements PlaybackLifecycle.Driver{
  boolean allow=true, grant=true, toneAccept=true, speechAccept=true, throwFocus=false, throwRelease=false;
  int focus, tones, speeches, releases;
  Map<Long,Runnable> lost=new HashMap<>(),toneDone=new HashMap<>(),timer=new HashMap<>();
  Map<Long,PlaybackLifecycle.SpeechCompletion> spoken=new HashMap<>();
  public boolean allowed(){return allow;}
  public boolean focus(long g,java.util.function.Consumer<String> l){focus++;lost.put(g,()->l.accept("FOCUS_LOST"));if(throwFocus)throw new IllegalStateException();return grant;}
  public boolean tone(long g,Runnable d){tones++;toneDone.put(g,d);return toneAccept;}
  public boolean speech(long g,PlaybackLifecycle.SpeechCompletion c){speeches++;spoken.put(g,c);return speechAccept;}
  public void timeout(long g,Runnable e){timer.put(g,e);}
  public void release(long g){releases++;if(throwRelease)throw new IllegalStateException();}
 }
 static class Env{
  Fake f=new Fake(); List<String> events=new ArrayList<>();
  PlaybackLifecycle x;
  Env(){this(PlaybackLifecycle.Mode.TONE_AND_TTS);}
  Env(PlaybackLifecycle.Mode mode){x=new PlaybackLifecycle(f,(g,a,r)->events.add(g+":"+a+":"+r),mode);}
  void cmd(PlaybackArbiter.Action a,long g){x.apply(new PlaybackArbiter.Outcome(a,"test",g,new PlaybackArbiter.Event("TEST-A","s","dummy",1,1000,PlaybackArbiter.Kind.SPECIAL_URGENT)));}
  void start(long g){cmd(PlaybackArbiter.Action.START,g);}
  void tone(long g){f.toneDone.get(g).run();}
  void tts(long g,boolean ok){f.spoken.get(g).finish(ok,"TTS_ERROR");}
 }
 static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError("actual="+a+" expected="+b);}
 static void pass(String s){count++;System.out.println("PASS "+s);}
 public static void main(String[] args){
  Env e=new Env();e.start(1);eq(e.f.focus,1);eq(e.f.tones,1);eq(e.f.speeches,0);e.tone(1);eq(e.f.speeches,1);e.tts(1,true);eq(e.events,List.of("1:true:TTS_COMPLETE"));eq(e.f.releases,1);eq(e.x.active(),null);pass("Focus, tone then actual callback-shaped speech completion; one release");
  e.tts(1,true);eq(e.events.size(),1);pass("Duplicate TTS callback ignored");
  e=new Env();e.start(1);e.tone(1);e.cmd(PlaybackArbiter.Action.SKIP,1);eq(e.x.active(),1L);eq(e.f.releases,0);pass("Suppressed routine does not touch urgent playback");
  e.cmd(PlaybackArbiter.Action.QUEUE,1);eq(e.f.tones,1);pass("Queued request cannot start a second player");
  e.cmd(PlaybackArbiter.Action.PREEMPT_START,2);eq(e.f.releases,1);e.tts(1,true);eq(e.events.size(),0);eq(e.x.active(),2L);pass("Urgent preemption releases old engine; stale TTS callback ignored");
  e.f.timer.get(1L).run();e.f.lost.get(1L).run();eq(e.x.active(),2L);pass("Stale watchdog and focus loss cannot cancel current generation");
  e.tone(2);e.tts(2,true);eq(e.events,List.of("2:true:TTS_COMPLETE"));pass("New generation finishes independently");
  e=new Env();e.start(1);e.start(1);eq(e.f.tones,1);pass("Duplicate START command ignored");
  e.cmd(PlaybackArbiter.Action.STOP,2);e.tone(1);eq(e.f.speeches,0);eq(e.x.active(),null);e.start(1);eq(e.f.tones,1);pass("Logout STOP retires current generation and ignores old START");
  e=new Env();e.f.allow=false;e.start(1);eq(e.f.focus,0);eq(e.f.tones,0);eq(e.events,List.of("1:false:SILENT_POLICY"));pass("Mute before focus prohibits any playable command");
  e=new Env();e.f.grant=false;e.start(1);eq(e.f.tones,0);eq(e.events,List.of("1:false:FOCUS_DENIED"));pass("Focus denial fails closed");
  e=new Env();e.start(1);e.f.lost.get(1L).run();eq(e.events,List.of("1:false:FOCUS_LOST"));e.tone(1);eq(e.f.speeches,0);pass("Focus loss releases audio and discards old callback");
  e=new Env();e.start(1);e.f.allow=false;e.tone(1);eq(e.events,List.of("1:false:POLICY_CHANGED"));eq(e.f.speeches,0);pass("Policy rechecked before speech; silent change blocks TTS");
  e=new Env();e.f.toneAccept=false;e.start(1);eq(e.events,List.of("1:false:TONE_REJECTED"));eq(e.x.active(),null);pass("Tone failure not replayed");
  e=new Env();e.start(1);e.f.speechAccept=false;e.tone(1);eq(e.events,List.of("1:false:TTS_REJECTED"));pass("TTS rejection clears playback");
  e=new Env();e.start(1);e.tone(1);e.tts(1,false);eq(e.events,List.of("1:false:TTS_ERROR"));pass("TTS error clears playback without queue advancement");
  e=new Env();e.start(1);e.f.timer.get(1L).run();eq(e.events,List.of("1:false:WATCHDOG"));eq(e.x.active(),null);pass("Watchdog releases stalled driver");
  e=new Env();e.f.throwFocus=true;e.start(1);eq(e.events,List.of("1:false:DRIVER_EXCEPTION"));pass("Driver exception fails closed");
  e=new Env();e.start(1);e.tone(1);e.f.throwRelease=true;e.tts(1,true);eq(e.events,List.of("1:false:RELEASE_FAILED"));pass("Release failure blocks next playback");
  e=new Env(PlaybackLifecycle.Mode.TONE_ONLY_TEST);e.start(1);e.tone(1);eq(e.f.speeches,0);eq(e.events,List.of("1:true:TONE_TIMER_COMPLETE"));eq(e.f.releases,1);pass("Explicit isolated tone-only mode finishes without touching speech API");
  e=new Env(PlaybackLifecycle.Mode.TONE_ONLY_TEST);e.start(1);e.f.allow=false;e.tone(1);eq(e.events,List.of("1:false:POLICY_CHANGED"));eq(e.f.speeches,0);pass("Tone-only mode still rechecks personal/device mute before completion");
  e=new Env(PlaybackLifecycle.Mode.TONE_ONLY_TEST);e.start(1);e.cmd(PlaybackArbiter.Action.PREEMPT_START,2);e.tone(1);eq(e.events.size(),0);e.tone(2);eq(e.events,List.of("2:true:TONE_TIMER_COMPLETE"));pass("Tone-only stale callback cannot finish urgent replacement");
  System.out.println("TOTAL "+count+" lifecycle checks PASS (fake driver, no Android audio/TTS).");
 }
}
