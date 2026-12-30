package id.min4.belloutputpilot;
import android.content.*;
/** Instrumentation-only mock of incoming special-message data. No Firebase connection. */
public final class MockSpecialReceiver extends BroadcastReceiver {
    static final String ACTION="id.min4.belloutputpilot.DUMMY_SPECIAL";
    @Override public void onReceive(Context c,Intent i){
        if(i==null||!ACTION.equals(i.getAction()))return;
        String payload=i.getStringExtra("payload"),sig=i.getStringExtra("signature"),label=i.getStringExtra("label");
        if(payload==null||sig==null||label==null||!label.matches("[A-Za-z0-9_-]{1,64}"))return;
        android.util.Log.i("MIN4OutputPilot","DUMMY_RECEIVER_ENTER label="+label+" ordered="+isOrderedBroadcast());
        AndroidAudioHub.special(c,payload,sig,label);
        if(isOrderedBroadcast())setResultCode(android.app.Activity.RESULT_OK);
        android.util.Log.i("MIN4OutputPilot","DUMMY_RECEIVER_RETURN label="+label);
    }
}
