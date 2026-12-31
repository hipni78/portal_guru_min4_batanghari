package id.min4.bellphysicalpilot;
import android.content.*;
import android.os.SystemClock;

/** Only private PendingIntent from a user-armed, single-run local lease reaches this receiver. */
public final class PhysicalAlarmReceiver extends BroadcastReceiver {
    static final String ACCOUNT="TEST-PHYSICAL-ACCOUNT",DEVICE="TEST-PHYSICAL-DEVICE",LEDGER="physical-once-ledger";
    static UnifiedScheduler.AndroidPlatform platform(Context c){return new UnifiedScheduler.AndroidPlatform(c,PhysicalAlarmReceiver.class,LEDGER);}
    static boolean valid(UnifiedGate.Ticket t){return t!=null&&t.engine==UnifiedGate.Engine.V3&&ACCOUNT.equals(t.account)&&PhysicalTestPolicy.validSession(t.session);}
    @Override public void onReceive(Context c,Intent i){
        // Record the system invocation BEFORE ticket parsing/DB transition. No raw ticket or account is exposed.
        PhysicalEvidence.receiverTrace(c,"PHYSICAL_RECEIVER_ENTRY pid="+android.os.Process.myPid()+" api="+android.os.Build.VERSION.SDK_INT+" elapsed="+SystemClock.elapsedRealtime()+" action_v3="+(i!=null&&UnifiedScheduler.V3_ACTION.equals(i.getAction())?1:0));
        UnifiedGate.Ticket t;
        try{t=UnifiedScheduler.ticket(i);}catch(RuntimeException ex){PhysicalEvidence.receiverTrace(c,"PHYSICAL_RECEIVER_REJECTED reason=TICKET_PARSE_ERROR");return;}
        if(!valid(t)){PhysicalEvidence.receiverTrace(c,"PHYSICAL_RECEIVER_REJECTED reason=TICKET_INVALID");return;}
        String observed="PHYSICAL_ALARM_RECEIVED pid="+android.os.Process.myPid()+" late_ms="+(SystemClock.elapsedRealtime()-t.elapsedAt)+" "+PhysicalConditions.states(c);
        try{
            if(!PhysicalEvidence.move(c,t.session,PhysicalEvidence.DELIVERED,observed,PhysicalEvidence.ARMED)){PhysicalEvidence.receiverTrace(c,"PHYSICAL_RECEIVER_REJECTED reason=NOT_ARMED_OR_STALE");return;}
        }catch(RuntimeException ex){PhysicalEvidence.receiverTrace(c,"PHYSICAL_RECEIVER_REJECTED reason=STORAGE_TRANSITION_ERROR");return;}
        if(!PhysicalTestPolicy.withinDeliveryWindow(t.elapsedAt,SystemClock.elapsedRealtime(),t.at,System.currentTimeMillis())){
            PhysicalEvidence.move(c,t.session,PhysicalEvidence.FAILED,"PHYSICAL_BLOCKED delivery_outside_window",PhysicalEvidence.DELIVERED);return;
        }
        if(!PhysicalConditions.screenOff(c)||!PhysicalConditions.offline(c)){
            PhysicalEvidence.move(c,t.session,PhysicalEvidence.FAILED,"PHYSICAL_BLOCKED screen_or_network "+PhysicalConditions.states(c),PhysicalEvidence.DELIVERED);return;
        }
        try{if(PhysicalEvidence.state(c,t.session,PhysicalEvidence.DELIVERED)){
            // Timestamp immediately before invoking the FGS request, not before a DB write.
            long request=SystemClock.elapsedRealtime();
            c.startForegroundService(new Intent(i).setClass(c,PhysicalPlaybackService.class).putExtra("physical_fgs_request_elapsed",request));
            PhysicalEvidence.log(c,t.session,"PHYSICAL_TIMING_RECEIVER due_elapsed="+t.elapsedAt+" request_elapsed="+request+" due_to_request_ms="+PhysicalTestPolicy.elapsedDelay(t.elapsedAt,request));
        }}
        catch(RuntimeException e){PhysicalEvidence.move(c,t.session,PhysicalEvidence.FAILED,"PHYSICAL_FGS_BLOCKED "+e.getClass().getSimpleName(),PhysicalEvidence.DELIVERED);}
    }
}
