package id.min4.bellofflinepilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/** CI emulator only: two real exact alarm deliveries, 30 minutes apart, no audio. */
public final class PilotEnduranceInstrumentation extends Instrumentation {
    private static final long INTERVAL=30L*60_000L;
    private static final long FIRST_LEAD=120_000L;
    private Bundle args;
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    private static String b64(byte[] x){return Base64.getUrlEncoder().withoutPadding().encodeToString(x);}
    private static String[] lease(KeyPair kp,long issued,long first,long second)throws Exception{
        long endDay=Instant.ofEpochMilli(issued).atOffset(ZoneOffset.ofHours(7)).toLocalDate()
            .plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli();
        long expires=Math.min(issued+Lease.MAX_LEASE,endDay);
        check(second+Lease.MAX_LATE<expires,"Cannot run 30-minute test across lease/day boundary; rerun before WIB midnight");
        String payload=String.join("\n","MIN4-OFFLINE-TEST-V1","TEST-DEVICE-ANDROID","TEST-GR-A",
            "test-session-endurance","1",""+issued,""+expires,Lease.date(issued),"test-endurance","1","2",
            first+"|"+(first+Lease.MAX_LATE)+"|ISTIRAHAT_1",
            second+"|"+(second+Lease.MAX_LATE)+"|SELESAI_ISTIRAHAT_1");
        byte[] raw=payload.getBytes(StandardCharsets.UTF_8);
        Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(kp.getPrivate());s.update(raw);
        return new String[]{b64(raw),b64(s.sign())};
    }
    private String shell(String command)throws Exception{
        try(java.io.InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command))){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[2048];int n;
            while((n=in.read(b))!=-1){if(out.size()+n>65536)throw new IllegalStateException("Shell output too long");out.write(b,0,n);}
            return out.toString("UTF-8").trim();
        }
    }
    private void emit(String value){Bundle b=new Bundle();b.putString("stream",value+"\n");sendStatus(0,b);}
    private static String prefix(long at){return "event-"+at+"-";}
    private void waitMode(PowerManager pm)throws Exception{
        long until=SystemClock.elapsedRealtime()+15_000L;
        while(SystemClock.elapsedRealtime()<until){
            if(!pm.isInteractive()&&pm.isDeviceIdleMode()&&pm.isPowerSaveMode())return;
            SystemClock.sleep(200);
        }
        throw new AssertionError("Cannot establish screen-off + deep idle + battery saver: interactive="+pm.isInteractive()+" idle="+pm.isDeviceIdleMode()+" saver="+pm.isPowerSaveMode());
    }
    private void waitAlarm(SharedPreferences p, long target,long targetElapsed,long lockedAt,PowerManager pm,int index){
        String k=prefix(target);long until=targetElapsed+Lease.MAX_LATE+15_000L;
        // Wall clock is not advanced or adjusted. Actual elapsed time is recorded by the receiver.
        while(!p.contains(k+"decision")&&SystemClock.elapsedRealtime()<until){
            check(!pm.isInteractive(),"Screen woke while waiting for event "+index);
            SystemClock.sleep(500);
        }
        String decision=p.getString(k+"decision","NOT_RECEIVED");
        long delay=p.getLong(k+"delay",Long.MIN_VALUE);
        long received=p.getLong(k+"elapsed",-1L);
        boolean interactive=p.getBoolean(k+"interactive",true),idle=p.getBoolean(k+"idle",false),saver=p.getBoolean(k+"saver",false);
        int receipts=p.getInt(k+"count",0);
        emit("ANDROID_ENDURANCE_OBSERVED index="+index+" target="+target+" decision="+decision+" delay_ms="+delay+
             " elapsed_at_receipt="+received+" locked_ms="+(received-lockedAt)+" interactive="+interactive+" deep_idle="+idle+
             " battery_saver="+saver+" receipts="+receipts);
        check("DRY_RUN_SILENT".equals(decision)&&delay>=0&&delay<=Lease.MAX_LATE&&received>=targetElapsed&&
             !interactive&&idle&&saver&&receipts==1,"Event "+index+" not verified under screen-off/deep-idle/battery-saver conditions");
    }
    @Override public void onStart(){
        Bundle result=new Bundle();Context c=getTargetContext();boolean emulatorAllowed=false;int status=Activity.RESULT_CANCELED;
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&
                  (identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||
                   identity.contains("ranchu")||identity.contains("goldfish")),"Emulator-only guard");
            emulatorAllowed=true;
            NativeScheduler.cancel(c);c.deleteDatabase("min4_offline_test_only.db");
            SharedPreferences p=c.getSharedPreferences("offline-test-result",Context.MODE_PRIVATE);
            check(p.edit().clear().commit(),"Cannot reset isolated evidence");
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
            gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair kp=gen.generateKeyPair();
            String pin=b64(kp.getPublic().getEncoded());
            LocalGate.Time t=NativeScheduler.now(c);
            check(t.boot>=0,"Boot count unavailable");
            long first=((t.wall+FIRST_LEAD+59_999L)/60_000L)*60_000L,second=first+INTERVAL;
            String[] signed=lease(kp,t.wall,first,second);
            try(SqliteStore db=new SqliteStore(c)){
                LocalGate g=new LocalGate(db);g.bind("TEST-DEVICE-ANDROID","TEST-GR-A","test-session-endurance",pin);g.enabled(true);
                check("INSTALLED".equals(g.install(signed[0],signed[1],t)),"Signed two-event lease install");
                check("ARMED_2".equals(NativeScheduler.reschedule(c,g)),"Exact alarms not armed");
            }
            shell("svc wifi disable");shell("svc data disable");
            shell("dumpsys battery unplug");shell("cmd power set-mode 1");shell("input keyevent KEYCODE_SLEEP");
            PowerManager pm=c.getSystemService(PowerManager.class);check(pm!=null,"Power manager missing");
            long screenDeadline=SystemClock.elapsedRealtime()+10_000L;
            while(pm.isInteractive()&&SystemClock.elapsedRealtime()<screenDeadline)SystemClock.sleep(100);
            check(!pm.isInteractive(),"Screen not off");long lockedAt=SystemClock.elapsedRealtime();
            emit("ANDROID_ENDURANCE_FORCE_IDLE: "+shell("dumpsys deviceidle force-idle"));
            waitMode(pm);
            String wifi=shell("settings get global wifi_on"),data=shell("settings get global mobile_data");
            check("0".equals(wifi)&&"0".equals(data),"Network switches not verified OFF: wifi="+wifi+" data="+data);
            emit("ANDROID_ENDURANCE_ARMED target1="+first+" target2="+second+" gap_ms="+INTERVAL+
                 " lock_elapsed="+lockedAt+" interactive="+pm.isInteractive()+" deep_idle="+pm.isDeviceIdleMode()+
                 " battery_saver="+pm.isPowerSaveMode()+" wifi_on="+wifi+" mobile_data="+data);
            waitAlarm(p,first,t.elapsed+first-t.wall,lockedAt,pm,1);
            try(SqliteStore db=new SqliteStore(c)){check(new LocalGate(db).claims()==1,"First event ledger count");}
            waitAlarm(p,second,t.elapsed+second-t.wall,lockedAt,pm,2);
            long elapsedGap=p.getLong(prefix(second)+"elapsed",-1)-p.getLong(prefix(first)+"elapsed",-1);
            check(Math.abs(elapsedGap-INTERVAL)<=Lease.MAX_LATE,"Real alarm interval differs: "+elapsedGap);
            check(p.getInt(prefix(first)+"count",0)==1&&p.getInt(prefix(second)+"count",0)==1,"Duplicate receiver invocation");
            try(SqliteStore db=new SqliteStore(c)){
                LocalGate g=new LocalGate(db);check(g.claims()==2,"Expected two persisted distinct claims");g.logout();
            }
            NativeScheduler.cancel(c);
            emit("PASS_ANDROID_ENDURANCE: two actual silent exact alarm receipts, 30-minute spacing, screen off, deep idle, battery saver, offline; measured_gap_ms="+elapsedGap+"; two durable claims; no audio or physical test.");
            result.putString("stream","PASS_ANDROID_ENDURANCE\n");status=Activity.RESULT_OK;
        }catch(Throwable e){emit("FAIL_ANDROID_ENDURANCE: "+e);result.putString("stream","FAIL_ANDROID_ENDURANCE: "+e+"\n");}
        finally{
            if(emulatorAllowed){
                try{NativeScheduler.cancel(c);}catch(Exception ignored){}
                for(String cmd:new String[]{"dumpsys deviceidle unforce","cmd power set-mode 0","dumpsys battery reset","svc wifi enable","svc data enable","input keyevent KEYCODE_WAKEUP"})
                    try{shell(cmd);}catch(Exception ignored){}
            }
        }
        finish(status,result);
    }
}
