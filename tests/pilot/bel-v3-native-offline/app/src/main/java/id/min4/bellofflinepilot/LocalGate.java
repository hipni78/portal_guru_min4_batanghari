package id.min4.bellofflinepilot;

import java.io.*;
import java.util.*;
import java.util.function.Function;

/** Offline decision gate. Android implementation supplies one transactional durable store.
 * A grant authorizes a dry run only; this class never plays audio or accesses the network. */
public final class LocalGate {
    public static final long INSTALL_SKEW=5000L,CLOCK_DRIFT=2000L;
    public interface Store { <T>T tx(Function<State,T> work); }
    public static final class Time {
        public final long wall,elapsed,boot;
        public Time(long w,long e,long b){wall=w;elapsed=e;boot=b;}
    }
    public static final class Arm {
        public final String digest;public final long at,elapsedAt;
        Arm(String d,long a,long e){digest=d;at=a;elapsedAt=e;}
    }
    public static final class Decision {
        public final String reason;public final boolean eligible,wouldSound;
        Decision(String r,boolean e,boolean s){reason=r;eligible=e;wouldSound=s;}
    }
    public static final class State {
        String device="",account="",session="",key="",payload="",signature="",digest="",last="NONE";
        long generation=0,anchorWall=0,anchorElapsed=0,boot=-1;
        boolean enabled=false;
        final TreeSet<String> used=new TreeSet<>(),retired=new TreeSet<>();
        public byte[] encode(){
            try{
                ByteArrayOutputStream b=new ByteArrayOutputStream();
                DataOutputStream o=new DataOutputStream(b);o.writeInt(0x4d344f31);
                for(String s:new String[]{device,account,session,key,payload,signature,digest,last})o.writeUTF(s);
                o.writeLong(generation);o.writeLong(anchorWall);o.writeLong(anchorElapsed);o.writeLong(boot);o.writeBoolean(enabled);
                o.writeInt(used.size());for(String v:used)o.writeUTF(v);
                o.writeInt(retired.size());for(String v:retired)o.writeUTF(v);
                return b.toByteArray();
            }catch(IOException e){throw new IllegalStateException("State encoding",e);}
        }
        public static State decode(byte[] raw){
            if(raw==null)return new State();
            if(raw.length>1000000)throw new IllegalArgumentException("state size");
            try{
                DataInputStream i=new DataInputStream(new ByteArrayInputStream(raw));State s=new State();
                if(i.readInt()!=0x4d344f31)throw new IOException("scope");
                s.device=i.readUTF();s.account=i.readUTF();s.session=i.readUTF();s.key=i.readUTF();s.payload=i.readUTF();s.signature=i.readUTF();s.digest=i.readUTF();s.last=i.readUTF();
                s.generation=i.readLong();s.anchorWall=i.readLong();s.anchorElapsed=i.readLong();s.boot=i.readLong();s.enabled=i.readBoolean();
                int n=i.readInt();if(n<0||n>4096)throw new IOException("ledger");for(int k=0;k<n;k++)s.used.add(i.readUTF());
                n=i.readInt();if(n<0||n>128)throw new IOException("sessions");for(int k=0;k<n;k++)s.retired.add(i.readUTF());
                if(i.read()!=-1)throw new IOException("trailing");return s;
            }catch(IOException e){throw new IllegalStateException("State unreadable",e);}
        }
    }
    private final Store store;
    public LocalGate(Store s){store=Objects.requireNonNull(s);}
    private static void clear(State s){s.payload="";s.signature="";s.digest="";s.anchorWall=0;s.anchorElapsed=0;s.boot=-1;}
    // Trusted local test binding, not a public Android interface nor a portal login.
    public void bind(String device,String account,String session,String pin){
        if(!Lease.id(device)||!Lease.id(account)||!Lease.token(session)||pin==null||pin.length()>400||pin.isEmpty())throw new IllegalArgumentException("test binding");
        store.tx(s->{
            if(!s.device.isEmpty()&&(!device.equals(s.device)||!account.equals(s.account)||!pin.equals(s.key)))throw new IllegalStateException("fixed test device/account/key");
            if(s.retired.contains(session))throw new IllegalStateException("retired session");
            if(!s.session.isEmpty()&&!s.session.equals(session)){retire(s);clear(s);}
            s.device=device;s.account=account;s.session=session;s.key=pin;return null;
        });
    }
    private static void retire(State s){if(!s.session.isEmpty()){if(s.retired.size()>=128)throw new IllegalStateException("session ledger full");s.retired.add(s.session);}}
    public void enabled(boolean on){store.tx(s->{s.enabled=on;if(!on)clear(s);return null;});}
    public void logout(){store.tx(s->{retire(s);clear(s);s.session="";s.enabled=false;s.last="LOGOUT";return null;});}
    public void invalidate(){store.tx(s->{clear(s);s.last="INVALIDATED";return null;});}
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
                    // Identical active grant leaves wall/elapsed anchors untouched.
                    if(!s.digest.equals(l.digest)||s.payload.isEmpty())return s.last="REPLAY_OR_CONFLICT";
                    final String reason=current(s,t,l);if(!"OK".equals(reason))clear(s);
                    return s.last="OK".equals(reason)?"UNCHANGED":reason;
                }
                if(Math.abs(t.wall-l.issued)>INSTALL_SKEW||t.wall>=l.expires||!Lease.date(t.wall).equals(l.date)){clear(s);return s.last="INSTALL_TIME_INVALID";}
                // New verified grant may re-establish clock/boot anchor after actual connected sync.
                s.generation=l.generation;s.payload=payload;s.signature=sig;s.digest=l.digest;s.anchorWall=t.wall;s.anchorElapsed=t.elapsed;s.boot=t.boot;
                return s.last="INSTALLED";
            }catch(Exception e){clear(s);return s.last="SIGNATURE_OR_FORMAT_INVALID";}
        });
    }
    public List<Arm> armable(Time t){
        return store.tx(s->{
            if(s.payload.isEmpty())return Collections.emptyList();
            try{
                Lease l=read(s);String reason=current(s,t,l);
                if(!"OK".equals(reason)){clear(s);s.last=reason;return Collections.emptyList();}
                List<Arm> arms=new ArrayList<>();
                for(Lease.Event e:l.events)if(e.at>t.wall&&!s.used.contains(l.account+"|"+e.at))arms.add(new Arm(l.digest,e.at,s.anchorElapsed+(e.at-s.anchorWall)));
                return arms;
            }catch(Exception e){clear(s);s.last="SIGNATURE_OR_FORMAT_INVALID";return Collections.emptyList();}
        });
    }
    public Decision claim(String digest,long at,Time t,boolean deviceSoundAllowed,boolean personalSoundAllowed){
        return store.tx(s->{
            String reason="NO_LEASE";
            if(!s.payload.isEmpty()){
                try{
                    Lease l=read(s);reason=current(s,t,l);
                    if(!"OK".equals(reason)){clear(s);}
                    else if(!l.digest.equals(digest))reason="STALE_LEASE";
                    else{
                        Lease.Event found=null;for(Lease.Event e:l.events)if(e.at==at)found=e;
                        if(found==null)reason="NOT_SCHEDULED";
                        else{
                            long estimated=s.anchorWall+(t.elapsed-s.anchorElapsed),dueElapsed=s.anchorElapsed+(at-s.anchorWall);
                            if(t.wall<at||t.elapsed<dueElapsed)reason="EARLY";
                            else if(t.wall>found.deadline||estimated>found.deadline)reason="LATE";
                            else{
                                String id=l.account+"|"+at;
                                if(s.used.contains(id))reason="DUPLICATE";
                                else if(s.used.size()>=4096)reason="LEDGER_FULL";
                                else{
                                    // Commit before any future audio action: at-most-once, not guaranteed delivery.
                                    s.used.add(id);boolean tone=deviceSoundAllowed&&personalSoundAllowed;
                                    s.last=tone?"DRY_RUN_TONE":"DRY_RUN_SILENT";return new Decision(s.last,true,tone);
                                }
                            }
                        }
                    }
                }catch(Exception e){clear(s);reason="SIGNATURE_OR_FORMAT_INVALID";}
            }
            s.last=reason;return new Decision(reason,false,false);
        });
    }
    public int claims(){return store.tx(s->s.used.size());}
    public String last(){return store.tx(s->s.last);}
}
