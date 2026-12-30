package id.min4.bellphysicalpilot;

/** A physical test is separate from emulator assertions. Real observed flags never get substituted. */
final class PhysicalTestPolicy {
    static final long LEAD=40000L, LEASE=240000L, DEADLINE=10000L;
    static long due(long now){return Math.floorDiv(Math.addExact(now,LEAD+59999),60000)*60000;}
    static boolean fits(long now,long due,long expires){
        return due>=now+LEAD && due%60000==0 && due+DEADLINE<expires && expires-now<=LEASE && Lease.date(now).equals(Lease.date(expires-1));
    }
    static boolean admissible(boolean userArmed,boolean cancelled,boolean screenOff,boolean offline,boolean audioAllowed){
        return userArmed&&!cancelled&&screenOff&&offline&&audioAllowed;
    }
    static boolean technicalPass(boolean complete,boolean callbacks,boolean screenOff,boolean offline,boolean released,int routineClaims,int specialClaims){
        return complete&&callbacks&&screenOff&&offline&&released&&routineClaims==1&&specialClaims==0;
    }
    static String audibleStatus(boolean technicalPass,String observation){
        if(!technicalPass)return "TECHNICAL_NOT_PASS";
        if("HEARD_BOTH".equals(observation))return "USER_HEARD_BOTH";
        if("NOT_HEARD".equals(observation))return "USER_NOT_HEARD_BOTH";
        return "AUDIBILITY_NOT_OBSERVED";
    }
}
