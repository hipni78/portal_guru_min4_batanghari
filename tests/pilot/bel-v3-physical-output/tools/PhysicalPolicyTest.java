package id.min4.bellphysicalpilot;
import java.time.*;
public final class PhysicalPolicyTest {
  private static int count;
  static void check(boolean b,String name){if(!b)throw new AssertionError(name);count++;System.out.println("PASS "+name);}
  public static void main(String[] args){
    long now=Instant.parse("2026-12-30T12:00:02Z").toEpochMilli(),due=PhysicalTestPolicy.due(now),end=now+PhysicalTestPolicy.LEASE;
    check(due%60000==0&&due-now>=40000&&due-now<100000,"Minute alignment and user lead");
    check(PhysicalTestPolicy.fits(now,due,end),"Finite same-day lease");
    long late=Instant.parse("2026-12-30T16:59:35Z").toEpochMilli();
    check(!PhysicalTestPolicy.fits(late,PhysicalTestPolicy.due(late),late+PhysicalTestPolicy.LEASE),"Reject midnight crossing");
    check(!PhysicalTestPolicy.fits(now,due,due+10000),"Deadline strictly inside lease");
    check(PhysicalTestPolicy.admissible(true,false,true,true,true),"Explicit arm and safe states");
    check(!PhysicalTestPolicy.admissible(false,false,true,true,true),"No unsolicited audio");
    check(!PhysicalTestPolicy.admissible(true,true,true,true,true),"Cancelled arm rejected");
    check(!PhysicalTestPolicy.admissible(true,false,false,true,true),"Screen-on not claimed as screen-off");
    check(!PhysicalTestPolicy.admissible(true,false,true,false,true),"Network present fails closed");
    check(!PhysicalTestPolicy.admissible(true,false,true,true,false),"System mute/DND respected");
    check(PhysicalTestPolicy.technicalPass(true,true,true,true,true,1,0),"Single durable claim and actual callback gate");
    check(!PhysicalTestPolicy.technicalPass(true,true,true,true,true,2,0),"Duplicate claim cannot pass");
    check(!PhysicalTestPolicy.technicalPass(true,true,true,true,true,1,1),"Special claim forbidden");
    check(!PhysicalTestPolicy.technicalPass(true,false,true,true,true,1,0),"No fake callback pass");
    check(!PhysicalTestPolicy.technicalPass(true,true,true,true,false,1,0),"Wake/audio release required");
    check(!PhysicalTestPolicy.technicalPass(true,true,false,true,true,1,0),"Screen-on abort");
    check(!PhysicalTestPolicy.technicalPass(true,true,true,false,true,1,0),"Disconnected observation required");
    check("AUDIBILITY_NOT_OBSERVED".equals(PhysicalTestPolicy.audibleStatus(true,"")),"No acoustic inference");
    check("USER_HEARD_BOTH".equals(PhysicalTestPolicy.audibleStatus(true,"HEARD_BOTH")),"Separate user witness");
    check("TECHNICAL_NOT_PASS".equals(PhysicalTestPolicy.audibleStatus(false,"HEARD_BOTH")),"User sound does not fabricate technical pass");
    check(PhysicalTestPolicy.undeliveredExpiry(100000,7,134999,7)==null,"No expiry before observation grace");
    check("DELIVERY_NOT_COMMITTED".equals(PhysicalTestPolicy.undeliveredExpiry(100000,7,135000,7)),"Expiry exactly at due plus 35 seconds");
    check("DELIVERY_NOT_COMMITTED".equals(PhysicalTestPolicy.undeliveredExpiry(100000,7,300000,7)),"Late missing receiver expires");
    check(PhysicalTestPolicy.undeliveredExpiry(100000,7,99999,7)==null,"No expiry before due");
    check("CLOCK_BOOT_OR_LEGACY_UNKNOWN".equals(PhysicalTestPolicy.undeliveredExpiry(-1,7,200000,7)),"Legacy missing monotonic due fails closed");
    check("CLOCK_BOOT_OR_LEGACY_UNKNOWN".equals(PhysicalTestPolicy.undeliveredExpiry(100000,7,200000,8)),"Reboot fails closed");
    check("CLOCK_BOOT_OR_LEGACY_UNKNOWN".equals(PhysicalTestPolicy.undeliveredExpiry(100000,7,200000,-1)),"Unknown current boot fails closed");
    check(PhysicalTestPolicy.manualAllowed(true,true,true,true,true,true),"Manual confirmed visible offline");
    check(!PhysicalTestPolicy.manualAllowed(false,true,true,true,true,true),"Manual confirmation required");
    check(!PhysicalTestPolicy.manualAllowed(true,false,true,true,true,true),"Manual cannot overlap scheduled run");
    check(!PhysicalTestPolicy.manualAllowed(true,true,false,true,true,true),"Manual background blocked");
    check(!PhysicalTestPolicy.manualAllowed(true,true,true,false,true,true),"Manual locked screen blocked");
    check(!PhysicalTestPolicy.manualAllowed(true,true,true,true,false,true),"Manual network blocked");
    check(!PhysicalTestPolicy.manualAllowed(true,true,true,true,true,false),"Manual audio policy respected");
    check(PhysicalTestPolicy.mayArchive("FAILED",true,true,false),"Failed result may be archived after revoke");
    check(PhysicalTestPolicy.mayArchive("TECHNICAL_PASS",true,true,false),"Pass result may be archived after revoke");
    check(PhysicalTestPolicy.mayArchive("CANCELLED",true,true,false),"Cancelled result may be archived");
    check(!PhysicalTestPolicy.mayArchive("ARMED",true,true,false),"Active run cannot be archived");
    check(!PhysicalTestPolicy.mayArchive("FAILED",false,true,false),"Unverified revoke blocks archive");
    check(!PhysicalTestPolicy.mayArchive("FAILED",true,false,false),"Pending alarm blocks archive");
    check(!PhysicalTestPolicy.mayArchive("FAILED",true,true,true),"Manual overlap blocks archive");
    check(PhysicalTestPolicy.elapsedDelay(100,163)==63&&PhysicalTestPolicy.elapsedDelay(-1,50)==-1&&PhysicalTestPolicy.elapsedDelay(50,49)==-1,"Monotonic timing does not invent delay");
    check(PhysicalTestPolicy.DEADLINE==10000&&Lease.MAX_LATE==10000,"Original late cutoff retained");
    System.out.println("TOTAL "+count+" physical policy checks PASS");
  }
}
