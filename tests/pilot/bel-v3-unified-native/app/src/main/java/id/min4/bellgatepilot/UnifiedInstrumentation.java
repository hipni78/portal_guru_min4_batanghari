package id.min4.bellgatepilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/** Future CI emulator-only integration test. No actual audio, network or teacher account. */
public final class UnifiedInstrumentation extends Instrumentation {
    private static final String DEVICE="TEST-DEVICE-ANDROID",ACCOUNT="TEST-GR-A",SESSION="test-native-cutover";
    private Bundle args;
    @Override public void onCreate(Bundle a){super.onCreate(a);args=a;start();}
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    private static void eq(Object v,Object expected,String name){check(Objects.equals(v,expected),name+": "+v+" != "+expected);}
    private static String b64(byte[] p){return Base64.getUrlEncoder().withoutPadding().encodeToString(p);}
    private static String[] lease(KeyPair kp,long issued,long first,long second)throws Exception{
        long end=Math.min(issued+3600000L,Instant.ofEpochMilli(issued).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
        check(second+10000L<end,"Not enough remaining time before WIB midnight");
        String body=String.join("\n","MIN4-OFFLINE-TEST-V1",DEVICE,ACCOUNT,SESSION,"1",""+issued,""+end,Lease.date(issued),"integration-r1","1","2",first+"|"+(first+10000)+"|PERGANTIAN_JAM",second+"|"+(second+10000)+"|ISTIRAHAT_1");
        byte[] plain=body.getBytes(StandardCharsets.UTF_8);Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(kp.getPrivate());s.update(plain);
        return new String[]{b64(plain),b64(s.sign())};
    }
    private static String prefKey(UnifiedGate.Ticket t){return t.engine.name()+"-"+t.epoch+"-"+t.at+"-";}
    private static UnifiedGate.Ticket ticket(UnifiedGate.Engine e,long epoch,String digest,long at,UnifiedGate.Time anchor){
        return new UnifiedGate.Ticket(e,epoch,ACCOUNT,SESSION,digest,at,anchor.elapsed+at-anchor.wall);
    }
    private void emit(String text){Bundle b=new Bundle();b.putString("stream",text+"\n");sendStatus(0,b);}
    private static void awaitReceipts(Context c,UnifiedGate.Ticket stale,UnifiedGate.Ticket owner)throws Exception{
        SharedPreferences p=c.getSharedPreferences(UnifiedReceiver.RESULT,Context.MODE_PRIVATE);
        String x=prefKey(stale),y=prefKey(owner);
        long wait=SystemClock.elapsedRealtime()+Math.max(0,owner.at-System.currentTimeMillis())+25000L;
        while((p.getInt(x+"receipts",0)<1||p.getInt(y+"receipts",0)<1)&&SystemClock.elapsedRealtime()<wait)SystemClock.sleep(100);
        check(p.getInt(x+"receipts",0)>=1&&p.getInt(y+"receipts",0)>=1,"Both actual PendingIntent receipts required; no synthetic pass");
        eq(p.getInt(x+"allowed",0),0,"Stale allowed");eq(p.getString(x+"last",""),"STALE_EPOCH","Stale reason");
        eq(p.getInt(y+"allowed",0),1,"Owner grants");eq(p.getString(y+"last",""),"DRY_RUN_SILENT","Owner result");
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int status=Activity.RESULT_CANCELED;Context c=getTargetContext();boolean safe=false;
        try{
            String identity=(Build.FINGERPRINT+" "+Build.MODEL+" "+Build.PRODUCT+" "+Build.HARDWARE).toLowerCase(Locale.ROOT);
            check(args!=null&&"yes".equals(args.getString("allowEmulator"))&&(identity.contains("generic")||identity.contains("emulator")||identity.contains("sdk_gphone")||identity.contains("ranchu")||identity.contains("goldfish")),"Emulator-only guard");
            safe=true;
            UnifiedScheduler.AndroidPlatform os=new UnifiedScheduler.AndroidPlatform(c);check(os.exactAllowed(),"Exact permission unavailable");
            PowerManager power=c.getSystemService(PowerManager.class);check(power!=null&&power.isInteractive()&&!power.isDeviceIdleMode(),"This integration scenario requires screen on and no forced Doze; endurance is a separate test");
            os.cancelAll();c.deleteDatabase("min4_bell_gate_test_only.db");
            check(c.getSharedPreferences(UnifiedReceiver.RESULT,Context.MODE_PRIVATE).edit().clear().commit(),"Evidence reset");
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair kp=gen.generateKeyPair();
            UnifiedGate.Time anchor=UnifiedScheduler.now(c);check(anchor.boot>=0,"Unknown boot");
            long first=(anchor.wall/60000+1)*60000;if(first-anchor.wall<30000)first+=60000;long second=first+180000;
            String pin=b64(kp.getPublic().getEncoded());String[] signed=lease(kp,anchor.wall,first,second);Lease verified=Lease.verify(signed[0],signed[1],pin);
            try(SqliteStore db=new SqliteStore(c)){
                UnifiedGate gate=new UnifiedGate(db);gate.bind(DEVICE,ACCOUNT,SESSION,pin);gate.enabled(true);eq(gate.install(signed[0],signed[1],anchor),"INSTALLED","Install");
            }
            eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.LEGACY),"COMMITTED","Initial legacy");
            long eOld;try(SqliteStore db=new SqliteStore(c)){eOld=new UnifiedGate(db).view().epoch;}
            eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.V3),"COMMITTED","Cutover");
            long eNew;try(SqliteStore db=new SqliteStore(c)){eNew=new UnifiedGate(db).view().epoch;}
            check(eNew>eOld,"Epoch advanced");
            UnifiedGate.Ticket staleA=ticket(UnifiedGate.Engine.LEGACY,eOld,verified.digest,first,anchor);
            UnifiedGate.Ticket goodA=ticket(UnifiedGate.Engine.V3,eNew,verified.digest,first,anchor);
            // Deliberately re-arm a cancelled old identity ONLY in emulator instrumentation:
            // proves the receiver remains safe even if stale callbacks survive cancellation.
            os.recordStage(Collections.singletonList(staleA));os.arm(staleA);
            emit("ANDROID_CUTOVER_ARMED first="+first+" old_epoch="+eOld+" new_epoch="+eNew);
            awaitReceipts(c,staleA,goodA);
            try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().claims,1,"Durable first claim");}
            emit("ANDROID_CUTOVER_OBSERVED old_grants=0 v3_grants=1 persisted_claims=1");
            eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.LEGACY),"COMMITTED","Explicit rollback");
            long eBack;try(SqliteStore db=new SqliteStore(c)){eBack=new UnifiedGate(db).view().epoch;}
            check(eBack>eNew,"Rollback epoch advanced");
            UnifiedGate.Ticket staleB=ticket(UnifiedGate.Engine.V3,eNew,verified.digest,second,anchor);
            UnifiedGate.Ticket goodB=ticket(UnifiedGate.Engine.LEGACY,eBack,verified.digest,second,anchor);
            os.recordStage(Collections.singletonList(staleB));os.arm(staleB);
            emit("ANDROID_ROLLBACK_ARMED second="+second+" old_epoch="+eNew+" new_epoch="+eBack);
            awaitReceipts(c,staleB,goodB);
            try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().claims,2,"Durable second claim");}
            emit("ANDROID_ROLLBACK_OBSERVED v3_grants=0 legacy_grants=1 persisted_claims=2");
            eq(UnifiedScheduler.logout(c),"LOGOUT","Cleanup");
            emit("PASS_ANDROID_UNIFIED_CUTOVER: two actual collision pairs; only current engine claims; actual SQLite; no audio or physical device.");
            result.putString("stream","PASS_ANDROID_UNIFIED_CUTOVER\n");status=Activity.RESULT_OK;
        }catch(Throwable e){emit("FAIL_ANDROID_UNIFIED_CUTOVER: "+e);result.putString("stream","FAIL_ANDROID_UNIFIED_CUTOVER: "+e+"\n");}
        finally{if(safe)try{UnifiedScheduler.logout(c);}catch(Exception ignored){}}
        finish(status,result);
    }
}
