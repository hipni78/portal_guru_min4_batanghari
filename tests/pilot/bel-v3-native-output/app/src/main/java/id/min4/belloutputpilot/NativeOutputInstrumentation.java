package id.min4.belloutputpilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/** Actual Android audio API instrumentation, emulator only, no FCM or personal data. */
public final class NativeOutputInstrumentation extends Instrumentation {
    private static final String DEVICE="TEST-DEVICE-OUTPUT",ACCOUNT="TEST-GR-A",SESSION="test-native-output";
    private Bundle args;
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    private static void eq(Object a,Object b,String why){check(Objects.equals(a,b),why+": "+a+" != "+b);}
    private static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    private static String[] sign(KeyPair key,String body)throws Exception{
        byte[] raw=body.getBytes(StandardCharsets.UTF_8);Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(key.getPrivate());s.update(raw);return new String[]{b64(raw),b64(s.sign())};
    }
    private static String[] lease(KeyPair key,long now)throws Exception{
        long end=Math.min(now+3600000L,Instant.ofEpochMilli(now).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
        check(end-now>60000L,"Not enough remaining time before WIB midnight");
        // No scheduled alarms in this stage. Alarm/priority integration is already tested separately.
        return sign(key,String.join("\n","MIN4-OFFLINE-TEST-V1",DEVICE,ACCOUNT,SESSION,"1",""+now,""+end,Lease.date(now),"output-isolated","1","0"));
    }
    private static String[] special(KeyPair key,String event,boolean urgent)throws Exception{
        long now=System.currentTimeMillis();return sign(key,String.join("\n","MIN4-SPECIAL-DRYRUN-V1",DEVICE,ACCOUNT,SESSION,event,""+(now-1000),""+(now+298000),urgent?"SPECIAL_URGENT":"SPECIAL_NORMAL"));
    }
    private SharedPreferences pref(Context c){return c.getSharedPreferences(AndroidAudioHub.EVIDENCE,Context.MODE_PRIVATE);}
    private String trace(Context c){return pref(c).getString("trace","");}
    private long send(Context c,String label,String[] pair,String claim,String action){
        SharedPreferences p=pref(c);String k="special-"+label;
        c.sendBroadcast(new Intent(c,MockSpecialReceiver.class).setAction(MockSpecialReceiver.ACTION).putExtra("label",label).putExtra("payload",pair[0]).putExtra("signature",pair[1]));
        long deadline=SystemClock.elapsedRealtime()+5000;
        while(!p.contains(k+"-claim")&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(25);
        eq(p.getString(k+"-claim",""),claim,label+" claim");eq(p.getString(k+"-action",""),action,label+" action");
        return p.getLong(k+"-generation",-1);
    }
    private void await(Context c,String marker,long millis){long end=SystemClock.elapsedRealtime()+millis;while(!trace(c).contains(marker)&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(30);check(trace(c).contains(marker),"Missing "+marker);}
    private void emit(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");sendStatus(0,b);}
    private int count(String all,String needle){int n=0,at=0;while((at=all.indexOf(needle,at))>=0){n++;at+=needle.length();}return n;}
    @Override public void onStart(){
        Bundle result=new Bundle();int status=Activity.RESULT_CANCELED;Context c=getTargetContext();boolean safe=false;
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&(identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||identity.contains("ranchu")||identity.contains("goldfish")),"Emulator only");
            safe=true;
            PowerManager power=c.getSystemService(PowerManager.class);check(power!=null&&power.isInteractive()&&!power.isDeviceIdleMode(),"Interactive emulator only; no Doze");
            c.deleteDatabase("min4_bell_output_test_only.db");new UnifiedScheduler.AndroidPlatform(c).cancelAll();
            runOnMainSync(()->AndroidAudioHub.reset(c));
            boolean[] allowed={false};runOnMainSync(()->allowed[0]=AndroidAudioHub.policyAllowed());check(allowed[0],"BLOCKED_DEVICE_POLICY_MUTE_OR_DND");
            KeyPairGenerator g=KeyPairGenerator.getInstance("EC");g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair key=g.generateKeyPair();
            UnifiedGate.Time anchor=UnifiedScheduler.now(c);check(anchor.boot>=0,"Unknown boot");
            String[] l=lease(key,anchor.wall);
            try(SqliteStore db=new SqliteStore(c)){UnifiedGate gate=new UnifiedGate(db);gate.bind(DEVICE,ACCOUNT,SESSION,b64(key.getPublic().getEncoded()));gate.enabled(true);eq(gate.install(l[0],l[1],anchor),"INSTALLED","Signed lease");}
            long first=send(c,"normal",special(key,"first-normal",false),"SPECIAL_CLAIMED","START");
            await(c,first+" ANDROID_TONE_ACCEPTED",2000);
            String[] u=special(key,"urgent",true);
            long urgent=send(c,"urgent",u,"SPECIAL_CLAIMED","PREEMPT_START");
            check(urgent>first,"Generation increments");
            await(c,first+" ANDROID_RELEASED",3000);
            await(c,urgent+" ANDROID_TONE_ACCEPTED",3000);
            send(c,"duplicate",u,"SPECIAL_DUPLICATE","SKIP");
            emit("ANDROID_OUTPUT_PREEMPT first_released=1 urgent_tone_accepted=1 duplicate_rejected=1");
            // Accept no synthetic TTS completion: observe actual onStart/onDone from installed offline Indonesian engine.
            long limit=SystemClock.elapsedRealtime()+30000;
            while(!trace(c).contains(urgent+" TERMINAL ")&&SystemClock.elapsedRealtime()<limit)SystemClock.sleep(50);
            String t=trace(c);
            if(!t.contains(urgent+" TERMINAL TTS_COMPLETE")){
                emit("ANDROID_OUTPUT_TTS_BLOCKED_OR_FAILED "+t.replace('\n',';'));
                throw new AssertionError("Real offline Indonesian TTS did not complete");
            }
            check(t.contains(urgent+" ANDROID_TTS_ON_START")&&t.contains(urgent+" ANDROID_TTS_ON_DONE")&&t.contains(urgent+" ANDROID_RELEASED"),"Actual callback/release evidence missing");
            eq(count(t,urgent+" ANDROID_TTS_ON_DONE"),1,"One actual TTS completion");
            emit("ANDROID_OUTPUT_TTS_CALLBACK focus_granted=1 tone_accepted=1 tts_on_start=1 tts_on_done=1 released=1");
            int tones=count(t,"ANDROID_TONE_ACCEPTED");
            runOnMainSync(()->AndroidAudioHub.mute(true));
            String[] muted=special(key,"personal-muted",true);
            send(c,"muted",muted,"SPECIAL_CLAIMED","SKIP");eq(pref(c).getString("special-muted-verdict",""),"SILENT_POLICY","Personal mute");
            runOnMainSync(()->AndroidAudioHub.mute(false));
            send(c,"unmuted-duplicate",muted,"SPECIAL_DUPLICATE","SKIP");
            eq(count(trace(c),"ANDROID_TONE_ACCEPTED"),tones,"No muted playback or replay");
            try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().specialClaims,3,"Three unique durable special claims");}
            emit("ANDROID_OUTPUT_MUTE personal_mute_starts=0 replay_starts=0 durable_claims=3");
            runOnMainSync(()->AndroidAudioHub.logout(c));
            emit("PASS_ANDROID_NATIVE_OUTPUT_API: actual AudioManager focus, ToneGenerator accepted, TTS callbacks with offline Indonesian voice; no acoustic measurement, no FCM.");
            result.putString("stream","PASS_ANDROID_NATIVE_OUTPUT_API\n");status=Activity.RESULT_OK;
        }catch(Throwable ex){emit("FAIL_ANDROID_NATIVE_OUTPUT_API: "+ex);result.putString("stream","FAIL_ANDROID_NATIVE_OUTPUT_API: "+ex+"\n");}
        finally{if(safe)try{runOnMainSync(()->AndroidAudioHub.logout(c));}catch(Exception ignored){}}
        finish(status,result);
    }
}
