package id.min4.bellphysicalpilot;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** Runs exact candidate gate/controller Java, with real ECDSA signatures and file-backed
 * transaction state; mock alarm platform. Does not claim Android SDK/SQLite execution. */
public final class UnifiedJvmCheck {
    static final String DEVICE="TEST-ANDROID",ACCOUNT="TEST-GR-A",SESSION="test-session";
    static final long NOW=Instant.parse("2027-01-04T00:00:01Z").toEpochMilli(),A=NOW-1000+600000,B=A+1800000,C=B+600000,EL=1000000L,BOOT=7;
    static final String OK="DRY_RUN_SILENT";
    static KeyPair kp; static String pin;static Path root;static int pass;
    static UnifiedGate.Time t(long wall){return new UnifiedGate.Time(wall,EL+wall-NOW,BOOT);}
    static String b64(byte[] data){return Base64.getUrlEncoder().withoutPadding().encodeToString(data);}
    static String[] signed(String session,long generation,long issued,long... due)throws Exception{
        List<String> p=new ArrayList<>(Arrays.asList("MIN4-OFFLINE-TEST-V1",DEVICE,ACCOUNT,session,""+generation,""+issued,""+(issued+3600000L),Lease.date(issued),"dummy-r"+generation,"1",""+due.length));
        for(long x:due)p.add(x+"|"+(x+10000)+"|PERGANTIAN_JAM");
        byte[] raw=String.join("\n",p).getBytes(StandardCharsets.UTF_8);
        Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(kp.getPrivate());sig.update(raw);
        return new String[]{b64(raw),b64(sig.sign())};
    }
    static class DiskStore implements UnifiedGate.Store {
        final Path f;
        DiskStore(Path f){this.f=f;}
        public <T>T tx(Function<UnifiedGate.State,T> work){
            synchronized(DiskStore.class){
                try{
                    UnifiedGate.State s=UnifiedGate.State.decode(Files.exists(f)?Files.readAllBytes(f):null);
                    T r=work.apply(s);Path tmp=f.resolveSibling(f.getFileName()+".tmp");
                    Files.write(tmp,s.encode(),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
                    try(FileChannel ch=FileChannel.open(tmp,StandardOpenOption.WRITE)){ch.force(true);}
                    Files.move(tmp,f,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);return r;
                }catch(IOException e){throw new IllegalStateException(e);}
            }
        }
    }
    static final class FaultStore implements UnifiedGate.Store {
        final DiskStore actual;boolean failAfterCommit=false,failReadback=false,failReadbackAfterCommit=false;
        FaultStore(DiskStore s){actual=s;}
        public <T>T tx(Function<UnifiedGate.State,T> fn){
            if(failReadback){failReadback=false;throw new IllegalStateException("simulated temporarily unreadable DB");}
            T r=actual.tx(fn);
            if(failAfterCommit&&"COMMITTED".equals(r)){failAfterCommit=false;if(failReadbackAfterCommit)failReadback=true;throw new IllegalStateException("simulated lost commit response");}
            return r;
        }
    }
    static final class Platform implements AlarmController.Platform {
        long wall=NOW;boolean permission=true,failRecord=false,failCancel=false,revokeWhenArmed=false,lateWhenArmed=false;
        int failAt=-1,arms;
        final Map<String,UnifiedGate.Ticket> scheduled=new HashMap<>(),ledger=new HashMap<>();
        String key(UnifiedGate.Ticket x){return x.engine+"|"+x.epoch+"|"+x.at+"|"+x.digest;}
        public UnifiedGate.Time now(){return t(wall);}
        public boolean exactAllowed(){return permission;}
        public void recordStage(List<UnifiedGate.Ticket> xs){if(failRecord)throw new IllegalStateException("ledger");for(var x:xs)ledger.put(key(x),x);}
        public void arm(UnifiedGate.Ticket x){if(!permission||++arms==failAt)throw new IllegalStateException("alarm");scheduled.put(key(x),x);if(revokeWhenArmed)permission=false;if(lateWhenArmed)wall=x.at;}
        public void cancelEpoch(long e){if(failCancel)throw new IllegalStateException("cancel");scheduled.values().removeIf(x->x.epoch==e);ledger.values().removeIf(x->x.epoch==e);}
        public void cancelExcept(long e){if(failCancel)throw new IllegalStateException("cancel");scheduled.values().removeIf(x->x.epoch!=e);ledger.values().removeIf(x->x.epoch!=e);}
        public void cancelAll(){if(failCancel)throw new IllegalStateException("cancel");scheduled.clear();ledger.clear();}
        UnifiedGate.Ticket one(UnifiedGate.Engine e,long at){return scheduled.values().stream().filter(x->x.engine==e&&x.at==at).findFirst().orElseThrow();}
        boolean hasEpoch(long e){return scheduled.values().stream().anyMatch(x->x.epoch==e);}
    }
    static final class Env {
        final DiskStore disk;final UnifiedGate g;final Platform p=new Platform();final AlarmController ctl;
        Env(String name,long... due)throws Exception{disk=new DiskStore(root.resolve(name+".bin"));g=new UnifiedGate(disk);ctl=new AlarmController(g,p);g.bind(DEVICE,ACCOUNT,SESSION,pin);g.enabled(true);install(g,SESSION,1,NOW,due);}
        void legacy(){eq(ctl.activate(UnifiedGate.Engine.LEGACY),"COMMITTED");}
        void v3(){eq(ctl.activate(UnifiedGate.Engine.V3),"COMMITTED");}
    }
    static void install(UnifiedGate g,String s,long gen,long now,long... due)throws Exception{String[] l=signed(s,gen,now,due);eq(g.install(l[0],l[1],t(now)),"INSTALLED");}
    static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError("actual="+a+" expected="+b);}
    static void yes(boolean v){if(!v)throw new AssertionError("expected true");}
    static void ok(String s){System.out.println("PASS "+s);pass++;}
    static String recv(UnifiedGate g,UnifiedGate.Ticket x,long wall){return g.claim(x,t(wall),false,false).reason;}
    public static void main(String[] args)throws Exception{
      KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"));kp=gen.generateKeyPair();pin=b64(kp.getPublic().getEncoded());
      root=Files.createTempDirectory("min4-unified-test-");
      try{
        Env e=new Env("core",A,B,C);eq(e.g.view().owner,UnifiedGate.Engine.LEGACY);e.legacy();
        var oldA=e.p.one(UnifiedGate.Engine.LEGACY,A);var oldB=e.p.one(UnifiedGate.Engine.LEGACY,B);
        eq(recv(e.g,oldA,A-1),"EARLY");eq(recv(e.g,oldA,A),OK);eq(recv(e.g,oldA,A+1),"DUPLICATE");ok("Legacy default, signed grant, early gate and persistent one claim");
        e.p.wall=A+1000;e.v3();eq(e.g.view().owner,UnifiedGate.Engine.V3);yes(!e.p.hasEpoch(oldA.epoch));eq(e.g.view().claims,1);ok("Two-phase switch: legacy owner changes only after target alarms staged; prior claim kept");
        var newB=e.p.one(UnifiedGate.Engine.V3,B);
        eq(recv(e.g,oldB,B),"STALE_EPOCH");eq(recv(e.g,newB,B),OK);eq(recv(e.g,newB,B+1),"DUPLICATE");eq(e.g.view().claims,2);ok("Old queued and new callback at same boundary: exactly one claim");
        var reopened=new UnifiedGate(new DiskStore(e.disk.f));eq(reopened.view().owner,UnifiedGate.Engine.V3);eq(recv(reopened,newB,B+1),"DUPLICATE");ok("File-backed owner, epoch and claim persist after reopen");
        e.p.wall=B+1000;var oldC=e.p.one(UnifiedGate.Engine.V3,C);e.legacy();var freshC=e.p.one(UnifiedGate.Engine.LEGACY,C);eq(recv(e.g,oldC,C),"STALE_EPOCH");eq(recv(e.g,freshC,C),OK);eq(e.g.view().claims,3);ok("Explicit rollback suppresses stale V3 callback, no duplicate");
        Env denied=new Env("denied",A,B);denied.legacy();long legacyEpoch=denied.g.view().epoch;denied.p.permission=false;
        eq(denied.ctl.activate(UnifiedGate.Engine.V3),"EXACT_PERMISSION_REQUIRED");eq(denied.g.view().epoch,legacyEpoch);yes(denied.p.hasEpoch(legacyEpoch));ok("Permission denied before stage retains legacy owner and registered alarms");
        Env fail=new Env("arm-fail",A,B);fail.legacy();long ep=fail.g.view().epoch;fail.p.failAt=fail.p.arms+2;
        eq(fail.ctl.activate(UnifiedGate.Engine.V3),"ARM_FAILED");eq(fail.g.view().epoch,ep);eq(fail.p.scheduled.size(),2);yes(fail.p.hasEpoch(ep));ok("Partial OS registration failure removes only staged target; old alarms retained");
        Env record=new Env("ledger-fail",A,B);record.legacy();record.p.failRecord=true;
        eq(record.ctl.activate(UnifiedGate.Engine.V3),"ARM_FAILED");eq(record.g.view().owner,UnifiedGate.Engine.LEGACY);eq(record.p.scheduled.size(),2);ok("Ledger write failure prevents target registration and ownership commit");
        Env revoke=new Env("revoke",A);revoke.legacy();long rev=revoke.g.view().epoch;revoke.p.revokeWhenArmed=true;
        eq(revoke.ctl.activate(UnifiedGate.Engine.V3),"EXACT_PERMISSION_REQUIRED");eq(revoke.g.view().epoch,rev);yes(revoke.p.hasEpoch(rev));ok("Permission revoked after stage prevents commit and keeps owner");
        Env near=new Env("near",A);near.legacy();near.p.wall=A-4000;
        eq(near.ctl.activate(UnifiedGate.Engine.V3),"SWITCH_TOO_CLOSE");eq(near.g.view().owner,UnifiedGate.Engine.LEGACY);ok("Switch refused within five seconds of unclaimed due alarm");
        Env late=new Env("late-switch",A);late.legacy();late.p.lateWhenArmed=true;
        eq(late.ctl.activate(UnifiedGate.Engine.V3),"SWITCH_TOO_CLOSE");eq(late.g.view().owner,UnifiedGate.Engine.LEGACY);ok("Boundary rechecked immediately before ownership commit");
        Env crash=new Env("crashbefore",A,B);crash.legacy();var stale=crash.p.one(UnifiedGate.Engine.LEGACY,A);
        var staged=crash.g.prepare(UnifiedGate.Engine.V3,t(NOW),true);crash.p.recordStage(staged.tickets);for(var x:staged.tickets)crash.p.arm(x);
        var candidateA=staged.tickets.get(0);var recovered=new UnifiedGate(new DiskStore(crash.disk.f));
        eq(recv(recovered,candidateA,A),"STALE_EPOCH");eq(recv(recovered,stale,A),OK);ok("Simulated process stop before commit: staged callback blocked, old owner still eligible");
        Env cleanup=new Env("cleanup",A);cleanup.legacy();var staleCleanup=cleanup.p.one(UnifiedGate.Engine.LEGACY,A);cleanup.p.failCancel=true;
        eq(cleanup.ctl.activate(UnifiedGate.Engine.V3),"COMMITTED_STALE_CLEANUP_PENDING");var only=cleanup.p.one(UnifiedGate.Engine.V3,A);
        yes(cleanup.p.hasEpoch(staleCleanup.epoch));eq(recv(cleanup.g,staleCleanup,A),"STALE_EPOCH");eq(recv(cleanup.g,only,A),OK);ok("Simulated crash/cancel failure after commit: both OS alarms remain, only new owner grants");
        Env race=new Env("race",A);race.legacy();var ra=race.p.one(UnifiedGate.Engine.LEGACY,A);race.v3();var rb=race.p.one(UnifiedGate.Engine.V3,A);
        ExecutorService es=Executors.newFixedThreadPool(8);try{List<Future<Boolean>> fs=new ArrayList<>();for(int n=0;n<24;n++){final var x=n%2==0?ra:rb;fs.add(es.submit(()->new UnifiedGate(new DiskStore(race.disk.f)).claim(x,t(A),false,false).eligible));}
        int wins=0;for(var f:fs)if(f.get())wins++;eq(wins,1);eq(race.g.view().claims,1);}finally{es.shutdownNow();}ok("24 concurrent receiver attempts from both engines: one durable grant");
        Env supersede=new Env("supersede",A);supersede.legacy();var one=supersede.g.prepare(UnifiedGate.Engine.V3,t(NOW),true);var two=supersede.g.prepare(UnifiedGate.Engine.V3,t(NOW),true);
        yes(two.epoch>one.epoch);eq(supersede.g.commit(one,t(NOW),true),"STALE_PLAN");eq(supersede.g.commit(two,t(NOW),true),"COMMITTED");
        eq(recv(supersede.g,one.tickets.get(0),A),"STALE_EPOCH");eq(recv(supersede.g,two.tickets.get(0),A),OK);ok("Superseded preparation cannot commit or deliver under reused epoch");
        Env revision=new Env("revision",A,B);revision.legacy();var r0=revision.p.one(UnifiedGate.Engine.LEGACY,A);var rplan=revision.g.prepare(UnifiedGate.Engine.V3,t(NOW),true);
        install(revision.g,SESSION,2,NOW,B);eq(revision.g.commit(rplan,t(NOW),true),"STALE_PLAN");eq(recv(revision.g,r0,A),"STALE_LEASE");ok("New signed revision invalidates prior staged grant and queued alarm");
        Env holiday=new Env("holiday",A);holiday.legacy();var h0=holiday.p.one(UnifiedGate.Engine.LEGACY,A);install(holiday.g,SESSION,2,NOW);
        holiday.v3();eq(holiday.p.scheduled.size(),0);eq(recv(holiday.g,h0,A),"STALE_EPOCH");eq(holiday.g.view().claims,0);ok("Signed empty holiday plan arms nothing and stale callback suppressed");
        Env noGrant=new Env("nogrant",A);noGrant.legacy();var ng=noGrant.p.one(UnifiedGate.Engine.LEGACY,A);noGrant.g.invalidate();eq(noGrant.ctl.activate(UnifiedGate.Engine.V3),"NO_LEASE");eq(recv(noGrant.g,ng,A),"NO_LEASE");ok("No valid grant: fail closed, no auto fallback or claim");
        Env auth=new Env("auth",A);auth.legacy();var legit=auth.p.one(UnifiedGate.Engine.LEGACY,A);
        var wrong=new UnifiedGate.Ticket(UnifiedGate.Engine.V3,legit.epoch,legit.account,legit.session,legit.digest,legit.at,legit.elapsedAt);
        eq(recv(auth.g,wrong,A),"NOT_OWNER");
        var other=new UnifiedGate.Ticket(legit.engine,legit.epoch,"TEST-GR-B",legit.session,legit.digest,legit.at,legit.elapsedAt);
        eq(recv(auth.g,other,A),"SESSION_INVALID");ok("Forged source and wrong account blocked");
        var forgedTime=new UnifiedGate.Ticket(legit.engine,legit.epoch,legit.account,legit.session,legit.digest,legit.at,legit.elapsedAt+1);
        eq(recv(auth.g,forgedTime,A),"TICKET_TIME_MISMATCH");eq(recv(auth.g,legit,A+10001),"LATE");ok("Forged monotonic time and >10 second late callback rejected");
        Env reboot=new Env("reboot",A);reboot.legacy();var boot=reboot.p.one(UnifiedGate.Engine.LEGACY,A);
        eq(reboot.g.claim(boot,new UnifiedGate.Time(A,EL+A-NOW,8),false,false).reason,"CLOCK_OR_BOOT_CHANGED");eq(recv(reboot.g,boot,A),"NO_LEASE");ok("Reboot changes trusted boot identity and blocks old signed lease");
        Env drift=new Env("drift",A);drift.legacy();var dt=drift.p.one(UnifiedGate.Engine.LEGACY,A);eq(drift.g.claim(dt,new UnifiedGate.Time(A,EL+A-NOW-5000,BOOT),false,false).reason,"CLOCK_OR_BOOT_CHANGED");ok("Wall/elapsed drift suppresses delivery");
        Env tamper=new Env("tamper",A);tamper.legacy();var mt=tamper.p.one(UnifiedGate.Engine.LEGACY,A);var sig=signed(SESSION,2,NOW,A);String altered=(sig[0].charAt(0)=='A'?"B":"A")+sig[0].substring(1);
        eq(tamper.g.install(altered,sig[1],t(NOW)),"SIGNATURE_OR_FORMAT_INVALID");eq(recv(tamper.g,mt,A),"NO_LEASE");ok("Tampered ECDSA envelope fails closed");
        Env log=new Env("logout",A);log.legacy();var l0=log.p.one(UnifiedGate.Engine.LEGACY,A);log.p.failCancel=true;
        eq(log.ctl.logout(),"LOGOUT_CLEANUP_PENDING");eq(recv(log.g,l0,A),"SESSION_INVALID");log.g.bind(DEVICE,ACCOUNT,"new-session",pin);log.g.enabled(true);install(log.g,"new-session",2,NOW,A);
        log.p.failCancel=false;log.v3();eq(recv(log.g,l0,A),"SESSION_INVALID");eq(recv(log.g,log.p.one(UnifiedGate.Engine.V3,A),A),OK);ok("Logout revokes pending old callback before cancellation; new session cannot reuse old ticket");
        Env lost=new Env("lost",A);lost.legacy();FaultStore fs=new FaultStore(lost.disk);UnifiedGate ug=new UnifiedGate(fs);AlarmController ctl=new AlarmController(ug,lost.p);
        fs.failAfterCommit=true;eq(ctl.activate(UnifiedGate.Engine.V3),"COMMITTED");eq(ug.view().owner,UnifiedGate.Engine.V3);ok("Lost commit response readback detects committed owner before cleanup");
        Env unknown=new Env("unknown-commit",A);unknown.legacy();var oldUnknown=unknown.p.one(UnifiedGate.Engine.LEGACY,A);FaultStore fs2=new FaultStore(unknown.disk);UnifiedGate ug2=new UnifiedGate(fs2);AlarmController ctl2=new AlarmController(ug2,unknown.p);
        fs2.failAfterCommit=true;fs2.failReadbackAfterCommit=true;eq(ctl2.activate(UnifiedGate.Engine.V3),"COMMIT_UNKNOWN_NO_CANCEL");yes(unknown.p.hasEpoch(oldUnknown.epoch));var newUnknown=unknown.p.one(UnifiedGate.Engine.V3,A);eq(recv(ug2,oldUnknown,A),"STALE_EPOCH");eq(recv(ug2,newUnknown,A),OK);ok("Unknown commit plus unreadable DB retains both alarm sets; durable owner still gates stale callback");
        Env changed=new Env("changed-plan",A,B);changed.legacy();var firstOld=changed.p.one(UnifiedGate.Engine.LEGACY,A);var planned=changed.g.prepare(UnifiedGate.Engine.V3,t(NOW),true);eq(recv(changed.g,firstOld,A),OK);eq(changed.g.commit(planned,t(A+1000),true),"PLAN_CHANGED");eq(changed.g.view().owner,UnifiedGate.Engine.LEGACY);eq(changed.g.view().claims,1);ok("Legacy claim during a delayed handover invalidates changed target plan, not duplicate");
        Env corrupt=new Env("corrupt",A);corrupt.legacy();Files.write(corrupt.disk.f,new byte[]{1,2,3});
        try{corrupt.g.view();throw new AssertionError("bad state read");}catch(IllegalStateException expected){}ok("Corrupted state refused instead of auto resetting to legacy");
        System.out.println("TOTAL "+pass+" Java native ownership/controller checks PASS (ECDSA + file-backed transactional model + mock alarms; no Android/physical audio).");
      }finally{try(var files=Files.walk(root)){for(Path f:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(f);}}
    }
}
