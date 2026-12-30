package id.min4.bellphysicalpilot;
import java.util.Objects;

/** One process-local test-only arbiter for routine and signed FCM-like receipts.
 * The durable gate claims first; the injected isolated sink controls playback. */
public final class AudioHub {
    public interface Sink { void apply(PlaybackArbiter.Outcome out); }
    public static final class Result {
        public final String claim,verdict;
        public final PlaybackArbiter.Action action;
        public final long generation;
        Result(String c,PlaybackArbiter.Outcome o){claim=c;verdict=o==null?"NO_AUDIO_ACTION":o.reason;action=o==null?PlaybackArbiter.Action.SKIP:o.action;generation=o==null?-1:o.generation;}
    }
    private final PlaybackArbiter arbiter=new PlaybackArbiter();
    private final Sink sink;
    public AudioHub(Sink s){sink=Objects.requireNonNull(s);}
    private PlaybackArbiter.Outcome apply(PlaybackArbiter.Outcome o){sink.apply(o);return o;}
    private boolean scope(UnifiedGate gate,UnifiedGate.Time t){
        UnifiedGate.Scope scope=gate.scope(t);
        if(scope==null){apply(arbiter.revoke());return false;}
        if(!arbiter.refresh(scope.account,scope.session,scope.expires,t.wall))apply(arbiter.bind(scope.account,scope.session,scope.expires,t.wall));
        return true;
    }
    public synchronized Result routine(UnifiedGate gate,UnifiedGate.Ticket x,UnifiedGate.Time t,boolean audioAllowed){
        UnifiedGate.Decision d=gate.claim(x,t,false,false); // claim only; output is owned by the injected sink
        if(!scope(gate,t)||!d.eligible)return new Result(d.reason,null);
        UnifiedGate.Scope s=gate.scope(t);
        if(s==null||!s.account.equals(x.account)||!s.session.equals(x.session)){apply(arbiter.revoke());return new Result("CLAIMED_SCOPE_CHANGED",null);}
        PlaybackArbiter.Event e=new PlaybackArbiter.Event(x.account,x.session,"routine-"+x.at,x.at,Math.min(x.at+Lease.MAX_LATE,s.expires-1),PlaybackArbiter.Kind.ROUTINE);
        return new Result(d.reason,apply(arbiter.offer(e,t.wall,true,audioAllowed)));
    }
    public synchronized Result special(UnifiedGate gate,String payload,String signature,UnifiedGate.Time t,boolean audioAllowed){
        UnifiedGate.SpecialPermit d=gate.claimSpecial(payload,signature,t);
        if(!scope(gate,t)||d.event==null)return new Result(d.reason,null);
        return new Result(d.reason,apply(arbiter.offer(d.event,t.wall,true,audioAllowed)));
    }
    public synchronized PlaybackArbiter.Outcome complete(UnifiedGate gate,long generation,UnifiedGate.Time t,boolean audioAllowed){
        if(!scope(gate,t))return apply(arbiter.revoke());
        return apply(arbiter.complete(generation,t.wall,audioAllowed));
    }
    public synchronized PlaybackArbiter.Outcome revoke(){return apply(arbiter.revoke());}
    public synchronized PlaybackArbiter.Kind activeKind(){return arbiter.activeKind();}
    public synchronized long generation(){return arbiter.activeGeneration();}
    public synchronized int queued(){return arbiter.queueSize();}
}
