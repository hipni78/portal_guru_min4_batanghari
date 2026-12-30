package id.min4.bellgatepilot;
import android.content.*;
import android.util.Log;

/** Single non-exported native receiver for both dry-run alarm namespaces.
 * The only output is test evidence; NO audio, vibration, TTS or notification. */
public final class UnifiedReceiver extends BroadcastReceiver {
    static final String RESULT="unified-test-receipts";
    @Override public void onReceive(Context c,Intent i){
        UnifiedGate.Ticket t=UnifiedScheduler.ticket(i);
        if(t==null)return;
        try(SqliteStore db=new SqliteStore(c)){
            UnifiedGate.Decision d=new UnifiedGate(db).claim(t,UnifiedScheduler.now(c),false,false);
            String k=t.engine.name()+"-"+t.epoch+"-"+t.at+"-";
            SharedPreferences p=c.getSharedPreferences(RESULT,Context.MODE_PRIVATE);
            boolean saved=p.edit().putString(k+"last",d.reason)
                .putInt(k+"receipts",p.getInt(k+"receipts",0)+1)
                .putInt(k+"allowed",p.getInt(k+"allowed",0)+(d.eligible?1:0)).commit();
            if(!saved)throw new IllegalStateException("Evidence write failed");
            Log.i("MIN4UnifiedTest","engine="+t.engine+" epoch="+t.epoch+" at="+t.at+" decision="+d.reason+" eligible="+d.eligible);
        }catch(Exception e){Log.e("MIN4UnifiedTest","Dry-run storage error; no side effects",e);}
    }
}
