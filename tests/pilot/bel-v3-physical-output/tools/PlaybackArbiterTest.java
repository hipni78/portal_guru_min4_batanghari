package id.min4.bellphysicalpilot;
import java.util.*;
public final class PlaybackArbiterTest {
 static final long T=1000000,END=T+600000;static final String ACCOUNT="TEST-GR-A",SESSION="dummy";static int count;
 static PlaybackArbiter fresh(){PlaybackArbiter p=new PlaybackArbiter();p.bind(ACCOUNT,SESSION,END,T);return p;}
 static PlaybackArbiter.Event e(String id,PlaybackArbiter.Kind k,long at){long max=k==PlaybackArbiter.Kind.ROUTINE||k==PlaybackArbiter.Kind.TEST?10000:300000;return new PlaybackArbiter.Event(ACCOUNT,SESSION,id,at,at+max,k);}
 static PlaybackArbiter.Outcome offer(PlaybackArbiter p,String id,PlaybackArbiter.Kind k,long at){return p.offer(e(id,k,at),at,true,true);}
 static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError("actual="+a+" expected="+b);}
 static void yes(boolean b){if(!b)throw new AssertionError();}
 static void ok(String n){count++;System.out.println("PASS "+n);}
 public static void main(String[] args){
  var p=fresh();var routine=PlaybackArbiter.Kind.ROUTINE;var urgent=PlaybackArbiter.Kind.SPECIAL_URGENT;var ordinary=PlaybackArbiter.Kind.SPECIAL_NORMAL;var test=PlaybackArbiter.Kind.TEST;
  eq(p.offer(e("a",routine,T),T,false,true).reason,"NO_DURABLE_CLAIM");ok("Unauthenticated or unclaimed event cannot enter audio");
  eq(p.offer(e("early",routine,T+100),T,true,true).reason,"STALE_OR_WRONG_SESSION");eq(p.offer(e("late",routine,T),T+10001,true,true).reason,"STALE_OR_WRONG_SESSION");ok("Early and stale routine rejected");
  eq(p.offer(e("silence",test,T),T,true,false).reason,"SILENT_POLICY");eq(p.offer(e("silence",test,T),T,true,true).reason,"DUPLICATE");ok("Silent preference consumes event; no resound on toggle");
  var r=offer(p,"legacy-id",routine,T+1);eq(r.action,PlaybackArbiter.Action.START);eq(offer(p,"v3-different-id",routine,T+1).reason,"DUPLICATE");ok("Canonical routine time deduplicates distinct legacy/V3 identifiers locally");
  var a=offer(p,"urgent1",urgent,T+2);eq(a.action,PlaybackArbiter.Action.PREEMPT_START);eq(p.activeKind(),urgent);ok("Urgent special can take over routine without overlap");
  eq(p.complete(r.generation,T+3,true).action,PlaybackArbiter.Action.IGNORE_STALE);eq(p.activeKind(),urgent);ok("Old TTS completion does not stop urgent replacement");
  eq(offer(p,"routine2",routine,T+3).reason,"URGENT_PROTECTED");eq(p.activeKind(),urgent);ok("Routine cannot interrupt urgent announcement");
  eq(offer(p,"ordinary1",ordinary,T+4).reason,"URGENT_PROTECTED");eq(p.activeKind(),urgent);ok("Ordinary special cannot interrupt urgent announcement");
  eq(offer(p,"manual",test,T+5).reason,"LIVE_AUDIO_PROTECTED");ok("Manual test cannot interrupt live audio");
  eq(offer(p,"urgent2",urgent,T+6).action,PlaybackArbiter.Action.QUEUE);eq(offer(p,"urgent2",urgent,T+6).reason,"DUPLICATE");ok("Distinct urgent queued once; repeated FCM ID suppressed");
  eq(offer(p,"urgent3",urgent,T+7).action,PlaybackArbiter.Action.QUEUE);eq(offer(p,"urgent4",urgent,T+8).action,PlaybackArbiter.Action.QUEUE);eq(offer(p,"urgent5",urgent,T+9).reason,"URGENT_QUEUE_FULL_NOTIFY_ONLY");eq(p.queueSize(),3);ok("Urgent queue bounded, overflow is explicit notification-only outcome");
  var reply=p.complete(a.generation,T+10,true);eq(reply.action,PlaybackArbiter.Action.START);eq(reply.next.id,"urgent2");eq(p.queueSize(),2);ok("Queued urgent begins only after active urgent completes");
  eq(p.complete(a.generation,T+11,true).action,PlaybackArbiter.Action.IGNORE_STALE);eq(p.activeKind(),urgent);ok("Stale callback cannot advance queue a second time");
  eq(p.complete(reply.generation,T+12,false).reason,"POLICY_CHANGED");eq(p.queueSize(),0);eq(p.activeKind(),null);ok("Changed silence policy suppresses queued audio");
  var p2=fresh();var u=offer(p2,"first",urgent,T);eq(offer(p2,"expires",urgent,T+1).action,PlaybackArbiter.Action.QUEUE);eq(p2.complete(u.generation,T+300002,true).action,PlaybackArbiter.Action.IDLE);ok("Expired second urgent not replayed");
  var p3=fresh();var x=offer(p3,"special",ordinary,T);eq(offer(p3,"regular",routine,T+1).reason,"SPECIAL_PROTECTED");eq(p3.activeKind(),ordinary);ok("Routine does not interrupt ordinary special playback already in progress");
  var y=offer(p3,"urgent",urgent,T+2);eq(y.action,PlaybackArbiter.Action.PREEMPT_START);eq(p3.complete(x.generation,T+3,true).action,PlaybackArbiter.Action.IGNORE_STALE);ok("Urgent replaces ordinary; old completion harmless");
  var z=offer(p3,"second",urgent,T+3);eq(z.action,PlaybackArbiter.Action.QUEUE);eq(p3.revoke().action,PlaybackArbiter.Action.STOP);eq(p3.queueSize(),0);eq(p3.complete(y.generation,T+4,true).action,PlaybackArbiter.Action.IGNORE_STALE);ok("Logout clears queue, invalidates generation and requests stop");
  eq(offer(p3,"after",urgent,T+4).reason,"STALE_OR_WRONG_SESSION");ok("Former session cannot play after logout");
  var p4=fresh();var q=offer(p4,"test",test,T);eq(q.action,PlaybackArbiter.Action.START);eq(offer(p4,"live",routine,T+1).action,PlaybackArbiter.Action.PREEMPT_START);ok("Live routine may replace manual test");
  var p5=fresh();var s=offer(p5,"old",routine,T);var t=offer(p5,"new",routine,T+1000);eq(t.action,PlaybackArbiter.Action.PREEMPT_START);eq(p5.complete(s.generation,T+1001,true).action,PlaybackArbiter.Action.IGNORE_STALE);ok("Distinct current routine replaces previous routine, no simultaneous playback");
  var p6=fresh();var foreign=new PlaybackArbiter.Event("TEST-GR-B",SESSION,"alien",T,T+10000,routine);eq(p6.offer(foreign,T,true,true).reason,"STALE_OR_WRONG_SESSION");ok("Another account cannot authorize local audio");
  System.out.println("TOTAL "+count+" proposed audio arbitration checks PASS (pure Java, no audio, no Android/FCM)");
 }
}
