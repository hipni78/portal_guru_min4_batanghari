package id.min4.bellphysicalpilot;
import java.util.*;

/** TEST ONLY: proposed policy for the sole audio service; no playback or portal APIs.
 * The caller MUST already have obtained a durable authenticated event claim.
 * These booleans simulate trusted native policy and are never a WebView API. */
public final class PlaybackArbiter {
    public enum Kind {TEST, ROUTINE, SPECIAL_NORMAL, SPECIAL_URGENT}
    public enum Action {START, PREEMPT_START, QUEUE, SKIP, STOP, IDLE, IGNORE_STALE}
    public static final class Event {
        final String account,session,id;final long due,deadline;final Kind kind;
        Event(String account,String session,String id,long due,long deadline,Kind kind){
            this.account=account;this.session=session;this.id=id;this.due=due;this.deadline=deadline;this.kind=kind;
        }
        String key(){return account+"|"+(kind==Kind.ROUTINE?"routine|"+due:kind==Kind.TEST?"test|"+id:"special|"+id);}
    }
    public static final class Outcome {
        public final Action action;public final String reason;public final long generation;public final Event next;
        Outcome(Action a,String r,long g,Event e){action=a;reason=r;generation=g;next=e;}
    }
    private static final int URGENT_QUEUE_CAP=3,SEEN_CAP=4096;
    private String account="",session="";private long expires=0,generation=0;
    private Event active;
    private final Deque<Event> queued=new ArrayDeque<>();
    private final Set<String> seen=new HashSet<>();
    private boolean enabled=false;
    // Proposed pilot opt-in: caller must explicitly select this policy, not production default.
    public synchronized Outcome bind(String a,String s,long expiry,long now){
        if(a==null||!a.matches("TEST-[A-Za-z0-9_-]+")||s==null||s.isEmpty()||expiry<=now)throw new IllegalArgumentException("dummy binding");
        boolean stop=active!=null;active=null;queued.clear();generation=Math.incrementExact(generation);account=a;session=s;expires=expiry;enabled=true;
        return result(stop?Action.STOP:Action.IDLE,"SESSION_BOUND",null);
    }
    private Outcome result(Action a,String r,Event e){return new Outcome(a,r,generation,e);}
    private boolean live(long now){return enabled&&now<expires&&!session.isEmpty();}
    private boolean valid(Event e,long now){
        if(e==null||e.kind==null||e.id==null||e.id.isEmpty()||!account.equals(e.account)||!session.equals(e.session)||!live(now)||now<e.due||now>e.deadline||e.deadline<e.due)return false;
        long limit=e.kind==Kind.ROUTINE||e.kind==Kind.TEST?10000:300000;
        return e.deadline-e.due<=limit && e.deadline<expires;
    }
    private Outcome start(Event e,Action a,String why){active=e;generation=Math.incrementExact(generation);return result(a,why,e);}
    public synchronized Outcome offer(Event e,long now,boolean durableClaim,boolean deviceAndPersonalAudioAllowed){
        if(!durableClaim)return result(Action.SKIP,"NO_DURABLE_CLAIM",null);
        if(!valid(e,now))return result(Action.SKIP,"STALE_OR_WRONG_SESSION",null);
        if(seen.contains(e.key()))return result(Action.SKIP,"DUPLICATE",null);
        if(seen.size()>=SEEN_CAP)return result(Action.SKIP,"LOCAL_LEDGER_FULL",null);
        seen.add(e.key()); // local defence in depth only; upstream durable claim is authoritative.
        if(!deviceAndPersonalAudioAllowed)return result(Action.SKIP,"SILENT_POLICY",null);
        if(active==null)return start(e,Action.START,"PLAY");
        if(e.kind==Kind.TEST)return result(Action.SKIP,"LIVE_AUDIO_PROTECTED",null);
        if(active.kind==Kind.SPECIAL_URGENT){
            if(e.kind!=Kind.SPECIAL_URGENT)return result(Action.SKIP,"URGENT_PROTECTED",null);
            queued.removeIf(x->!valid(x,now));
            if(queued.size()>=URGENT_QUEUE_CAP)return result(Action.SKIP,"URGENT_QUEUE_FULL_NOTIFY_ONLY",null);
            queued.addLast(e);return result(Action.QUEUE,"URGENT_WAIT",null);
        }
        if(e.kind==Kind.SPECIAL_URGENT)return start(e,Action.PREEMPT_START,"URGENT_PRIORITY");
        if(active.kind==Kind.SPECIAL_NORMAL)return result(Action.SKIP,"SPECIAL_PROTECTED",null);
        if(e.kind==Kind.SPECIAL_NORMAL)return start(e,Action.PREEMPT_START,"SPECIAL_PRIORITY");
        // Distinct current routine may replace older routine/test; never overlap.
        return start(e,Action.PREEMPT_START,"CURRENT_ROUTINE");
    }
    // Actual audio service must compare generation before handling a delayed TTS callback.
    public synchronized Outcome complete(long callbackGen,long now,boolean audioAllowed){
        if(active==null||callbackGen!=generation)return result(Action.IGNORE_STALE,"STALE_CALLBACK",null);
        active=null;
        if(!live(now)||!audioAllowed){queued.clear();return result(Action.IDLE,"POLICY_CHANGED",null);}
        while(!queued.isEmpty()){
            Event e=queued.removeFirst();
            if(valid(e,now))return start(e,Action.START,"QUEUED_URGENT");
        }
        return result(Action.IDLE,"COMPLETE",null);
    }
    /** Same verified session renewal; no playback restart. Called only by trusted hub. */
    synchronized boolean refresh(String a,String s,long expiry,long now){
        if(!live(now)||!account.equals(a)||!session.equals(s)||expiry<=now)return false;
        expires=expiry;return true;
    }
    synchronized long activeGeneration(){return generation;}
    public synchronized Outcome revoke(){
        boolean stop=active!=null;active=null;queued.clear();account="";session="";expires=0;enabled=false;generation=Math.incrementExact(generation);
        return result(stop?Action.STOP:Action.IDLE,"REVOKED",null);
    }
    public synchronized int queueSize(){return queued.size();}
    public synchronized Kind activeKind(){return active==null?null:active.kind;}
}
