package id.min4.bellphysicalpilot;
import android.content.*;
import android.os.SystemClock;

/** Only private PendingIntent from a user-armed, single-run local lease reaches this receiver. */
public final class PhysicalAlarmReceiver extends BroadcastReceiver {
    static final String ACCOUNT="TEST-PHYSICAL-ACCOUNT",DEVICE="TEST-PHYSICAL-DEVICE",LEDGER="physical-once-ledger";
    static UnifiedScheduler.AndroidPlatform platform(Context c){return new UnifiedScheduler.AndroidPlatform(c,PhysicalAlarmReceiver.class,LEDGER);}
    static boolean valid(UnifiedGate.Ticket t){return t!=null&&t.engine==UnifiedGate.Engine.V3&&ACCOUNT.equals(t.account)&&t.session.startsWith("physical-");}
    @Override public void onReceive(Context c,Intent i){
        UnifiedGate.Ticket t=UnifiedScheduler.ticket(i);if(!valid(t))return;
        String observed="PHYSICAL_ALARM_RECEIVED pid="+android.os.Process.myPid()+" late_ms="+(SystemClock.elapsedRealtime()-t.elapsedAt)+" "+PhysicalConditions.states(c);
        if(!PhysicalEvidence.move(c,t.session,PhysicalEvidence.DELIVERED,observed,PhysicalEvidence.ARMED))return; // stale/duplicate/cancelled
        if(!PhysicalConditions.screenOff(c)||!PhysicalConditions.offline(c)){
            PhysicalEvidence.move(c,t.session,PhysicalEvidence.FAILED,"PHYSICAL_BLOCKED screen_or_network "+PhysicalConditions.states(c),PhysicalEvidence.DELIVERED);return;
        }
        try{if(PhysicalEvidence.state(c,t.session,PhysicalEvidence.DELIVERED))c.startForegroundService(new Intent(i).setClass(c,PhysicalPlaybackService.class));}
        catch(RuntimeException e){PhysicalEvidence.move(c,t.session,PhysicalEvidence.FAILED,"PHYSICAL_FGS_BLOCKED "+e.getClass().getSimpleName(),PhysicalEvidence.DELIVERED);}
    }
}
