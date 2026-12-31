package id.min4.bellphysicalpilot;

/** A physical test is separate from emulator assertions. Real observed flags never get substituted. */
final class PhysicalTestPolicy {
    static final long LEAD=40000L, LEASE=240000L, DEADLINE=10000L, OBSERVE_GRACE=35000L;
    static long due(long now){return Math.floorDiv(Math.addExact(now,LEAD+59999),60000)*60000;}
    static boolean fits(long now,long due,long expires){
        return due>=now+LEAD && due%60000==0 && due+DEADLINE<expires && expires-now<=LEASE && Lease.date(now).equals(Lease.date(expires-1));
    }
    /** Only evaluated when the UI is visible. A missing/changed boot or deadline fails closed. */
    static String undeliveredExpiry(long dueElapsed,long armedBoot,long nowElapsed,long nowBoot){
        if(dueElapsed<0||armedBoot<0||nowElapsed<0||nowBoot<0||armedBoot!=nowBoot)return "CLOCK_BOOT_OR_LEGACY_UNKNOWN";
        return nowElapsed>=dueElapsed&&nowElapsed-dueElapsed>=OBSERVE_GRACE?"DELIVERY_NOT_COMMITTED":null;
    }
    static boolean admissible(boolean userArmed,boolean cancelled,boolean screenOff,boolean offline,boolean audioAllowed){
        return userArmed&&!cancelled&&screenOff&&offline&&audioAllowed;
    }
    static boolean terminal(String status){
        return "TECHNICAL_PASS".equals(status)||"FAILED".equals(status)||"CANCELLED".equals(status);
    }
    static boolean mayArchive(String status,boolean revoked,boolean ledgerEmpty,boolean manualActive){
        return terminal(status)&&revoked&&ledgerEmpty&&!manualActive;
    }
    static boolean manualAllowed(boolean confirmed,boolean noScheduledRun,boolean visible,boolean interactive,boolean offline,boolean allowed){
        return confirmed&&noScheduledRun&&visible&&interactive&&offline&&allowed;
    }
    static long elapsedDelay(long start,long end){return start>=0&&end>=start?end-start:-1;}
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
