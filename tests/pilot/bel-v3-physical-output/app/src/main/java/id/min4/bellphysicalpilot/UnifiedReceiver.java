package id.min4.bellphysicalpilot;
import android.content.*;
/** Actual private AlarmManager receiver. Routes exclusively to the test audio hub. */
public final class UnifiedReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        UnifiedGate.Ticket t=UnifiedScheduler.ticket(i);
        if(t!=null)AndroidAudioHub.routine(c,t);
    }
}
