package id.min4.bellphysicalpilot;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.*;

/** Android adapter for the tested two-phase native controller. Isolated dry-run app. */
public final class UnifiedScheduler {
    static final String LEGACY_ACTION="id.min4.bellphysicalpilot.LEGACY_DRY_RUN";
    static final String V3_ACTION="id.min4.bellphysicalpilot.V3_DRY_RUN";
    static final String PREF="audio-test-alarm-ledger";
    private UnifiedScheduler(){}
    public static UnifiedGate.Time now(Context c){
        long boot=-1;
        try{boot=Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT);}
        catch(Exception ignored){}
        return new UnifiedGate.Time(System.currentTimeMillis(),SystemClock.elapsedRealtime(),boot);
    }
    static String action(UnifiedGate.Engine e){return e==UnifiedGate.Engine.LEGACY?LEGACY_ACTION:V3_ACTION;}
    static String key(UnifiedGate.Ticket x){return x.engine.name()+"|"+x.epoch+"|"+x.digest+"|"+x.at;}
    private static Intent base(Context c,Class<? extends BroadcastReceiver> receiver,UnifiedGate.Engine engine,long epoch,String digest,long at){
        return new Intent(c,receiver).setAction(action(engine))
            .setData(Uri.parse("min4gatetest://alarm/"+engine.name()+"/"+epoch+"/"+digest+"/"+at));
    }
    static Intent intent(Context c,UnifiedGate.Ticket x){return intent(c,x,UnifiedReceiver.class);}
    static Intent intent(Context c,UnifiedGate.Ticket x,Class<? extends BroadcastReceiver> receiver){
        return base(c,receiver,x.engine,x.epoch,x.digest,x.at).putExtra("epoch",x.epoch).putExtra("digest",x.digest)
            .putExtra("at",x.at).putExtra("elapsedAt",x.elapsedAt).putExtra("account",x.account).putExtra("session",x.session);
    }
    static UnifiedGate.Ticket ticket(Intent i){
        if(i==null)return null;
        UnifiedGate.Engine engine;
        if(LEGACY_ACTION.equals(i.getAction()))engine=UnifiedGate.Engine.LEGACY;
        else if(V3_ACTION.equals(i.getAction()))engine=UnifiedGate.Engine.V3;
        else return null;
        String d=i.getStringExtra("digest"),acct=i.getStringExtra("account"),ses=i.getStringExtra("session");
        long epoch=i.getLongExtra("epoch",-1),at=i.getLongExtra("at",-1),el=i.getLongExtra("elapsedAt",-1);
        if(d==null||!d.matches("[A-Za-z0-9_-]{43}")||!Lease.id(acct)||!Lease.token(ses)||epoch<1||at<1||el<0)return null;
        String expected="min4gatetest://alarm/"+engine.name()+"/"+epoch+"/"+d+"/"+at;
        if(i.getData()==null||!expected.equals(i.getData().toString()))return null;
        return new UnifiedGate.Ticket(engine,epoch,acct,ses,d,at,el);
    }
    static final class AndroidPlatform implements AlarmController.Platform {
        final Context c;final Class<? extends BroadcastReceiver> receiver;final String ledger;
        AndroidPlatform(Context c){this(c,UnifiedReceiver.class,PREF);}
        AndroidPlatform(Context c,Class<? extends BroadcastReceiver> receiver,String ledger){this.c=c.getApplicationContext();this.receiver=receiver;this.ledger=ledger;}
        AlarmManager manager(){return c.getSystemService(AlarmManager.class);}
        SharedPreferences prefs(){return c.getSharedPreferences(ledger,Context.MODE_PRIVATE);}
        Set<String> records(){return new HashSet<>(prefs().getStringSet("armed",Collections.emptySet()));}
        void save(Set<String> records){if(!prefs().edit().putStringSet("armed",records).commit())throw new IllegalStateException("PendingIntent ledger write refused");}
        @Override public UnifiedGate.Time now(){return UnifiedScheduler.now(c);}
        @Override public boolean exactAllowed(){AlarmManager m=manager();return m!=null&&(Build.VERSION.SDK_INT<31||m.canScheduleExactAlarms());}
        @Override public void recordStage(List<UnifiedGate.Ticket> xs){Set<String> records=records();for(UnifiedGate.Ticket x:xs)records.add(key(x));save(records);}
        @Override public void arm(UnifiedGate.Ticket x){
            AlarmManager m=manager();if(m==null||!exactAllowed())throw new IllegalStateException("Exact alarm unavailable");
            PendingIntent pi=PendingIntent.getBroadcast(c,0,intent(c,x,receiver),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            if(receiver==PhysicalAlarmReceiver.class){
                // Explicit, user-visible, one-shot alarm clock. No duplicate/fallback alarm.
                PendingIntent view=PendingIntent.getActivity(c,0,new Intent(c,PhysicalTestActivity.class)
                    .setAction("id.min4.bellphysicalpilot.VIEW_TEST_ALARM"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                m.setAlarmClock(new AlarmManager.AlarmClockInfo(x.at,view),pi);
                long elapsed=SystemClock.elapsedRealtime();
                boolean present=PendingIntent.getBroadcast(c,0,base(c,receiver,x.engine,x.epoch,x.digest,x.at),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE)!=null;
                AlarmManager.AlarmClockInfo next=m.getNextAlarmClock();
                // The next system alarm can legitimately be somebody else's earlier alarm.
                boolean nextMatches=next!=null&&next.getTriggerTime()==x.at;
                PhysicalEvidence.log(c,x.session,"PHYSICAL_ALARM_REGISTERED api="+Build.VERSION.SDK_INT+" method=ALARM_CLOCK_RTC_WAKEUP exact_allowed="+(exactAllowed()?1:0)+" pending_intent_present="+(present?1:0)+" due_elapsed="+x.elapsedAt+" now_elapsed="+elapsed+" lead_ms="+(x.elapsedAt-elapsed));
                PhysicalEvidence.log(c,x.session,"PHYSICAL_ALARM_CLOCK_INFO due_wall="+x.at+" next_clock_matches="+(nextMatches?1:0));
                if(!present)throw new IllegalStateException("PendingIntent missing after scheduling");
            }else m.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,x.elapsedAt,pi);

        }
        void cancelRecord(String k){
            String[] p=k.split("\\|",-1);if(p.length!=4)throw new IllegalStateException("Bad alarm ledger");
            UnifiedGate.Engine e=UnifiedGate.Engine.valueOf(p[0]);long epoch=Long.parseLong(p[1]),at=Long.parseLong(p[3]);
            PendingIntent pi=PendingIntent.getBroadcast(c,0,base(c,receiver,e,epoch,p[2],at),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
            if(pi!=null){AlarmManager m=manager();if(m==null)throw new IllegalStateException("No AlarmManager");m.cancel(pi);pi.cancel();}
        }
        void cleanup(java.util.function.LongPredicate remove){
            Set<String> old=records(),keep=new HashSet<>(old);boolean failed=false;
            for(String k:old){
                try{
                    String[] p=k.split("\\|",-1);if(p.length!=4)throw new IllegalStateException("Bad alarm ledger");
                    if(remove.test(Long.parseLong(p[1]))){cancelRecord(k);keep.remove(k);}
                }catch(RuntimeException e){failed=true;}
            }
            save(keep);if(failed)throw new IllegalStateException("Stale alarms may remain; receiver gate rejects them");
        }
        @Override public void cancelEpoch(long epoch){cleanup(x->x==epoch);}
        @Override public void cancelExcept(long epoch){cleanup(x->x!=epoch);}
        @Override public void cancelAll(){cleanup(x->true);}
    }
    public static synchronized String activate(Context c,UnifiedGate.Engine target){
        try(SqliteStore db=new SqliteStore(c)){return new AlarmController(new UnifiedGate(db),new AndroidPlatform(c)).activate(target);}
    }
    public static synchronized String logout(Context c){
        return AndroidAudioHub.logout(c);
    }
}
