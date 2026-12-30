package id.min4.bellphysicalpilot;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.*;
import java.util.*;

/** Strict parser of signed, personal, time-limited TEST-only grants. No production credentials. */
public final class Lease {
    public static final long MAX_LEASE=3600000L,MAX_LATE=10000L;
    private static final Set<String> KINDS=new HashSet<>(Arrays.asList("PERGANTIAN_JAM","ISTIRAHAT_1","SELESAI_ISTIRAHAT_1","ISTIRAHAT_2_ISOMA","SELESAI_ISOMA"));
    public final String device,account,session,date,revision,digest;
    public final long generation,issued,expires,config;
    public final List<Event> events;
    public static final class Event {
        public final long at,deadline; public final String kind;
        Event(long a,long d,String k){at=a;deadline=d;kind=k;}
    }
    private Lease(String[] p,List<Event> events,String digest){
        device=p[1];account=p[2];session=p[3];generation=num(p[4]);issued=num(p[5]);expires=num(p[6]);date=p[7];revision=p[8];config=num(p[9]);this.events=Collections.unmodifiableList(events);this.digest=digest;
    }
    static boolean id(String x){return x!=null&&x.matches("TEST-[A-Za-z0-9_-]{1,64}");}
    static boolean token(String x){return x!=null&&x.matches("[-A-Za-z0-9_]{1,100}");}
    static long num(String x){if(x==null||!x.matches("0|[1-9][0-9]{0,15}"))throw new IllegalArgumentException("number");return Long.parseLong(x);}
    static String date(long ms){return Instant.ofEpochMilli(ms).atOffset(ZoneOffset.ofHours(7)).toLocalDate().toString();}
    static String digest(byte[] b)throws GeneralSecurityException{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(b));}
    public static Lease verify(String payload,String signature,String pinnedPublicKey)throws GeneralSecurityException{
        if(payload==null||payload.length()>16000||!payload.matches("[-_A-Za-z0-9]+")||signature==null||signature.length()>200||!signature.matches("[-_A-Za-z0-9]+")||pinnedPublicKey==null||pinnedPublicKey.length()>400)throw new IllegalArgumentException("envelope");
        byte[] raw=Base64.getUrlDecoder().decode(payload),sig=Base64.getUrlDecoder().decode(signature);
        PublicKey key=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getUrlDecoder().decode(pinnedPublicKey)));
        Signature v=Signature.getInstance("SHA256withECDSA");v.initVerify(key);v.update(raw);if(!v.verify(sig))throw new SignatureException("signature");
        String body=new String(raw,StandardCharsets.UTF_8);
        if(!Arrays.equals(body.getBytes(StandardCharsets.UTF_8),raw)||body.indexOf('\r')>=0)throw new IllegalArgumentException("encoding");
        String[] p=body.split("\n",-1);
        if(p.length<11||!p[0].equals("MIN4-OFFLINE-TEST-V1")||!id(p[1])||!id(p[2])||!token(p[3])||!token(p[8]))throw new IllegalArgumentException("scope");
        long g=num(p[4]),issued=num(p[5]),expires=num(p[6]),cfg=num(p[9]),count=num(p[10]);
        if(g<1||cfg<1||expires<=issued||expires-issued>MAX_LEASE||!date(issued).equals(p[7])||!date(expires-1).equals(p[7])||count>16||p.length!=11+count)throw new IllegalArgumentException("lease bounds");
        List<Event> events=new ArrayList<>();long prev=issued;
        for(int i=11;i<p.length;i++){
            String[] e=p[i].split("\\|",-1);if(e.length!=3||!KINDS.contains(e[2]))throw new IllegalArgumentException("event");
            long at=num(e[0]),deadline=num(e[1]);
            if(at<=prev||at>=expires||at%60000!=0||deadline<at||deadline>=expires||deadline-at>MAX_LATE||!date(at).equals(p[7]))throw new IllegalArgumentException("event time");
            events.add(new Event(at,deadline,e[2]));prev=at;
        }
        return new Lease(p,events,digest(raw));
    }
}
