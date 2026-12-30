package id.min4.bellofflinepilot;
import java.io.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** Exercises exact native Java policy, using persisted binary state in an actual filesystem.
 * The Android app uses SQLite instead; JVM result does not prove Android AlarmManager. */
public final class OfflineJvmCheck {
    static Properties v=new Properties();static int count=0;static final long BASE=100000L;
    static String p(String k){return v.getProperty(k);}
    static long n(String k){return Long.parseLong(p(k));}
    static LocalGate.Time t(long wall){return new LocalGate.Time(wall,BASE+wall-n("now"),8);}
    static final class DiskStore implements LocalGate.Store {
        final Path file;DiskStore(Path f){file=f;}
        public <T>T tx(Function<LocalGate.State,T> work){
            synchronized(DiskStore.class){
                try{
                    LocalGate.State s=LocalGate.State.decode(Files.exists(file)?Files.readAllBytes(file):null);
                    T r=work.apply(s);Path tmp=file.resolveSibling(file.getFileName()+".tmp");
                    Files.write(tmp,s.encode(),StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING);
                    try(FileChannel ch=FileChannel.open(tmp,StandardOpenOption.WRITE)){ch.force(true);}
                    Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);return r;
                }catch(IOException e){throw new IllegalStateException(e);}
            }
        }
    }
    static Path root;
    static Path path(String name){return root.resolve(name+".bin");}
    static LocalGate fresh(String name){LocalGate g=new LocalGate(new DiskStore(path(name)));g.bind(p("device"),p("account"),p("session"),p("key"));g.enabled(true);return g;}
    static String install(LocalGate g,String k,long wall){return g.install(p(k+"Payload"),p(k+"Sig"),t(wall));}
    static Lease lease(String k)throws Exception{return Lease.verify(p(k+"Payload"),p(k+"Sig"),p("key"));}
    static void eq(Object actual,Object expected){if(!Objects.equals(actual,expected))throw new AssertionError("actual "+actual+" expected "+expected);}
    static void yes(boolean yes){if(!yes)throw new AssertionError("expected true");}
    static void pass(String s){System.out.println("PASS "+s);count++;}
    static String claim(LocalGate g,Lease l,long at,LocalGate.Time t){return g.claim(l.digest,at,t,true,true).reason;}
    public static void main(String[] args)throws Exception{
        try(InputStream in=Files.newInputStream(Path.of(args[0]))){v.load(in);}
        root=Files.createTempDirectory("min4-jvm-ledger-");
        try{
            long now=n("now"),due=n("due");Lease l1=lease("one"),l2=lease("two"),holiday=lease("holiday"),restore=lease("restored"),renew=lease("lateRenew"),br=lease("breaks");
            eq(l1.events.size(),1);eq(l1.events.get(0).at,due);eq(l1.expires-now,3600000L);eq(holiday.events.size(),0);eq(br.events.size(),2);pass("Node ECDSA fixture issuer -> actual Java verifier, correct personal/break events, 60-minute cap");
            LocalGate g=fresh("basic");eq(install(g,"one",now),"INSTALLED");eq(g.armable(t(now)).size(),1);eq(g.armable(t(now)).get(0).elapsedAt,BASE+due-now);pass("Local schedule calculates monotonic wake-up, no network or token fetch");
            eq(install(g,"one",now+1000),"UNCHANGED");eq(install(g,"one",now+60000),"UNCHANGED");eq(g.armable(t(now+60000)).get(0).elapsedAt,BASE+due-now);pass("Repeated identical lease does not reset elapsed anchor");
            eq(claim(g,l1,due,t(due-1)),"EARLY");eq(claim(g,l1,due,t(due)),"DRY_RUN_TONE");eq(claim(g,l1,due,t(due+1)),"DUPLICATE");pass("Early gate rejects; one on-time local claim; duplicates rejected");
            LocalGate reopened=new LocalGate(new DiskStore(path("basic")));eq(claim(reopened,l1,due,t(due+2)),"DUPLICATE");eq(reopened.claims(),1);pass("Actual filesystem close/reopen preserves claimed event");
            LocalGate late=fresh("late");install(late,"one",now);eq(claim(late,l1,due,t(due+78171)),"LATE");eq(late.claims(),0);pass("78.171s prior late case suppressed (does not fix OS alarm delivery)");
            LocalGate edge=fresh("edge");install(edge,"one",now);eq(claim(edge,l1,due,t(due+10000)),"DRY_RUN_TONE");LocalGate edge2=fresh("edge2");install(edge2,"one",now);eq(claim(edge2,l1,due,t(due+10001)),"LATE");pass("10s late upper bound inclusive, >10s silent");
            LocalGate expired=fresh("expired");install(expired,"one",now);eq(claim(expired,l1,due,t(l1.expires)),"LEASE_EXPIRED");pass("Offline lease expires; no bell allowed afterwards");
            LocalGate reboot=fresh("reboot");install(reboot,"one",now);eq(claim(reboot,l1,due,new LocalGate.Time(due,100,9)),"CLOCK_OR_BOOT_CHANGED");eq(install(reboot,"one",now),"REPLAY_OR_CONFLICT");pass("Reboot blocks old lease; cannot reactivate replay");
            LocalGate drift=fresh("drift");install(drift,"one",now);eq(claim(drift,l1,due,new LocalGate.Time(due,t(due).elapsed-5000,8)),"CLOCK_OR_BOOT_CHANGED");pass("Manual wall-clock drift blocked");
            LocalGate unknown=fresh("unknown");eq(unknown.install(p("onePayload"),p("oneSig"),new LocalGate.Time(now,BASE,-1)),"BINDING_OR_DISABLED");pass("Unknown boot identity refuses install");
            LocalGate stale=fresh("stale");install(stale,"one",now);install(stale,"two",now);eq(install(stale,"one",now),"ROLLBACK");eq(claim(stale,l1,due,t(due)),"STALE_LEASE");eq(claim(stale,l2,due,t(due)),"DRY_RUN_TONE");pass("New revision supersedes pending old alarm; rollback not accepted");
            LocalGate changed=fresh("changed");install(changed,"one",now);eq(install(changed,"holiday",now),"INSTALLED");eq(changed.armable(t(now)).size(),0);eq(claim(changed,l1,due,t(due)),"STALE_LEASE");eq(install(changed,"restored",now),"INSTALLED");eq(claim(changed,restore,due,t(due)),"DRY_RUN_TONE");pass("Signed empty holiday cancels pending events; fresh revision restores only new event");
            LocalGate afterClaim=fresh("after");install(afterClaim,"one",now);eq(claim(afterClaim,l1,due,t(due)),"DRY_RUN_TONE");eq(install(afterClaim,"lateRenew",due+100),"INSTALLED");
            eq(claim(afterClaim,renew,due,t(due+100)),"DUPLICATE");pass("New generation still shares date/account/time dedup ledger");
            LocalGate other=fresh("other");eq(install(other,"other",now),"BINDING_OR_DISABLED");yes(other.armable(t(now)).isEmpty());pass("Another account/device/session cannot use signed personal grant");
            LocalGate tamper=fresh("tamper");install(tamper,"one",now);String altered=p("onePayload");altered=(altered.charAt(0)=='A'?"B":"A")+altered.substring(1);eq(tamper.install(altered,p("oneSig"),t(now)),"SIGNATURE_OR_FORMAT_INVALID");eq(install(tamper,"one",now),"REPLAY_OR_CONFLICT");pass("Tampered lease fails closed; prior generation cannot silently reactivate");
            LocalGate logout=fresh("logout");install(logout,"one",now);logout.logout();eq(claim(logout,l1,due,t(due)),"NO_LEASE");try{logout.bind(p("device"),p("account"),p("session"),p("key"));throw new AssertionError("rebind old session");}catch(IllegalStateException expected){}pass("Local logout invalidates alarms and retires session");
            LocalGate off=fresh("off");install(off,"one",now);off.enabled(false);off.enabled(true);eq(install(off,"one",now),"REPLAY_OR_CONFLICT");eq(claim(off,l1,due,t(due)),"NO_LEASE");pass("Local OFF cannot resurrect previous lease when turned back ON");
            LocalGate silent=fresh("silent");install(silent,"one",now);LocalGate.Decision d=silent.claim(l1.digest,due,t(due),false,true);yes(d.eligible&&!d.wouldSound);eq(claim(silent,l1,due,t(due)),"DUPLICATE");pass("Silent/DND policy consumes event without sound or later replay");
            LocalGate personal=fresh("personal");install(personal,"one",now);yes(!personal.claim(l1.digest,due,t(due),true,false).wouldSound);pass("Personal opt-out prevents tone");
            LocalGate concurrent=fresh("concur");install(concurrent,"one",now);ExecutorService es=Executors.newFixedThreadPool(8);
            try{List<Future<String>> jobs=new ArrayList<>();for(int k=0;k<12;k++)jobs.add(es.submit(()->claim(concurrent,l1,due,t(due))));int wins=0;for(Future<String> job:jobs)if(job.get().equals("DRY_RUN_TONE"))wins++;eq(wins,1);eq(concurrent.claims(),1);}finally{es.shutdownNow();}pass("12 concurrent local claims one persisted grant");
            LocalGate breaks=fresh("breaks");eq(install(breaks,"breaks",n("renewNow")),"INSTALLED");eq(claim(breaks,br,n("break1"),t(n("break1"))),"DRY_RUN_TONE");eq(claim(breaks,br,n("break2"),t(n("break2"))),"DRY_RUN_TONE");pass("Both break boundaries in fresh valid lease, each once");
            LocalGate delayed=fresh("delayed");eq(install(delayed,"one",now+6000),"INSTALL_TIME_INVALID");pass("Delayed/stale first receipt beyond trusted issue-time skew refused");
            System.out.println("TOTAL "+count+" actual Java offline gate checks PASS; real signed Node/SQLite vectors; file-backed JVM ledger; no audio/Android device");
        }finally{try(java.util.stream.Stream<Path> files=Files.walk(root)){for(Path x:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(x);}}
    }
}
