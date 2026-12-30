package id.min4.bellgatepilot;
import android.app.*;
import android.content.*;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Compiles actual Android adapter/receiver/instrumentation with handwritten API fakes.
 * This is NOT Android SDK compilation, real SQLite, AlarmManager or device execution. */
public final class AndroidAdapterMockCheck {
    static int count;
    static void yes(boolean v){if(!v)throw new AssertionError();}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError("actual="+a+" expected="+b);}
    static void pass(String s){count++;System.out.println("PASS "+s);}
    static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    public static void main(String[] args)throws Exception{
        Context c=new Context();String device="TEST-MOCK",account="TEST-GR-A",session="mock-session";
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair kp=gen.generateKeyPair();
        UnifiedGate.Time anchor=UnifiedScheduler.now(c);long at=(anchor.wall/60000+2)*60000;
        long expires=anchor.wall+3600000;
        // Avoid dependence on time of day in JVM fixture. Lease must end same WIB date.
        long dayEnd=java.time.Instant.ofEpochMilli(anchor.wall).atOffset(java.time.ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.ofHours(7)).toEpochMilli();
        expires=Math.min(expires,dayEnd);
        if(at+10000>=expires)throw new IllegalStateException("Fixture cannot run near midnight WIB; retry after date rollover");
        String pin=b64(kp.getPublic().getEncoded());
        String body=String.join("\n","MIN4-OFFLINE-TEST-V1",device,account,session,"1",""+anchor.wall,""+expires,Lease.date(anchor.wall),"mock-r1","1","1",at+"|"+(at+10000)+"|PERGANTIAN_JAM");
        byte[] raw=body.getBytes(StandardCharsets.UTF_8);Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(kp.getPrivate());sig.update(raw);String payload=b64(raw),signature=b64(sig.sign());
        Lease l=Lease.verify(payload,signature,pin);
        try(SqliteStore db=new SqliteStore(c)){UnifiedGate g=new UnifiedGate(db);g.bind(device,account,session,pin);g.enabled(true);eq(g.install(payload,signature,anchor),"INSTALLED");}
        eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.LEGACY),"COMMITTED");
        AlarmManager am=c.getSystemService(AlarmManager.class);eq(am.alarms.size(),1);
        PendingIntent oldPi=am.alarms.keySet().iterator().next();UnifiedGate.Ticket old=UnifiedScheduler.ticket(oldPi.intent);eq(old.engine,UnifiedGate.Engine.LEGACY);pass("Actual Android adapter source stages legacy PendingIntent identity on mocks");
        eq(UnifiedScheduler.activate(c,UnifiedGate.Engine.V3),"COMMITTED");eq(am.alarms.size(),1);
        PendingIntent next=am.alarms.keySet().iterator().next();UnifiedGate.Ticket current=UnifiedScheduler.ticket(next.intent);
        eq(current.engine,UnifiedGate.Engine.V3);yes(current.epoch>old.epoch);yes(!oldPi.intent.getData().toString().equals(next.intent.getData().toString()));pass("Distinct immutable PendingIntent identities and old cancellation after commit (mock)");
        UnifiedReceiver receiver=new UnifiedReceiver();receiver.onReceive(c,oldPi.intent);
        String oldKey=old.engine.name()+"-"+old.epoch+"-"+old.at+"-";
        SharedPreferences evidence=c.getSharedPreferences(UnifiedReceiver.RESULT,Context.MODE_PRIVATE);eq(evidence.getString(oldKey+"last",""),"STALE_EPOCH");eq(evidence.getInt(oldKey+"allowed",0),0);pass("Both real-source adapter paths feed same receiver; stale callback rejected through mock Android APIs");
        receiver.onReceive(c,next.intent);String key=current.engine.name()+"-"+current.epoch+"-"+current.at+"-";
        eq(evidence.getString(key+"last",""),"EARLY");eq(evidence.getInt(key+"allowed",0),0);pass("Current source still must pass signed-grant due-time check");
        Intent forged=UnifiedScheduler.intent(c,current).setData(Uri.parse("min4gatetest://alarm/forged"));yes(UnifiedScheduler.ticket(forged)==null);
        receiver.onReceive(c,forged);eq(evidence.getInt(key+"receipts",0),1);pass("Mismatched URI/extras rejected before state/side effect");
        eq(UnifiedScheduler.logout(c),"LOGOUT");eq(am.alarms.size(),0);receiver.onReceive(c,next.intent);
        eq(evidence.getString(key+"last",""),"SESSION_INVALID");eq(evidence.getInt(key+"allowed",0),0);pass("Logout revokes gate before alarm cancellation; pending callback fails");
        try(SqliteStore db=new SqliteStore(c)){eq(new UnifiedGate(db).view().claims,0);}
        System.out.println("TOTAL "+count+" Android adapter API-mock checks PASS. Android SDK/emulator NOT run.");
    }
}
