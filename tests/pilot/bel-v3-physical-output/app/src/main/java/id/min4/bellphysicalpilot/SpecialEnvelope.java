package id.min4.bellphysicalpilot;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/** Strict signed dummy FCM-like data. No Firebase SDK, no real messages/credentials. */
final class SpecialEnvelope {
    final String device,account,session,id;
    final long issued,expires;
    final PlaybackArbiter.Kind kind;
    private SpecialEnvelope(String[] p){
        device=p[1];account=p[2];session=p[3];id=p[4];issued=Lease.num(p[5]);expires=Lease.num(p[6]);kind=PlaybackArbiter.Kind.valueOf(p[7]);
    }
    static SpecialEnvelope verify(String payload,String signature,String pin)throws GeneralSecurityException{
        if(payload==null||payload.length()>4000||!payload.matches("[A-Za-z0-9_-]+")||signature==null||signature.length()>200||!signature.matches("[A-Za-z0-9_-]+")||pin==null||pin.length()>400)throw new IllegalArgumentException("envelope");
        byte[] raw=Base64.getUrlDecoder().decode(payload),sig=Base64.getUrlDecoder().decode(signature);
        PublicKey key=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getUrlDecoder().decode(pin)));
        Signature v=Signature.getInstance("SHA256withECDSA");v.initVerify(key);v.update(raw);if(!v.verify(sig))throw new SignatureException("signature");
        String body=new String(raw,StandardCharsets.UTF_8);
        if(!Arrays.equals(raw,body.getBytes(StandardCharsets.UTF_8))||body.indexOf('\r')>=0)throw new IllegalArgumentException("encoding");
        String[] p=body.split("\n",-1);
        if(p.length!=8||!"MIN4-SPECIAL-DRYRUN-V1".equals(p[0])||!Lease.id(p[1])||!Lease.id(p[2])||!Lease.token(p[3])||!Lease.token(p[4]))throw new IllegalArgumentException("scope");
        SpecialEnvelope e=new SpecialEnvelope(p);
        if(e.issued<=0||e.expires<=e.issued||e.expires-e.issued>300000L||!(e.kind==PlaybackArbiter.Kind.SPECIAL_NORMAL||e.kind==PlaybackArbiter.Kind.SPECIAL_URGENT))throw new IllegalArgumentException("TTL or kind");
        return e;
    }
}
