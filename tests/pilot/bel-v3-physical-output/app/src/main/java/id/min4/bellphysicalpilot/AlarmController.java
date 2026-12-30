package id.min4.bellphysicalpilot;
import java.util.List;

/** Native orchestration: stage target alarms, then atomically switch gate owner.
 * All production-like side effects are behind the Platform interface. TEST ONLY. */
public final class AlarmController {
    public interface Platform {
        UnifiedGate.Time now();
        boolean exactAllowed();
        void recordStage(List<UnifiedGate.Ticket> tickets);
        void arm(UnifiedGate.Ticket ticket);
        void cancelEpoch(long epoch);
        void cancelExcept(long epoch);
        void cancelAll();
    }
    private final UnifiedGate gate;
    private final Platform platform;
    public AlarmController(UnifiedGate gate,Platform platform){this.gate=gate;this.platform=platform;}
    public synchronized String activate(UnifiedGate.Engine target){
        UnifiedGate.Plan p=gate.prepare(target,platform.now(),platform.exactAllowed());
        if(!p.ready())return p.result;
        try{
            platform.recordStage(p.tickets); // durable PendingIntent identity before OS registration
            for(UnifiedGate.Ticket x:p.tickets)platform.arm(x);
        }catch(RuntimeException armFailure){
            return abandon(p,"ARM_FAILED");
        }
        final String status;
        try{
            status=gate.commit(p,platform.now(),platform.exactAllowed());
        }catch(RuntimeException uncertain){
            // Readback before touching either alarm set. If DB is unavailable, leave both:
            // the receiver gate suppresses stale callbacks and fails closed on storage errors.
            try{
                UnifiedGate.View v=gate.view();
                if(v.epoch==p.epoch&&v.owner==p.target)return cleanupOld(p.epoch);
                return abandon(p,"COMMIT_FAILED");
            }catch(RuntimeException unreadable){return "COMMIT_UNKNOWN_NO_CANCEL";}
        }
        if(!"COMMITTED".equals(status))return abandon(p,status);
        return cleanupOld(p.epoch);
    }
    private String abandon(UnifiedGate.Plan p,String reason){
        boolean clean=true;
        try{gate.abort(p);}catch(RuntimeException e){clean=false;}
        try{platform.cancelEpoch(p.epoch);}catch(RuntimeException e){clean=false;}
        return clean?reason:reason+"_CLEANUP_PENDING";
    }
    private String cleanupOld(long epoch){
        try{platform.cancelExcept(epoch);return "COMMITTED";}
        catch(RuntimeException e){return "COMMITTED_STALE_CLEANUP_PENDING";}
    }
    public synchronized String logout(){
        gate.logout(); // revoke durable state first, then cancel
        try{platform.cancelAll();return "LOGOUT";}
        catch(RuntimeException e){return "LOGOUT_CLEANUP_PENDING";}
    }
}
