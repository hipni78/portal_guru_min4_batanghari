package id.min4.belloutputpilot;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.*;
import android.speech.tts.*;
import android.provider.Settings;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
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
        Intent message=new Intent(c,MockSpecialReceiver.class).setAction(MockSpecialReceiver.ACTION).putExtra("label",label).putExtra("payload",pair[0]).putExtra("signature",pair[1]);
        // Deliver the same private dummy broadcast once, with an actual ordered completion observer.
        // No resend, no direct hub call, no fake receipt. Separate receipt and dispatch evidence.
        CountDownLatch delivered=new CountDownLatch(1);int[] finalCode={Activity.RESULT_CANCELED};
        emit("ANDROID_DUMMY_BROADCAST_DISPATCH label="+label);
        c.sendOrderedBroadcast(message,null,new BroadcastReceiver(){
            @Override public void onReceive(Context ignored,Intent finalIntent){finalCode[0]=getResultCode();delivered.countDown();}
        },new Handler(Looper.getMainLooper()),Activity.RESULT_CANCELED,null,null);
        long deadline=SystemClock.elapsedRealtime()+20000;
        while(!p.contains(k+"-claim")&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(25);
        long remaining=Math.max(0,deadline-SystemClock.elapsedRealtime());
        boolean completed=false;
        try{completed=delivered.await(remaining,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        emit("ANDROID_DUMMY_BROADCAST_RESULT label="+label+" receipt="+(p.contains(k+"-claim")?1:0)+" receiver_completed="+(completed?1:0)+" result_code="+finalCode[0]);
        check(completed&&finalCode[0]==Activity.RESULT_OK,"Ordered dummy receiver completion missing: "+label+" trace="+trace(c).replace('\n',';'));
        check(p.contains(k+"-claim"),"Dummy durable claim receipt missing: "+label+" trace="+trace(c).replace('\n',';'));
        eq(p.getString(k+"-claim",""),claim,label+" claim");eq(p.getString(k+"-action",""),action,label+" action");
        return p.getLong(k+"-generation",-1);
    }
    private void await(Context c,String marker,long millis){long end=SystemClock.elapsedRealtime()+millis;while(!trace(c).contains(marker)&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(30);check(trace(c).contains(marker),"Missing "+marker);}
    private void emit(String s){Bundle b=new Bundle();b.putString("stream",s+"\n");sendStatus(0,b);}
    private int count(String all,String needle){int n=0,at=0;while((at=all.indexOf(needle,at))>=0){n++;at+=needle.length();}return n;}
    private String awaitTerminal(Context c,long generation,long millis){
        long end=SystemClock.elapsedRealtime()+millis;
        while(!trace(c).contains(generation+" TERMINAL ")&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(25);
        String t=trace(c);check(t.contains(generation+" TERMINAL "),"No terminal callback "+generation+" trace="+t.replace('\n',';'));return t;
    }
    private void toneMute(Context c,KeyPair key)throws Exception{
        long first=send(c,"normal",special(key,"first-normal",false),"SPECIAL_CLAIMED","START");
        await(c,first+" ANDROID_TONE_ACCEPTED",2000);
        String[] u=special(key,"urgent",true);
        long urgent=send(c,"urgent",u,"SPECIAL_CLAIMED","PREEMPT_START");
        check(urgent>first,"Generation increments");
        await(c,first+" ANDROID_RELEASED",3000);
        await(c,urgent+" ANDROID_TONE_ACCEPTED",3000);
        send(c,"duplicate",u,"SPECIAL_DUPLICATE","SKIP");
        emit("ANDROID_OUTPUT_PREEMPT first_released=1 urgent_tone_accepted=1 duplicate_rejected=1");
        String t=awaitTerminal(c,urgent,4000);
        check(t.contains(urgent+" FOCUS_GRANTED")&&t.contains(urgent+" ANDROID_TONE_TIMER_DONE")&&t.contains(urgent+" ANDROID_RELEASED")&&t.contains(urgent+" TERMINAL TONE_TIMER_COMPLETE nextAllowed=true"),"Actual tone-only completion missing");
        check(!t.contains("ANDROID_TTS_REQUEST_ACCEPTED")&&!t.contains("ANDROID_TTS_ON_START"),"TTS must not run in isolated tone-only lane");
        emit("ANDROID_OUTPUT_TONE_COMPLETE focus_granted=1 tone_accepted=1 timer_done=1 released=1");
        int tones=count(t,"ANDROID_TONE_ACCEPTED");
        runOnMainSync(()->AndroidAudioHub.mute(true));
        String[] muted=special(key,"personal-muted",true);
        send(c,"muted",muted,"SPECIAL_CLAIMED","SKIP");eq(pref(c).getString("special-muted-verdict",""),"SILENT_POLICY","Personal mute");
        runOnMainSync(()->AndroidAudioHub.mute(false));
        send(c,"unmuted-duplicate",muted,"SPECIAL_DUPLICATE","SKIP");
        eq(count(trace(c),"ANDROID_TONE_ACCEPTED"),tones,"No muted playback or replay");
        try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().specialClaims,3,"Three unique durable special claims");}
        emit("ANDROID_OUTPUT_MUTE personal_mute_starts=0 replay_starts=0 durable_claims=3");
        // Switch to personal mute while an actual tone is active, then verify release and no replay.
        String[] mid=special(key,"mid-mute",true);
        long midGen=send(c,"mid",mid,"SPECIAL_CLAIMED","START");
        await(c,midGen+" ANDROID_TONE_ACCEPTED",2000);
        runOnMainSync(()->AndroidAudioHub.mute(true));
        t=awaitTerminal(c,midGen,4000);
        check(t.contains(midGen+" POLICY_STOP")&&t.contains(midGen+" ANDROID_RELEASED")&&t.contains(midGen+" TERMINAL POLICY_CHANGED nextAllowed=false"),"Active policy stop not proven: "+t.replace('\n',';'));
        check(!t.contains(midGen+" ANDROID_TONE_TIMER_DONE"),"Mute arrived too late; no active-stop pass");
        runOnMainSync(()->AndroidAudioHub.mute(false));
        send(c,"mid-duplicate",mid,"SPECIAL_DUPLICATE","SKIP");
        eq(count(trace(c),"ANDROID_TONE_ACCEPTED"),tones+1,"No replay after active mute");
        try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().specialClaims,4,"Four unique durable special claims");}
        emit("ANDROID_OUTPUT_MID_MUTE active_stopped=1 replay_starts=0 durable_claims=4");
        emit("PASS_ANDROID_TONE_MUTE_API: actual focus/tone acceptance, timer and resource release, personal mute; no acoustic measurement or TTS.");
    }
    // Catalog-only inspection: never speaks, registers alarms, or touches the gate DB.
    private void catalog(Context c)throws Exception{
        CountDownLatch ready=new CountDownLatch(1);
        TextToSpeech[] engine={null};int[] init={TextToSpeech.ERROR};
        try{
            runOnMainSync(()->engine[0]=new TextToSpeech(c,status->{init[0]=status;ready.countDown();}));
            check(ready.await(15,TimeUnit.SECONDS)&&init[0]==TextToSpeech.SUCCESS&&engine[0]!=null,"BLOCKED_TTS_ENGINE_INIT");
            runOnMainSync(()->{
                TextToSpeech t=engine[0];
                check("com.google.android.tts".equals(t.getDefaultEngine()),"BLOCKED_UNEXPECTED_TTS_DEFAULT_ENGINE");
                int lang=t.setLanguage(Locale.forLanguageTag("id-ID"));
                int total=0,id=0,offline=0,uninstalled=0,candidates=0;
                Set<Voice> voices=t.getVoices();
                if(voices!=null)for(Voice v:voices){
                    if(v==null||v.getLocale()==null)continue;
                    total++;
                    if(!TtsVoicePolicy.indonesian(v.getLocale()))continue;
                    id++;
                    if(v.isNetworkConnectionRequired())continue;
                    offline++;
                    boolean missing=v.getFeatures()!=null&&v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
                    if(missing)uninstalled++;
                    if(TtsVoicePolicy.eligible(v.getLocale(),false,missing))candidates++;
                }
                emit("ANDROID_TTS_PROVISION_CATALOG engine="+t.getDefaultEngine()+" locale_status="+lang+" voices="+total+" id_voices="+id+" id_offline="+offline+" id_not_installed="+uninstalled+" id_candidates="+candidates);
                emit("ANDROID_TTS_PROVISION_READY="+(candidates>0?1:0));
            });
        }finally{if(engine[0]!=null)runOnMainSync(()->engine[0].shutdown());}
    }
    // Test APK holds only ACCESS_NETWORK_STATE, not INTERNET. This checks OS-reported
    // connectivity, not packet capture. No changes to connectivity from the app.
    private void assertOffline(Context c,String phase){
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        check(cm!=null,"BLOCKED_NO_CONNECTIVITY_MANAGER");
        int internet=0;
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities cap=cm.getNetworkCapabilities(n);
            if(cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))internet++;
        }
        int active=cm.getActiveNetwork()==null?0:1;
        int airplane=Settings.Global.getInt(c.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        emit("ANDROID_TTS_OFFLINE_STATE phase="+phase+" airplane="+airplane+" active="+active+" internet_networks="+internet);
        check(airplane==1&&active==0&&internet==0,"BLOCKED_TTS_NETWORK_ISOLATION");
    }
    private void disconnectedTts(Context c,KeyPair key)throws Exception{
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        check(cm!=null,"BLOCKED_NO_CONNECTIVITY_MANAGER");
        AtomicBoolean observedInternet=new AtomicBoolean(false);
        ConnectivityManager.NetworkCallback watch=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network n){observedInternet.set(true);}
            @Override public void onCapabilitiesChanged(Network n,NetworkCapabilities cap){
                if(cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))observedInternet.set(true);
            }
        };
        cm.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),watch);
        try{
            assertOffline(c,"before");
            ttsProbe(c,key);
            assertOffline(c,"after");
            check(!observedInternet.get(),"BLOCKED_TTS_NETWORK_REAPPEARED");
            emit("ANDROID_TTS_DISCONNECTED_CALLBACK_OK=1");
            emit("PASS_ANDROID_TTS_OFFLINE_API: actual Indonesian offline voice callbacks with OS-reported disconnected network states; no acoustic measurement or FCM.");
        }finally{cm.unregisterNetworkCallback(watch);}
    }
    private void ttsProbe(Context c,KeyPair key)throws Exception{
        Locale modern=Locale.forLanguageTag("id-ID"),legacy=new Locale("in","ID");
        check(TtsVoicePolicy.indonesian(modern)&&TtsVoicePolicy.indonesian(legacy)
            &&!TtsVoicePolicy.indonesian(Locale.ENGLISH),"Indonesian locale compatibility");
        emit("ANDROID_TTS_LOCALE_COMPAT modern_raw="+modern.getLanguage()+" legacy_raw="+legacy.getLanguage()+" tag="+modern.toLanguageTag());
        long generation=send(c,"voice",special(key,"voice-probe",true),"SPECIAL_CLAIMED","START");
        await(c,generation+" ANDROID_TONE_ACCEPTED",3000);
        String t=awaitTerminal(c,generation,30000);
        for(String line:t.split("\n"))if(line.startsWith(generation+" ANDROID_TTS_")||line.startsWith(generation+" BLOCKED_TTS_"))emit(line.substring((generation+" ").length()));
        if(!t.contains(generation+" TERMINAL TTS_COMPLETE")){
            emit("ANDROID_OUTPUT_TTS_BLOCKED_OR_FAILED "+t.replace('\n',';'));
            if(t.contains("BLOCKED_TTS_ID_OFFLINE_UNAVAILABLE"))emit("BLOCKED_ANDROID_TTS_ID_OFFLINE_UNAVAILABLE");
            if(t.contains("BLOCKED_TTS_VOICE_REJECTED"))emit("BLOCKED_ANDROID_TTS_VOICE_REJECTED");
            throw new AssertionError("Real offline Indonesian TTS did not complete");
        }
        check(t.contains(generation+" FOCUS_GRANTED")&&t.contains(generation+" ANDROID_TONE_TIMER_DONE")&&t.contains(generation+" ANDROID_TTS_ON_START")&&t.contains(generation+" ANDROID_TTS_ON_DONE")&&t.contains(generation+" ANDROID_RELEASED"),"Actual callback/release evidence missing");
        check(t.contains(generation+" ANDROID_TTS_SELECTED locale=id")&&t.contains("network_required=0 not_installed=0"),"Selected offline Indonesian voice evidence");
        eq(count(t,generation+" ANDROID_TTS_ON_START"),1,"One actual TTS start");
        eq(count(t,generation+" ANDROID_TTS_ON_DONE"),1,"One actual TTS completion");
        emit("ANDROID_OUTPUT_TTS_CALLBACK focus_granted=1 tone_accepted=1 tts_on_start=1 tts_on_done=1 released=1");
        // The disconnected wrapper emits PASS only after network state and callback checks.
    }
    // Arm only, then exit instrumentation before the real AlarmManager event is delivered.
    private void armBackground(Context c)throws Exception{
        check(BackgroundAlarmReceiver.emulator(),"Emulator only");
        UnifiedScheduler.AndroidPlatform platform=BackgroundAlarmReceiver.platform(c);
        platform.cancelAll();c.deleteDatabase(SqliteStore.BG_NAME);
        KeyPairGenerator g=KeyPairGenerator.getInstance("EC");g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair key=g.generateKeyPair();
        UnifiedGate.Time t=UnifiedScheduler.now(c);check(t.boot>=0&&platform.exactAllowed(),"BLOCKED_EXACT_ALARM");
        long at=((t.wall+25000+59999)/60000)*60000;
        long end=Math.min(t.wall+300000L,Instant.ofEpochMilli(t.wall).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
        check(at+10000<end,"Not enough time before midnight");
        String body=String.join("\n","MIN4-OFFLINE-TEST-V1","TEST-BG-DEVICE",BackgroundAlarmReceiver.ACCOUNT,BackgroundAlarmReceiver.SESSION,"1",""+t.wall,""+end,Lease.date(t.wall),"background-test","1","1",at+"|"+(at+10000)+"|PERGANTIAN_JAM");
        String[] grant=sign(key,body);
        try(SqliteStore db=SqliteStore.background(c)){
            UnifiedGate gate=new UnifiedGate(db);
            gate.bind("TEST-BG-DEVICE",BackgroundAlarmReceiver.ACCOUNT,BackgroundAlarmReceiver.SESSION,b64(key.getPublic().getEncoded()));gate.enabled(true);
            eq(gate.install(grant[0],grant[1],t),"INSTALLED","Signed background lease");
            eq(new AlarmController(gate,platform).activate(UnifiedGate.Engine.V3),"COMMITTED","Exact wakeup alarm armed");
            eq(gate.view().claims,0,"No playback claim before OS alarm");
        }
        emit("ANDROID_BG_ARMED pid="+android.os.Process.myPid()+" due_wall="+at+" lead_ms="+(at-System.currentTimeMillis())+" durable_claims=0");
    }
    private void inspectBackground(Context c){
        try(SqliteStore db=SqliteStore.background(c)){
            UnifiedGate gate=new UnifiedGate(db);UnifiedGate.View v=gate.view();
            emit("ANDROID_BG_SQLITE routine_claims="+v.claims+" special_claims="+v.specialClaims+" owner="+v.owner);
            try{eq(v.claims,1,"One persisted claim");eq(v.specialClaims,0,"No special claim");eq(v.owner,UnifiedGate.Engine.V3,"Active owner");}
            finally{new AlarmController(gate,BackgroundAlarmReceiver.platform(c)).logout();}
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int status=Activity.RESULT_CANCELED;Context c=getTargetContext();boolean safe=false;
        String lane=args==null?"":args.getString("lane","");
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&(identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||identity.contains("ranchu")||identity.contains("goldfish")),"Emulator only");
            check("tone".equals(lane)||"tts".equals(lane)||"catalog".equals(lane)||"backgroundArm".equals(lane)||"backgroundInspect".equals(lane),"Explicit independent lane required");
            if("backgroundArm".equals(lane)||"backgroundInspect".equals(lane)){
                if("backgroundArm".equals(lane))armBackground(c);else inspectBackground(c);
                result.putString("stream","LANE_COMPLETED "+lane+"\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if("catalog".equals(lane)){
                catalog(c);
                result.putString("stream","LANE_COMPLETED catalog\n");
                finish(Activity.RESULT_OK,result);return;
            }
            safe=true;
            PowerManager power=c.getSystemService(PowerManager.class);check(power!=null&&power.isInteractive()&&!power.isDeviceIdleMode(),"Interactive emulator only; no Doze");
            c.deleteDatabase("min4_bell_output_test_only.db");new UnifiedScheduler.AndroidPlatform(c).cancelAll();
            PlaybackLifecycle.Mode mode="tone".equals(lane)?PlaybackLifecycle.Mode.TONE_ONLY_TEST:PlaybackLifecycle.Mode.TONE_AND_TTS;
            runOnMainSync(()->AndroidAudioHub.reset(c,mode));
            boolean[] allowed={false};runOnMainSync(()->allowed[0]=AndroidAudioHub.policyAllowed());check(allowed[0],"BLOCKED_DEVICE_POLICY_MUTE_OR_DND");
            KeyPairGenerator g=KeyPairGenerator.getInstance("EC");g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair key=g.generateKeyPair();
            UnifiedGate.Time anchor=UnifiedScheduler.now(c);check(anchor.boot>=0,"Unknown boot");
            String[] l=lease(key,anchor.wall);
            try(SqliteStore db=new SqliteStore(c)){UnifiedGate gate=new UnifiedGate(db);gate.bind(DEVICE,ACCOUNT,SESSION,b64(key.getPublic().getEncoded()));gate.enabled(true);eq(gate.install(l[0],l[1],anchor),"INSTALLED","Signed lease");}
            if("tone".equals(lane))toneMute(c,key);else disconnectedTts(c,key);
            runOnMainSync(()->AndroidAudioHub.logout(c));
            result.putString("stream","LANE_COMPLETED "+lane+"\n");status=Activity.RESULT_OK;
        }catch(Throwable ex){String marker=lane.startsWith("background")?"FAIL_ANDROID_BG_OUTPUT":"catalog".equals(lane)?"FAIL_ANDROID_TTS_CATALOG":"tone".equals(lane)?"FAIL_ANDROID_TONE_MUTE_API":"FAIL_ANDROID_TTS_OFFLINE_API";emit(marker+": "+ex);result.putString("stream",marker+": "+ex+"\n");}
        finally{if(safe)try{runOnMainSync(()->AndroidAudioHub.logout(c));}catch(Exception ignored){}}
        finish(status,result);
    }
}
