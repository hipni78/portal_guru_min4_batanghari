package id.min4.bellphysicalpilot;

import java.io.*;
import java.util.*;
import java.util.function.Function;

/** Isolated TEST-only native ownership and lease gate. No audio, network or portal login.
 * Both old and new paths must enter claim() through the same durable Store transaction. */
public final class UnifiedGate {
    public static final long INSTALL_SKEW=5000L,CLOCK_DRIFT=2000L,SWITCH_LEAD=5000L;
    public enum Engine { LEGACY,V3 }
    public interface Store { <T>T tx(Function<State,T> work); }
    public static final class Time {
        public final long wall,elapsed,boot;
        public Time(long w,long e,long b){wall=w;elapsed=e;boot=b;}
    }
    public static final class Ticket {
        public final Engine engine;
        public final long epoch,at,elapsedAt;
        public final String account,session,digest;
        Ticket(Engine e,long g,String a,String s,String d,long at,long el){
            engine=e;epoch=g;account=a;session=s;digest=d;this.at=at;elapsedAt=el;
        }
    }
    public static final class Plan {
        public final String result;
        public final Engine target;
        public final long epoch;
        public final List<Ticket> tickets;
        Plan(String result,Engine e,long epoch,List<Ticket> t){this.result=result;target=e;this.epoch=epoch;tickets=Collections.unmodifiableList(new ArrayList<>(t));}
        public boolean ready(){return "PREPARED".equals(result);}
    }
    public static final class Decision {
        public final String reason;
        public final boolean eligible,wouldSound;
        Decision(String r,boolean e,boolean s){reason=r;eligible=e;wouldSound=s;}
    }
    public static final class View {
        public final Engine owner; public final long epoch,pendingEpoch;public final int claims,specialClaims;
        View(State s){owner=s.owner;epoch=s.epoch;pendingEpoch=s.pendingEpoch;claims=s.used.size();specialClaims=s.specialUsed.size();}
    }
    public static final class State {
        String device="",account="",session="",key="",payload="",signature="",digest="",last="NONE";
        long generation=0,anchorWall=0,anchorElapsed=0,boot=-1,epoch=0,sequence=0,pendingEpoch=0;
        Engine owner=Engine.LEGACY,pendingOwner=Engine.LEGACY;
        String pendingDigest="";
        boolean enabled=false;
        final TreeSet<String> used=new TreeSet<>(),retired=new TreeSet<>(),specialUsed=new TreeSet<>();
        public byte[] encode(){
            try{
                ByteArrayOutputStream b=new ByteArrayOutputStream();
                DataOutputStream o=new DataOutputStream(b);o.writeInt(0x4d344733);
                for(String x:new String[]{device,account,session,key,payload,signature,digest,last,pendingDigest})o.writeUTF(x);
                o.writeLong(generation);o.writeLong(anchorWall);o.writeLong(anchorElapsed);o.writeLong(boot);o.writeBoolean(enabled);
                o.writeLong(epoch);o.writeLong(sequence);o.writeLong(pendingEpoch);o.writeUTF(owner.name());o.writeUTF(pendingOwner.name());
                o.writeInt(used.size());for(String v:used)o.writeUTF(v);
                o.writeInt(retired.size());for(String v:retired)o.writeUTF(v);
                o.writeInt(specialUsed.size());for(String v:specialUsed)o.writeUTF(v);
                return b.toByteArray();
            }catch(IOException e){throw new IllegalStateException("State encoding",e);}
        }
        public static State decode(byte[] raw){
            if(raw==null)return new State();
            if(raw.length>1000000)throw new IllegalArgumentException("state size");
            try{
                DataInputStream i=new DataInputStream(new ByteArrayInputStream(raw));State s=new State();
                if(i.readInt()!=0x4d344733)throw new IOException("scope");
                s.device=i.readUTF();s.account=i.readUTF();s.session=i.readUTF();s.key=i.readUTF();s.payload=i.readUTF();s.signature=i.readUTF();s.digest=i.readUTF();s.last=i.readUTF();s.pendingDigest=i.readUTF();
                s.generation=i.readLong();s.anchorWall=i.readLong();s.anchorElapsed=i.readLong();s.boot=i.readLong();s.enabled=i.readBoolean();
                s.epoch=i.readLong();s.sequence=i.readLong();s.pendingEpoch=i.readLong();s.owner=Engine.valueOf(i.readUTF());s.pendingOwner=Engine.valueOf(i.readUTF());
                if(s.epoch<0||s.pendingEpoch<0||s.sequence<Math.max(s.epoch,s.pendingEpoch))throw new IOException("epoch");
                int n=i.readInt();if(n<0||n>4096)throw new IOException("ledger");for(int k=0;k<n;k++)s.used.add(i.readUTF());
                n=i.readInt();if(n<0||n>128)throw new IOException("sessions");for(int k=0;k<n;k++)s.retired.add(i.readUTF());
                n=i.readInt();if(n<0||n>4096)throw new IOException("special ledger");for(int k=0;k<n;k++)s.specialUsed.add(i.readUTF());
                if(i.read()!=-1)throw new IOException("trailing");return s;
            }catch(IOException|IllegalArgumentException e){throw new IllegalStateException("State unreadable",e);}
        }
    }
    private final Store store;
    public UnifiedGate(Store s){store=Objects.requireNonNull(s);}
    private static void clearPending(State s){s.pendingEpoch=0;s.pendingDigest="";}
    private static long allocate(State s){return s.sequence=Math.incrementExact(s.sequence);}
    private static void clearLease(State s){s.payload="";s.signature="";s.digest="";s.anchorWall=0;s.anchorElapsed=0;s.boot=-1;clearPending(s);}
    private static void retire(State s){if(!s.session.isEmpty()){if(s.retired.size()>=128)throw new IllegalStateException("session ledger full");s.retired.add(s.session);}}
    /** TEST-only binding comes from private instrumentation, not a public WebView bridge. */
    public void bind(String device,String account,String session,String pin){
        if(!Lease.id(device)||!Lease.id(account)||!Lease.token(session)||pin==null||pin.isEmpty()||pin.length()>400)throw new IllegalArgumentException("test binding");
        store.tx(s->{
            if(!s.device.isEmpty()&&(!device.equals(s.device)||!account.equals(s.account)||!pin.equals(s.key)))throw new IllegalStateException("fixed test identity");
            if(s.retired.contains(session))throw new IllegalStateException("retired session");
            if(!session.equals(s.session)){
                retire(s);clearLease(s);s.epoch=allocate(s);s.owner=Engine.LEGACY;s.enabled=false;
            }
            s.device=device;s.account=account;s.session=session;s.key=pin;return null;
        });
    }
    public void enabled(boolean on){store.tx(s->{if(!on){clearLease(s);s.epoch=allocate(s);}s.enabled=on;return null;});}
    public void logout(){store.tx(s->{retire(s);clearLease(s);s.session="";s.enabled=false;s.epoch=allocate(s);s.owner=Engine.LEGACY;s.last="LOGOUT";return null;});}
    public void invalidate(){store.tx(s->{clearLease(s);s.last="INVALIDATED";return null;});}
    private static Lease read(State s)throws Exception{return Lease.verify(s.payload,s.signature,s.key);}
    private static boolean validTime(Time t){return t!=null&&t.wall>0&&t.elapsed>=0&&t.boot>=0;}
    private static boolean stable(State s,Time t){
        if(!validTime(t)||s.boot!=t.boot||t.elapsed<s.anchorElapsed||t.wall<s.anchorWall)return false;
        return Math.abs((t.wall-s.anchorWall)-(t.elapsed-s.anchorElapsed))<=CLOCK_DRIFT;
    }
    private static boolean identity(State s,Lease l){return l.device.equals(s.device)&&l.account.equals(s.account)&&l.session.equals(s.session);}
    private static String current(State s,Time t,Lease l){
        if(!s.enabled)return "DISABLED";
        if(!identity(s,l)||s.session.isEmpty())return "SESSION_CHANGED";
        if(s.generation!=l.generation||!s.digest.equals(l.digest))return "STALE_LEASE";
        if(!stable(s,t))return "CLOCK_OR_BOOT_CHANGED";
        if(t.wall>=l.expires||s.anchorWall+(t.elapsed-s.anchorElapsed)>=l.expires||!Lease.date(t.wall).equals(l.date))return "LEASE_EXPIRED";
        return "OK";
    }
    public String install(String payload,String sig,Time t){
        return store.tx(s->{
            try{
                Lease l=Lease.verify(payload,sig,s.key);
                if(!s.enabled||s.session.isEmpty()||!identity(s,l)||!validTime(t))return s.last="BINDING_OR_DISABLED";
                if(l.generation<s.generation)return s.last="ROLLBACK";
                if(l.generation==s.generation){
                    if(!s.digest.equals(l.digest)||s.payload.isEmpty())return s.last="REPLAY_OR_CONFLICT";
                    final String reason=current(s,t,l);if(!"OK".equals(reason))clearLease(s);
                    return s.last="OK".equals(reason)?"UNCHANGED":reason;
                }
                if(Math.abs(t.wall-l.issued)>INSTALL_SKEW||t.wall>=l.expires||!Lease.date(t.wall).equals(l.date)){clearLease(s);return s.last="INSTALL_TIME_INVALID";}
                clearPending(s);
                s.generation=l.generation;s.payload=payload;s.signature=sig;s.digest=l.digest;s.anchorWall=t.wall;s.anchorElapsed=t.elapsed;s.boot=t.boot;
                return s.last="INSTALLED";
            }catch(Exception e){clearLease(s);return s.last="SIGNATURE_OR_FORMAT_INVALID";}
        });
    }
    private static String usedKey(String account,long at){return account+"|"+at;}
    private static boolean closeToBoundary(State s,Lease l,Time t){
        long estimated=s.anchorWall+(t.elapsed-s.anchorElapsed);
        for(Lease.Event e:l.events)
            if(!s.used.contains(usedKey(l.account,e.at))&&t.wall<=e.deadline&&estimated<=e.deadline
                &&(e.at<=t.wall+SWITCH_LEAD||e.at<=estimated+SWITCH_LEAD))return true;
        return false;
    }
    private static Plan denied(String why,Engine target){return new Plan(why,target,0,Collections.emptyList());}
    /** Phase 1: reserve a fresh epoch; current owner and alarms remain valid. */
    public Plan prepare(Engine target,Time t,boolean exactPermission){
        return store.tx(s->{
            if(target==null)return denied("INVALID_TARGET",null);
            if(!exactPermission)return denied("EXACT_PERMISSION_REQUIRED",target);
            if(s.payload.isEmpty())return denied("NO_LEASE",target);
            try{
                Lease l=read(s);String reason=current(s,t,l);
                if(!"OK".equals(reason)){clearLease(s);return denied(reason,target);}
                if(closeToBoundary(s,l,t))return denied("SWITCH_TOO_CLOSE",target);
                long epoch=allocate(s);s.pendingOwner=target;s.pendingEpoch=epoch;s.pendingDigest=l.digest;
                List<Ticket> tickets=new ArrayList<>();
                for(Lease.Event e:l.events)
                    if(e.at>t.wall&&!s.used.contains(usedKey(l.account,e.at)))
                        tickets.add(new Ticket(target,epoch,l.account,l.session,l.digest,e.at,s.anchorElapsed+(e.at-s.anchorWall)));
                return new Plan("PREPARED",target,epoch,tickets);
            }catch(Exception e){clearLease(s);return denied("SIGNATURE_OR_FORMAT_INVALID",target);}
        });
    }
    /** Phase 2: native scheduler calls ONLY after ALL target PendingIntents were armed.
     * The old owner is still active if any prerequisite fails. No auto fallback. */
    public String commit(Plan plan,Time t,boolean exactPermission){
        return store.tx(s->{
            if(plan==null||!plan.ready()||s.pendingEpoch!=plan.epoch||s.pendingOwner!=plan.target)return "STALE_PLAN";
            if(!exactPermission){clearPending(s);return "EXACT_PERMISSION_REQUIRED";}
            try{
                Lease l=read(s);String why=current(s,t,l);
                if(!"OK".equals(why)){clearLease(s);return why;}
                if(!s.pendingDigest.equals(l.digest)){clearPending(s);return "STALE_PLAN";}
                if(closeToBoundary(s,l,t)){clearPending(s);return "SWITCH_TOO_CLOSE";}
                // A plan must arm exactly the future, unclaimed events. Claim ledger remains intact.
                Set<Long> expected=new HashSet<>();
                for(Lease.Event e:l.events)if(e.at>t.wall&&!s.used.contains(usedKey(l.account,e.at)))expected.add(e.at);
                Set<Long> actual=new HashSet<>();
                for(Ticket x:plan.tickets){
                    if(x.engine!=plan.target||x.epoch!=plan.epoch||!l.account.equals(x.account)||!l.session.equals(x.session)||!l.digest.equals(x.digest)
                        ||x.elapsedAt!=s.anchorElapsed+(x.at-s.anchorWall)||!actual.add(x.at)){clearPending(s);return "PLAN_MISMATCH";}
                }
                if(!actual.equals(expected)){clearPending(s);return "PLAN_CHANGED";}
                s.owner=plan.target;s.epoch=plan.epoch;clearPending(s);return s.last="COMMITTED";
            }catch(Exception e){clearLease(s);return "SIGNATURE_OR_FORMAT_INVALID";}
        });
    }
    public void abort(Plan plan){store.tx(s->{if(plan!=null&&s.pendingEpoch==plan.epoch)clearPending(s);return null;});}
    /** Sole routine playback authorization path. Trusted receiver must commit before any side effect. */
    public Decision claim(Ticket x,Time t,boolean deviceSoundAllowed,boolean personalSoundAllowed){
        return store.tx(s->{
            String reason;
            if(x==null||s.session.isEmpty()||!s.account.equals(x.account)||!s.session.equals(x.session))reason="SESSION_INVALID";
            else if(!s.enabled)reason="DISABLED";
            else if(x.epoch!=s.epoch)reason="STALE_EPOCH";
            else if(x.engine!=s.owner)reason="NOT_OWNER";
            else if(s.payload.isEmpty())reason="NO_LEASE";
            else{
                try{
                    Lease l=read(s);reason=current(s,t,l);
                    if(!"OK".equals(reason))clearLease(s);
                    else if(!l.digest.equals(x.digest))reason="STALE_LEASE";
                    else{
                        Lease.Event found=null;for(Lease.Event e:l.events)if(e.at==x.at)found=e;
                        long dueElapsed=s.anchorElapsed+(x.at-s.anchorWall),estimated=s.anchorWall+(t.elapsed-s.anchorElapsed);
                        if(found==null)reason="NOT_SCHEDULED";
                        else if(x.elapsedAt!=dueElapsed)reason="TICKET_TIME_MISMATCH";
                        else if(t.wall<x.at||t.elapsed<dueElapsed)reason="EARLY";
                        else if(t.wall>found.deadline||estimated>found.deadline)reason="LATE";
                        else{
                            String id=usedKey(l.account,x.at);
                            if(s.used.contains(id))reason="DUPLICATE";
                            else if(s.used.size()>=4096)reason="LEDGER_FULL";
                            else{s.used.add(id);boolean tone=deviceSoundAllowed&&personalSoundAllowed;s.last=tone?"DRY_RUN_TONE":"DRY_RUN_SILENT";return new Decision(s.last,true,tone);}
                        }
                    }
                }catch(Exception e){clearLease(s);reason="SIGNATURE_OR_FORMAT_INVALID";}
            }
            s.last=reason;return new Decision(reason,false,false);
        });
    }
    /** Follow the same trusted signed-lease/session clock in this dummy app.
     * No special data may create/reset an account binding. */
    public static final class Scope {
        public final String account,session;public final long expires;
        Scope(String a,String s,long x){account=a;session=s;expires=x;}
    }
    public Scope scope(Time t){
        return store.tx(s->{
            if(s.payload.isEmpty())return null;
            try{Lease l=read(s);String r=current(s,t,l);
                if(!"OK".equals(r)){clearLease(s);return null;}
                return new Scope(l.account,l.session,l.expires);
            }catch(Exception e){clearLease(s);return null;}
        });
    }
    public static final class SpecialPermit {
        public final String reason;
        public final PlaybackArbiter.Event event;
        SpecialPermit(String r,PlaybackArbiter.Event e){reason=r;event=e;}
    }
    /** Persist the message claim before audio arbitration; a receipt is NOT audio completion. */
    public SpecialPermit claimSpecial(String payload,String signature,Time t){
        return store.tx(s->{
            if(s.payload.isEmpty())return new SpecialPermit("NO_LEASE",null);
            try{
                Lease l=read(s);String r=current(s,t,l);
                if(!"OK".equals(r)){clearLease(s);return new SpecialPermit(r,null);}
                SpecialEnvelope e=SpecialEnvelope.verify(payload,signature,s.key);
                if(!s.device.equals(e.device)||!s.account.equals(e.account)||!s.session.equals(e.session))return new SpecialPermit("SPECIAL_SESSION_INVALID",null);
                long estimated=s.anchorWall+(t.elapsed-s.anchorElapsed);
                if(t.wall<e.issued||estimated<e.issued||t.wall>=e.expires||estimated>=e.expires)return new SpecialPermit("SPECIAL_TIME_INVALID",null);
                String id=e.account+"|"+e.id;
                if(s.specialUsed.contains(id))return new SpecialPermit("SPECIAL_DUPLICATE",null);
                if(s.specialUsed.size()>=4096)return new SpecialPermit("SPECIAL_LEDGER_FULL",null);
                s.specialUsed.add(id);
                long deadline=Math.min(e.expires-1,l.expires-1);
                return new SpecialPermit("SPECIAL_CLAIMED",new PlaybackArbiter.Event(e.account,e.session,e.id,e.issued,deadline,e.kind));
            }catch(Exception e){return new SpecialPermit("SPECIAL_SIGNATURE_OR_FORMAT_INVALID",null);}
        });
    }
    public View view(){return store.tx(View::new);}
}
