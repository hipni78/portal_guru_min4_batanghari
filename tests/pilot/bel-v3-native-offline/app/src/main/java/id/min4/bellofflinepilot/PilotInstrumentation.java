package id.min4.bellofflinepilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Only for CI emulator; never triggers any audible tone or real notification. */
public final class PilotInstrumentation extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);args=arguments;start();}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    private static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    private static String[] lease(KeyPair kp,String session,long generation,long issued,long at)throws Exception{
        long expires=Math.min(issued+3600000L,Instant.ofEpochMilli(issued).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
        String payload=String.join("\n","MIN4-OFFLINE-TEST-V1","TEST-DEVICE-ANDROID","TEST-GR-A",session,""+generation,""+issued,""+expires,Lease.date(issued),"test-android","1","1",at+"|"+Math.min(at+10000,expires-1)+"|PERGANTIAN_JAM");
        byte[] raw=payload.getBytes(StandardCharsets.UTF_8);Signature signer=Signature.getInstance("SHA256withECDSA");signer.initSign(kp.getPrivate());signer.update(raw);
        return new String[]{b64(raw),b64(signer.sign())};
    }
    private static long next(long now){long at=((now/60000)+1)*60000;if(at-now<12000)at+=60000;return at;}
    private void shell(String command)throws Exception{
        try(java.io.InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command))){while(in.read()!=-1){}}
    }
    private void emit(String v){Bundle b=new Bundle();b.putString("stream",v+"\n");sendStatus(0,b);}
    @Override public void onStart(){
        Bundle result=new Bundle();Context c=getTargetContext();boolean emulatorAllowed=false;int status=Activity.RESULT_CANCELED;
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&(identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||identity.contains("ranchu")||identity.contains("goldfish")),"Emulator-only instrumentation guard");
            emulatorAllowed=true;NativeScheduler.cancel(c);c.deleteDatabase("min4_offline_test_only.db");
            c.getSharedPreferences("offline-test-result",Context.MODE_PRIVATE).edit().clear().commit();
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair kp=gen.generateKeyPair();String pin=b64(kp.getPublic().getEncoded());
            long w=System.currentTimeMillis(),at=next(w);LocalGate.Time base=NativeScheduler.now(c);check(base.boot>=0,"Boot count unavailable");
            final String[] l=lease(kp,"test-session-sqlite",1,w,at);Lease parsed=Lease.verify(l[0],l[1],pin);
            try(SqliteStore db=new SqliteStore(c)){
                LocalGate g=new LocalGate(db);g.bind("TEST-DEVICE-ANDROID","TEST-GR-A","test-session-sqlite",pin);g.enabled(true);
                check("INSTALLED".equals(g.install(l[0],l[1],base)),"Android SQLite install failed");
                ExecutorService es=Executors.newFixedThreadPool(6);int winners=0;
                try{
                    List<Future<Boolean>> tasks=new ArrayList<>();
                    for(int j=0;j<12;j++)tasks.add(es.submit(()->g.claim(parsed.digest,at,new LocalGate.Time(at,base.elapsed+at-base.wall,base.boot),false,false).eligible));
                    for(Future<Boolean> f:tasks)if(f.get())winners++;
                }finally{es.shutdownNow();}
                check(winners==1&&g.claims()==1,"Android SQLite duplicate gate");
            }
            try(SqliteStore db=new SqliteStore(c)){
                LocalGate g=new LocalGate(db);check(g.claims()==1,"Android SQLite reopen ledger");
                check("DUPLICATE".equals(g.claim(parsed.digest,at,new LocalGate.Time(at,base.elapsed+at-base.wall,base.boot),false,false).reason),"Android persistent duplicate");
            }
            emit("PASS_ANDROID_SQLITE: actual SQLite transaction, 12 concurrent claims, exactly one, persistent reopen.");
            NativeScheduler.cancel(c);c.deleteDatabase("min4_offline_test_only.db");
            LocalGate.Time now=NativeScheduler.now(c);long target=next(now.wall);
            String[] exact=lease(kp,"test-session-alarm",1,now.wall,target);
            try(SqliteStore db=new SqliteStore(c)){
                LocalGate g=new LocalGate(db);g.bind("TEST-DEVICE-ANDROID","TEST-GR-A","test-session-alarm",pin);g.enabled(true);
                check("INSTALLED".equals(g.install(exact[0],exact[1],now)),"Actual grant install");
                check("ARMED_1".equals(NativeScheduler.reschedule(c,g)),"Exact alarm unavailable");
            }
            // CI emulator only. No actual teacher phone settings are modified.
            shell("svc wifi disable");shell("svc data disable");shell("input keyevent KEYCODE_SLEEP");
            PowerManager pm=c.getSystemService(PowerManager.class);
            long until=SystemClock.elapsedRealtime()+8000;
            while(pm.isInteractive()&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(100);
            check(!pm.isInteractive(),"Emulator screen did not turn off");
            emit("ARMED_ANDROID_EXACT: screen off, wifi/data disabled on CI emulator, target="+target);
            SharedPreferences prefs=c.getSharedPreferences("offline-test-result",Context.MODE_PRIVATE);
            until=SystemClock.elapsedRealtime()+100000;
            while(!prefs.contains("decision")&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(200);
            String outcome=prefs.getString("decision","NOT_RECEIVED");long delay=prefs.getLong("delay",Long.MIN_VALUE);boolean interactive=prefs.getBoolean("interactive",true);
            emit("ANDROID_EXACT_OBSERVED: decision="+outcome+" delay_ms="+delay+" interactive="+interactive);
            check("DRY_RUN_SILENT".equals(outcome)&&delay>=0&&delay<=10000&&!interactive,"Timed Android receiver not verified while screen off");
            try(SqliteStore db=new SqliteStore(c)){LocalGate g=new LocalGate(db);check(g.claims()==1,"Actual receiver must claim once");g.logout();}
            NativeScheduler.cancel(c);
            emit("PASS_ANDROID_EXACT_DRY_RUN: receiver on time with emulator screen off, offline; no sound or physical device test.");
            result.putString("stream","PASS_ANDROID_EXACT_DRY_RUN\n");status=Activity.RESULT_OK;
        }catch(Throwable e){emit("FAIL_ANDROID: "+e);result.putString("stream","FAIL_ANDROID: "+e+"\n");status=Activity.RESULT_CANCELED;}
        finally{if(emulatorAllowed)try{NativeScheduler.cancel(c);shell("svc wifi enable");shell("svc data enable");shell("input keyevent KEYCODE_WAKEUP");}catch(Exception ignored){}}
        finish(status,result);
    }
}
