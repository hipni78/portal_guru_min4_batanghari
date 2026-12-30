package id.min4.bellaudiopilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/** Emulator-only: actual AlarmManager and SQLite; mock data broadcast and silent audio commands. */
public final class AudioIntegratedInstrumentation extends Instrumentation {
    private static final String DEVICE="TEST-DEVICE-ANDROID",ACCOUNT="TEST-GR-A",SESSION="test-native-audio";
    private Bundle args;
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    private static void eq(Object v,Object expected,String name){check(Objects.equals(v,expected),name+": "+v+" != "+expected);}
    private static String b64(byte[] p){return Base64.getUrlEncoder().withoutPadding().encodeToString(p);}
    private static String[] sign(KeyPair kp,String body)throws Exception{
        byte[] plain=body.getBytes(StandardCharsets.UTF_8);Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(kp.getPrivate());s.update(plain);
        return new String[]{b64(plain),b64(s.sign())};
    }
    private static String[] lease(KeyPair kp,long issued,long first,long second)throws Exception{
        long end=Math.min(issued+3600000L,Instant.ofEpochMilli(issued).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
        check(second+10000L<end,"Not enough remaining time before WIB midnight");
        return sign(kp,String.join("\n","MIN4-OFFLINE-TEST-V1",DEVICE,ACCOUNT,SESSION,"1",""+issued,""+end,Lease.date(issued),"integration-audio","1","2",first+"|"+(first+10000)+"|PERGANTIAN_JAM",second+"|"+(second+10000)+"|ISTIRAHAT_1"));
    }
    private static String[] special(KeyPair kp,String account,String id,boolean urgent)throws Exception{
        long now=System.currentTimeMillis();
        return sign(kp,String.join("\n","MIN4-SPECIAL-DRYRUN-V1",DEVICE,account,SESSION,id,""+(now-1000),""+(now+298000),urgent?"SPECIAL_URGENT":"SPECIAL_NORMAL"));
    }
    private void emit(String text){Bundle b=new Bundle();b.putString("stream",text+"\n");sendStatus(0,b);}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(AndroidAudioHub.EVIDENCE,Context.MODE_PRIVATE);}
    private static void await(Context c,String label,long deadline,String claim,String action,String verdict){
        SharedPreferences p=prefs(c);
        long until=SystemClock.elapsedRealtime()+Math.max(0,deadline-System.currentTimeMillis())+25000L;
        while(p.getInt(label+"-receipts",0)<1&&SystemClock.elapsedRealtime()<until)SystemClock.sleep(100);
        check(p.getInt(label+"-receipts",0)==1,"Expected one actual receiver receipt: "+label);
        eq(p.getString(label+"-claim",""),claim,label+" claim");
        eq(p.getString(label+"-action",""),action,label+" action");
        if(verdict!=null)eq(p.getString(label+"-verdict",""),verdict,label+" verdict");
    }
    private static void send(Context c,String label,String[] payload,String claim,String action,String verdict){
        c.sendBroadcast(new Intent(c,MockSpecialReceiver.class).setAction(MockSpecialReceiver.ACTION)
            .putExtra("payload",payload[0]).putExtra("signature",payload[1]).putExtra("label",label));
        await(c,"special-"+label,System.currentTimeMillis(),claim,action,verdict);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int status=Activity.RESULT_CANCELED;Context c=getTargetContext();boolean safe=false;
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&(identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||identity.contains("ranchu")||identity.contains("goldfish")),"Emulator-only guard");
            safe=true;
            UnifiedScheduler.AndroidPlatform os=new UnifiedScheduler.AndroidPlatform(c);check(os.exactAllowed(),"Exact permission unavailable");
            PowerManager p=c.getSystemService(PowerManager.class);check(p!=null&&p.isInteractive()&&!p.isDeviceIdleMode(),"Interactive integration test, no forced Doze");
            os.cancelAll();c.deleteDatabase("min4_bell_audio_test_only.db");AndroidAudioHub.reset(c);
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair kp=gen.generateKeyPair();
            UnifiedGate.Time anchor=UnifiedScheduler.now(c);check(anchor.boot>=0,"Unknown boot");
            long first=(anchor.wall/60000+1)*60000;if(first-anchor.wall<30000)first+=60000;long second=first+180000;
            String pin=b64(kp.getPublic().getEncoded());String[] signed=lease(kp,anchor.wall,first,second);
            try(SqliteStore db=new SqliteStore(c)){
                UnifiedGate gate=new UnifiedGate(db);gate.bind(DEVICE,ACCOUNT,SESSION,pin);gate.enabled(true);eq(gate.install(signed[0],signed[1],anchor),"INSTALLED","Install");
            }
            eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.V3),"COMMITTED","Activate V3");
            emit("ANDROID_AUDIO_ARMED first="+first+" second="+second);
            String[] u1=special(kp,ACCOUNT,"urgent-one",true);
            send(c,"urgent1",u1,"SPECIAL_CLAIMED","START",null);
            long g1=AndroidAudioHub.generation();
            send(c,"duplicate",u1,"SPECIAL_DUPLICATE","SKIP","NO_AUDIO_ACTION");
            send(c,"wrong-account",special(kp,"TEST-GR-B","foreign",true),"SPECIAL_SESSION_INVALID","SKIP","NO_AUDIO_ACTION");
            send(c,"urgent2",special(kp,ACCOUNT,"urgent-two",true),"SPECIAL_CLAIMED","QUEUE",null);
            send(c,"normal",special(kp,ACCOUNT,"normal-one",false),"SPECIAL_CLAIMED","SKIP","URGENT_PROTECTED");
            eq(AndroidAudioHub.starts(),1,"One start before alarm");eq(AndroidAudioHub.queue(),1,"Second urgent queued");
            await(c,"routine-"+first,first,"DRY_RUN_SILENT","SKIP","URGENT_PROTECTED");
            eq(AndroidAudioHub.active(),PlaybackArbiter.Kind.SPECIAL_URGENT,"Urgent still active");eq(AndroidAudioHub.routineStarts(),0,"First routine never starts");
            try(SqliteStore db=new SqliteStore(c)){UnifiedGate.View v=new UnifiedGate(db).view();eq(v.claims,1,"Persisted routine claim");eq(v.specialClaims,3,"Persisted special claims");}
            emit("ANDROID_AUDIO_PRIORITY_FIRST routine_starts=0 urgent_starts=1 routine_claims=1 special_claims=3");
            eq(AndroidAudioHub.complete(c,g1).action,PlaybackArbiter.Action.START,"Start queued urgent");
            long g2=AndroidAudioHub.generation();
            eq(AndroidAudioHub.complete(c,g1).action,PlaybackArbiter.Action.IGNORE_STALE,"Old callback");
            eq(AndroidAudioHub.complete(c,g2).action,PlaybackArbiter.Action.IDLE,"Second urgent completed");
            await(c,"routine-"+second,second,"DRY_RUN_SILENT","START",null);
            eq(AndroidAudioHub.active(),PlaybackArbiter.Kind.ROUTINE,"Next routine active");eq(AndroidAudioHub.routineStarts(),1,"Only second routine starts");
            long routineGeneration=AndroidAudioHub.generation();
            send(c,"urgent3",special(kp,ACCOUNT,"urgent-three",true),"SPECIAL_CLAIMED","PREEMPT_START",null);
            eq(AndroidAudioHub.complete(c,routineGeneration).action,PlaybackArbiter.Action.IGNORE_STALE,"Old routine callback");
            eq(AndroidAudioHub.active(),PlaybackArbiter.Kind.SPECIAL_URGENT,"Urgent preempted routine");
            eq(AndroidAudioHub.starts(),4,"Four simulated starts");eq(AndroidAudioHub.urgentStarts(),3,"Three urgent starts");eq(AndroidAudioHub.preemptions(),1,"One preemption");
            try(SqliteStore db=new SqliteStore(c)){UnifiedGate.View v=new UnifiedGate(db).view();eq(v.claims,2,"Persisted routine claims");eq(v.specialClaims,4,"Persisted special claims");}
            emit("ANDROID_AUDIO_PRIORITY_SECOND routine_starts=1 urgent_starts=3 preemptions=1 routine_claims=2 special_claims=4");
            eq(UnifiedScheduler.logout(c),"LOGOUT","Logout");eq(AndroidAudioHub.active(),null,"No active");eq(AndroidAudioHub.queue(),0,"Queue cleared");
            send(c,"after-logout",special(kp,ACCOUNT,"after-logout",true),"NO_LEASE","SKIP","NO_AUDIO_ACTION");
            emit("PASS_ANDROID_AUDIO_PRIORITY_DRY_RUN: actual Android alarm and mock special receiver; actual SQLite; simulated completion and audio only; no FCM network.");
            result.putString("stream","PASS_ANDROID_AUDIO_PRIORITY_DRY_RUN\n");status=Activity.RESULT_OK;
        }catch(Throwable e){emit("FAIL_ANDROID_AUDIO_PRIORITY_DRY_RUN: "+e);result.putString("stream","FAIL_ANDROID_AUDIO_PRIORITY_DRY_RUN: "+e+"\n");}
        finally{if(safe)try{UnifiedScheduler.logout(c);}catch(Exception ignored){}}
        finish(status,result);
    }
}
