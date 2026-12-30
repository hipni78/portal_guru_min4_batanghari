package id.min4.bellphysicalpilot;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** Real gate + signed special envelope + arbitration + durable file-backed model.
 * No actual Android/SQLite/FCM/audio in JVM run. */
public final class IntegratedAudioJvmCheck {
 static final String DEVICE="TEST-DEVICE",ACCOUNT="TEST-GR-A",SESSION="test-session";
 static final long NOW=Instant.parse("2027-01-04T00:00:01Z").toEpochMilli(),A=NOW-1000+60000,B=A+180000,EL=100000L;
 static KeyPair kp;static String pin;static Path root;static int count;
 static UnifiedGate.Time t(long w){return new UnifiedGate.Time(w,EL+w-NOW,7);}
 static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
 static String[] sign(KeyPair key,String raw)throws Exception{
  byte[] r=raw.getBytes(StandardCharsets.UTF_8);Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(key.getPrivate());s.update(r);return new String[]{b64(r),b64(s.sign())};
 }
 static String[] lease(String session,long generation,long issued,long... due)throws Exception{
  List<String> p=new ArrayList<>(Arrays.asList("MIN4-OFFLINE-TEST-V1",DEVICE,ACCOUNT,session,""+generation,""+issued,""+(issued+3600000),Lease.date(issued),"dummy-r"+generation,"1",""+due.length));
  for(long x:due)p.add(x+"|"+(x+10000)+"|PERGANTIAN_JAM");return sign(kp,String.join("\n",p));
 }
 static String[] special(String account,String session,String id,long issued,long end,String kind)throws Exception{
  return sign(kp,String.join("\n","MIN4-SPECIAL-DRYRUN-V1",DEVICE,account,session,id,""+issued,""+end,kind));
 }
 static String[] msg(String id,long now,boolean urgent)throws Exception{return special(ACCOUNT,SESSION,id,now-1000,now+298000,urgent?"SPECIAL_URGENT":"SPECIAL_NORMAL");}
 static class Env{
  final UnifiedJvmCheck.DiskStore disk;final UnifiedGate g;final DryRunAudioProbe probe=new DryRunAudioProbe();final AudioHub hub=new AudioHub(probe);final UnifiedGate.Plan plan;
  Env(String name)throws Exception{disk=new UnifiedJvmCheck.DiskStore(root.resolve(name+".bin"));g=new UnifiedGate(disk);g.bind(DEVICE,ACCOUNT,SESSION,pin);g.enabled(true);String[] l=lease(SESSION,1,NOW,A,B);eq(g.install(l[0],l[1],t(NOW)),"INSTALLED");plan=g.prepare(UnifiedGate.Engine.V3,t(NOW),true);eq(g.commit(plan,t(NOW),true),"COMMITTED");}
  AudioHub.Result special(String[] msg,long when,boolean allow){return hub.special(g,msg[0],msg[1],t(when),allow);}
  AudioHub.Result routine(int index,long when,boolean allow){return hub.routine(g,plan.tickets.get(index),t(when),allow);}
 }
 static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError("actual="+a+" expected="+b);}
 static void ok(String s){count++;System.out.println("PASS "+s);}
 public static void main(String[] args)throws Exception{
  KeyPairGenerator k=KeyPairGenerator.getInstance("EC");k.initialize(new ECGenParameterSpec("secp256r1"));kp=k.generateKeyPair();pin=b64(kp.getPublic().getEncoded());
  root=Files.createTempDirectory("min4-audio-gate-");
  try{
   Env e=new Env("actual");var u1=msg("one",NOW,true);var first=e.special(u1,NOW,true);eq(first.claim,"SPECIAL_CLAIMED");eq(first.action,PlaybackArbiter.Action.START);eq(e.hub.activeKind(),PlaybackArbiter.Kind.SPECIAL_URGENT);ok("Signed dummy FCM data is authorized by trusted session and gets one simulated start");
   eq(e.special(u1,NOW+1,true).claim,"SPECIAL_DUPLICATE");eq(e.probe.starts,1);ok("Duplicate FCM event ID is rejected by durable gate before playback");
   var foreign=special("TEST-GR-B",SESSION,"other",NOW-1000,NOW+10000,"SPECIAL_URGENT");eq(e.special(foreign,NOW,true).claim,"SPECIAL_SESSION_INVALID");
   var oldSession=special(ACCOUNT,"former-session","old",NOW-1000,NOW+10000,"SPECIAL_URGENT");eq(e.special(oldSession,NOW,true).claim,"SPECIAL_SESSION_INVALID");ok("Signed wrong account and stale session rejected");
   var tam=msg("tampered",NOW,true);tam[0]=(tam[0].charAt(0)=='A'?"B":"A")+tam[0].substring(1);eq(e.special(tam,NOW,true).claim,"SPECIAL_SIGNATURE_OR_FORMAT_INVALID");ok("Tampered signed payload cannot claim or start audio");
   var expired=special(ACCOUNT,SESSION,"expired",NOW-20000,NOW-1,"SPECIAL_URGENT");eq(e.special(expired,NOW,true).claim,"SPECIAL_TIME_INVALID");var future=special(ACCOUNT,SESSION,"future",NOW+1000,NOW+10000,"SPECIAL_URGENT");eq(e.special(future,NOW,true).claim,"SPECIAL_TIME_INVALID");ok("Expired and early special message rejected");
   var wrongKind=special(ACCOUNT,SESSION,"wrong-kind",NOW-1000,NOW+10000,"ROUTINE");eq(e.special(wrongKind,NOW,true).claim,"SPECIAL_SIGNATURE_OR_FORMAT_INVALID");ok("Dummy signed special envelope cannot forge routine event type");
   var u2=msg("two",NOW+30,true);eq(e.special(u2,NOW+30,true).action,PlaybackArbiter.Action.QUEUE);eq(e.hub.queued(),1);
   var ordinary=msg("normal",NOW+40,false);eq(e.special(ordinary,NOW+40,true).verdict,"URGENT_PROTECTED");eq(e.g.view().specialClaims,3);ok("Second urgent queues; ordinary special cannot interrupt; claims counted separately");
   var skipped=e.routine(0,A,true);eq(skipped.claim,"DRY_RUN_SILENT");eq(skipped.verdict,"URGENT_PROTECTED");eq(e.g.view().claims,1);eq(e.probe.routineStarts,0);eq(e.hub.activeKind(),PlaybackArbiter.Kind.SPECIAL_URGENT);ok("Authenticated routine claim occurs but priority blocks any playback while urgent active");
   eq(e.routine(0,A+1,true).claim,"DUPLICATE");eq(e.probe.routineStarts,0);ok("Skipped routine is consumed, not replayed from duplicate callback");
   var queued=e.hub.complete(e.g,first.generation,t(A+2),true);eq(queued.action,PlaybackArbiter.Action.START);eq(queued.next.id,"two");eq(e.probe.urgentStarts,2);ok("Queued urgent begins after current completion");
   eq(e.hub.complete(e.g,first.generation,t(A+3),true).action,PlaybackArbiter.Action.IGNORE_STALE);eq(e.hub.activeKind(),PlaybackArbiter.Kind.SPECIAL_URGENT);ok("Stale completion generation cannot stop queued urgent");
   eq(e.hub.complete(e.g,queued.generation,t(A+4),true).action,PlaybackArbiter.Action.IDLE);eq(e.hub.activeKind(),null);ok("Completing valid generation releases simulated sink");
   var current=e.routine(1,B,true);eq(current.claim,"DRY_RUN_SILENT");eq(current.action,PlaybackArbiter.Action.START);eq(e.probe.routineStarts,1);ok("Next distinct routine starts after urgent completes");
   var u3=msg("three",B+1,true);var priority=e.special(u3,B+1,true);eq(priority.action,PlaybackArbiter.Action.PREEMPT_START);eq(e.probe.preemptions,1);eq(e.hub.activeKind(),PlaybackArbiter.Kind.SPECIAL_URGENT);ok("New urgent preempts active routine in same hub");
   eq(e.hub.complete(e.g,current.generation,t(B+2),true).action,PlaybackArbiter.Action.IGNORE_STALE);eq(e.hub.activeKind(),PlaybackArbiter.Kind.SPECIAL_URGENT);ok("Routine stale completion cannot stop urgent");
   UnifiedGate reopened=new UnifiedGate(new UnifiedJvmCheck.DiskStore(e.disk.f));eq(reopened.view().claims,2);eq(reopened.view().specialClaims,4);
   eq(reopened.claimSpecial(u3[0],u3[1],t(B+3)).reason,"SPECIAL_DUPLICATE");ok("Reopened file state preserves separate routine and special claims");
   e.g.logout();eq(e.hub.revoke().action,PlaybackArbiter.Action.STOP);eq(e.hub.queued(),0);eq(e.special(msg("post-logout",B+4,true),B+4,true).claim,"NO_LEASE");ok("Logout revokes grant and active simulated audio, clears waiting queue");

   Env silent=new Env("silent");var s=msg("mute",NOW,true);eq(silent.special(s,NOW,false).verdict,"SILENT_POLICY");eq(silent.special(s,NOW+1,true).claim,"SPECIAL_DUPLICATE");eq(silent.probe.starts,0);ok("Silent-policy special still claimed once, not replayed on unmute");
   Env renew=new Env("renew");var ru=renew.special(msg("hold",NOW,true),NOW,true);var l2=lease(SESSION,2,NOW+1000,B);eq(renew.g.install(l2[0],l2[1],t(NOW+1000)),"INSTALLED");
   eq(renew.special(msg("normal-renew",NOW+1001,false),NOW+1001,true).verdict,"URGENT_PROTECTED");eq(renew.hub.generation(),ru.generation);ok("Same verified session lease renewal does not stop active urgent");
   Env concurrent=new Env("concurrent");String[] repeated=msg("repeat",NOW,true);ExecutorService pool=Executors.newFixedThreadPool(8);
   try{List<Future<AudioHub.Result>> f=new ArrayList<>();for(int n=0;n<12;n++)f.add(pool.submit(()->concurrent.hub.special(new UnifiedGate(new UnifiedJvmCheck.DiskStore(concurrent.disk.f)),repeated[0],repeated[1],t(NOW),true)));int granted=0;for(var x:f)if("SPECIAL_CLAIMED".equals(x.get().claim))granted++;eq(granted,1);eq(concurrent.probe.starts,1);eq(concurrent.g.view().specialClaims,1);}finally{pool.shutdownNow();}ok("12 competing special-message arrivals yield one durable grant and one simulated start");
   Env boot=new Env("boot");boot.special(msg("boot",NOW,true),NOW,true);
   var wrongBoot=boot.hub.special(boot.g,msg("boot-new",NOW+100,true)[0],msg("boot-new",NOW+100,true)[1],new UnifiedGate.Time(NOW+100,EL+100,8),true);
   eq(wrongBoot.claim,"CLOCK_OR_BOOT_CHANGED");eq(boot.hub.activeKind(),null);ok("Boot identity change revokes grant and stops simulated active playback");
   System.out.println("TOTAL "+count+" integrated audio gate/JVM checks PASS (signed dummy FCM, file-backed claims, dry-run sink; no Android/actual audio).");
  }finally{try(var files=Files.walk(root)){for(Path f:files.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.deleteIfExists(f);}}
 }
}
