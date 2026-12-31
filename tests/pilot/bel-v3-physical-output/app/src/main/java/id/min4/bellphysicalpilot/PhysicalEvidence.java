package id.min4.bellphysicalpilot;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

/** Isolated cross-process evidence, no account, token, network destination, or persistent device identifier. */
final class PhysicalEvidence extends SQLiteOpenHelper {
    static final String PREPARING="PREPARING",ARMED="ARMED",DELIVERED="DELIVERED",RUNNING="RUNNING",CANCEL_REQUESTED="CANCEL_REQUESTED",CANCELLED="CANCELLED",FAILED="FAILED",PASS_PENDING="PASS_PENDING_DESTROY",FAIL_PENDING="FAIL_PENDING_DESTROY",PASS="TECHNICAL_PASS";
    static final class Run {
        final String session,status,observation;final long due,dueElapsed,armedBoot;
        Run(String a,long b,String c,String d,long el,long boot){session=a;due=b;status=c;observation=d;dueElapsed=el;armedBoot=boot;}
    }
    PhysicalEvidence(Context c){super(c.getApplicationContext(),"physical_evidence_test_only.db",null,3);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE run(singleton INTEGER PRIMARY KEY CHECK(singleton=1), session TEXT NOT NULL, due INTEGER NOT NULL, status TEXT NOT NULL, observation TEXT NOT NULL DEFAULT '', due_elapsed INTEGER NOT NULL DEFAULT -1, armed_boot INTEGER NOT NULL DEFAULT -1)");
        d.execSQL("CREATE TABLE event(id INTEGER PRIMARY KEY AUTOINCREMENT,session TEXT NOT NULL,wall INTEGER NOT NULL,marker TEXT NOT NULL)");
        createArchive(d);
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){
        if(next!=3||old<1||old>2)throw new IllegalStateException("test evidence schema");
        if(old==1){d.execSQL("ALTER TABLE run ADD COLUMN due_elapsed INTEGER NOT NULL DEFAULT -1");d.execSQL("ALTER TABLE run ADD COLUMN armed_boot INTEGER NOT NULL DEFAULT -1");}
        createArchive(d);
    }
    private void createArchive(SQLiteDatabase d){
        d.execSQL("CREATE TABLE archive(session TEXT PRIMARY KEY, due INTEGER NOT NULL, status TEXT NOT NULL, observation TEXT NOT NULL, due_elapsed INTEGER NOT NULL, armed_boot INTEGER NOT NULL, archived_wall INTEGER NOT NULL)");
    }
    int archiveCount(){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM archive",null)){return c.moveToFirst()?c.getInt(0):0;}
    }
    boolean archiveTerminal(String session,boolean revoked,boolean ledgerEmpty,boolean manualActive){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            Run r=read(d);
            if(r==null||!session.equals(r.session)||!PhysicalTestPolicy.mayArchive(r.status,revoked,ledgerEmpty,manualActive))return false;
            // A bounded diagnostic history. Never silently discard an earlier result.
            try(Cursor c=d.rawQuery("SELECT count(*) FROM archive",null)){if(!c.moveToFirst()||c.getInt(0)>=20)return false;}
            ContentValues v=new ContentValues();v.put("session",r.session);v.put("due",r.due);v.put("status",r.status);v.put("observation",r.observation);v.put("due_elapsed",r.dueElapsed);v.put("armed_boot",r.armedBoot);v.put("archived_wall",System.currentTimeMillis());
            d.insertOrThrow("archive",null,v);event(d,session,"PHYSICAL_USER_RETEST_ARCHIVED gate_revoked=1 alarm_ledger_empty=1");
            if(d.delete("run","singleton=1 AND session=?",new String[]{session})!=1)throw new IllegalStateException("archive lost");
            d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    boolean manualBegin(String session){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        if(read(d)!=null)return false;
        try(Cursor c=d.rawQuery("SELECT count(*) FROM event WHERE marker='PHYSICAL_MANUAL_CONFIRMED'",null)){if(!c.moveToFirst()||c.getInt(0)>=20)return false;}
        event(d,session,"PHYSICAL_MANUAL_CONFIRMED");d.setTransactionSuccessful();return true;
    }finally{d.endTransaction();}}
    void manualLog(String session,String marker){if(!session.matches("manual-[0-9a-f-]{36}"))throw new IllegalArgumentException("manual session");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{event(d,session,marker);d.setTransactionSuccessful();}finally{d.endTransaction();}
    }
    String fullReport(){StringBuilder s=new StringBuilder(report());
        try(Cursor c=getReadableDatabase().rawQuery("SELECT session,due,status,observation,due_elapsed,armed_boot FROM archive ORDER BY archived_wall",null)){
            while(c.moveToNext()){Run r=new Run(c.getString(0),c.getLong(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5));s.append("\n\nARSIP UJI SEBELUMNYA\n").append(runReport(r));}
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT wall,marker FROM event WHERE session LIKE 'manual-%' ORDER BY id",null)){
            if(c.moveToFirst()){s.append("\n\nUJI SUARA LANGSUNG (bukan alarm, bukan bukti akustik)\n");do{s.append(c.getLong(0)).append(' ').append(c.getString(1)).append('\n');}while(c.moveToNext());}
        }
        return s.toString();
    }
    Run read(){return read(getReadableDatabase());}
    private static Run read(SQLiteDatabase d){try(Cursor c=d.rawQuery("SELECT session,due,status,observation,due_elapsed,armed_boot FROM run WHERE singleton=1",null)){return c.moveToFirst()?new Run(c.getString(0),c.getLong(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5)):null;}}
    private static void event(SQLiteDatabase d,String session,String marker){ContentValues e=new ContentValues();e.put("session",session);e.put("wall",System.currentTimeMillis());e.put("marker",marker);if(d.insertOrThrow("event",null,e)<0)throw new IllegalStateException("evidence write");}
    boolean begin(String session,long due,long dueElapsed,long armedBoot){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        if(read(d)!=null)return false; // one current run; retest requires explicit terminal archive
        ContentValues r=new ContentValues();r.put("singleton",1);r.put("session",session);r.put("due",due);r.put("due_elapsed",dueElapsed);r.put("armed_boot",armedBoot);r.put("status",PREPARING);d.insertOrThrow("run",null,r);event(d,session,"PHYSICAL_USER_ARM_CONFIRMED");d.setTransactionSuccessful();return true;
    }finally{d.endTransaction();}}
    boolean transition(String session,String next,String marker,String... from){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        Run run=read(d);if(run==null||!session.equals(run.session)||!Arrays.asList(from).contains(run.status))return false;
        ContentValues r=new ContentValues();r.put("status",next);if(d.update("run",r,"singleton=1 AND session=?",new String[]{session})!=1)throw new IllegalStateException("transition lost");event(d,session,marker);d.setTransactionSuccessful();return true;
    }finally{d.endTransaction();}}
    void record(String session,String marker){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{Run r=read(d);if(r!=null&&session.equals(r.session))event(d,session,marker);d.setTransactionSuccessful();}finally{d.endTransaction();}}
    /** A rejected/early invocation is evidence only; never changes permission, lease or status. */
    void recordCurrentArmed(String marker){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        Run r=read(d);if(r!=null&&(ARMED.equals(r.status)||PREPARING.equals(r.status)))event(d,r.session,marker);d.setTransactionSuccessful();
    }finally{d.endTransaction();}}
    static void receiverTrace(Context c,String marker){
        android.util.Log.i("MIN4PhysicalPilot",marker);
        try(PhysicalEvidence e=new PhysicalEvidence(c)){e.recordCurrentArmed(marker);}
        catch(RuntimeException ex){android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_RECEIVER_TRACE_STORAGE_ERROR "+ex.getClass().getSimpleName());}
    }
    boolean observe(String session,String observation){if(!"HEARD_BOTH".equals(observation)&&!"NOT_HEARD".equals(observation))return false;
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{Run r=read(d);if(r==null||!session.equals(r.session)||(!PASS.equals(r.status)&&!FAILED.equals(r.status)&&!CANCELLED.equals(r.status)))return false;
        ContentValues row=new ContentValues();row.put("observation",observation);d.update("run",row,"session=?",new String[]{session});event(d,session,"PHYSICAL_USER_OBSERVATION "+observation);d.setTransactionSuccessful();return true;}finally{d.endTransaction();}}
    String report(){Run r=read();return r==null?"Belum ada uji. Tidak ada alarm aktif.":runReport(r);}
    private String runReport(Run r){
        StringBuilder s=new StringBuilder("MIN4 PHYSICAL TEST ONLY\n").append("SDK=").append(android.os.Build.VERSION.SDK_INT).append("\nstatus=").append(r.status).append("\ndue_wall=").append(r.due).append("\ndue_elapsed=").append(r.dueElapsed).append("\narmed_boot=").append(r.armedBoot).append("\nobservation=").append(r.observation.isEmpty()?"NOT_RECORDED":r.observation).append("\naudibility=").append(PhysicalTestPolicy.audibleStatus(PASS.equals(r.status),r.observation)).append('\n');
        try(Cursor c=getReadableDatabase().rawQuery("SELECT wall,marker FROM event WHERE session=? ORDER BY id",new String[]{r.session})){while(c.moveToNext())s.append(c.getLong(0)).append(' ').append(c.getString(1)).append('\n');}
        return s.toString();
    }
    static boolean state(Context c,String session,String... allowed){try(PhysicalEvidence e=new PhysicalEvidence(c)){Run r=e.read();return r!=null&&session.equals(r.session)&&Arrays.asList(allowed).contains(r.status);}}
    static boolean move(Context c,String session,String next,String marker,String... from){try(PhysicalEvidence e=new PhysicalEvidence(c)){boolean applied=e.transition(session,next,marker,from);if(applied)android.util.Log.i("MIN4PhysicalPilot",marker);return applied;}}
    static void log(Context c,String session,String marker){android.util.Log.i("MIN4PhysicalPilot",marker);try(PhysicalEvidence e=new PhysicalEvidence(c)){e.record(session,marker);}}
}
