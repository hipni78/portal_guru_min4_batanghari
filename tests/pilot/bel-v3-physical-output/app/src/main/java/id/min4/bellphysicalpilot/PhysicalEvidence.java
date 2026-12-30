package id.min4.bellphysicalpilot;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;

/** Isolated cross-process evidence, no account, token, network destination, or persistent device identifier. */
final class PhysicalEvidence extends SQLiteOpenHelper {
    static final String PREPARING="PREPARING",ARMED="ARMED",DELIVERED="DELIVERED",RUNNING="RUNNING",CANCEL_REQUESTED="CANCEL_REQUESTED",CANCELLED="CANCELLED",FAILED="FAILED",PASS_PENDING="PASS_PENDING_DESTROY",FAIL_PENDING="FAIL_PENDING_DESTROY",PASS="TECHNICAL_PASS";
    static final class Run {
        final String session,status,observation;final long due;
        Run(String a,long b,String c,String d){session=a;due=b;status=c;observation=d;}
    }
    PhysicalEvidence(Context c){super(c.getApplicationContext(),"physical_evidence_test_only.db",null,1);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE run(singleton INTEGER PRIMARY KEY CHECK(singleton=1), session TEXT NOT NULL, due INTEGER NOT NULL, status TEXT NOT NULL, observation TEXT NOT NULL DEFAULT '')");
        d.execSQL("CREATE TABLE event(id INTEGER PRIMARY KEY AUTOINCREMENT,session TEXT NOT NULL,wall INTEGER NOT NULL,marker TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("test evidence schema");}
    Run read(){return read(getReadableDatabase());}
    private static Run read(SQLiteDatabase d){try(Cursor c=d.rawQuery("SELECT session,due,status,observation FROM run WHERE singleton=1",null)){return c.moveToFirst()?new Run(c.getString(0),c.getLong(1),c.getString(2),c.getString(3)):null;}}
    private static void event(SQLiteDatabase d,String session,String marker){ContentValues e=new ContentValues();e.put("session",session);e.put("wall",System.currentTimeMillis());e.put("marker",marker);if(d.insertOrThrow("event",null,e)<0)throw new IllegalStateException("evidence write");}
    boolean begin(String session,long due){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        if(read(d)!=null)return false; // single run per installation, no repeat or replay
        ContentValues r=new ContentValues();r.put("singleton",1);r.put("session",session);r.put("due",due);r.put("status",PREPARING);d.insertOrThrow("run",null,r);event(d,session,"PHYSICAL_USER_ARM_CONFIRMED");d.setTransactionSuccessful();return true;
    }finally{d.endTransaction();}}
    boolean transition(String session,String next,String marker,String... from){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
        Run run=read(d);if(run==null||!session.equals(run.session)||!Arrays.asList(from).contains(run.status))return false;
        ContentValues r=new ContentValues();r.put("status",next);if(d.update("run",r,"singleton=1 AND session=?",new String[]{session})!=1)throw new IllegalStateException("transition lost");event(d,session,marker);d.setTransactionSuccessful();return true;
    }finally{d.endTransaction();}}
    void record(String session,String marker){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{Run r=read(d);if(r!=null&&session.equals(r.session))event(d,session,marker);d.setTransactionSuccessful();}finally{d.endTransaction();}}
    boolean observe(String session,String observation){if(!"HEARD_BOTH".equals(observation)&&!"NOT_HEARD".equals(observation))return false;
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{Run r=read(d);if(r==null||!session.equals(r.session)||(!PASS.equals(r.status)&&!FAILED.equals(r.status)&&!CANCELLED.equals(r.status)))return false;
        ContentValues row=new ContentValues();row.put("observation",observation);d.update("run",row,"session=?",new String[]{session});event(d,session,"PHYSICAL_USER_OBSERVATION "+observation);d.setTransactionSuccessful();return true;}finally{d.endTransaction();}}
    String report(){Run r=read();if(r==null)return "Belum ada uji. Tidak ada alarm aktif.";
        StringBuilder s=new StringBuilder("MIN4 PHYSICAL TEST ONLY\n").append("SDK=").append(android.os.Build.VERSION.SDK_INT).append("\nstatus=").append(r.status).append("\ndue_wall=").append(r.due).append("\nobservation=").append(r.observation.isEmpty()?"NOT_RECORDED":r.observation).append("\naudibility=").append(PhysicalTestPolicy.audibleStatus(PASS.equals(r.status),r.observation)).append('\n');
        try(Cursor c=getReadableDatabase().rawQuery("SELECT wall,marker FROM event WHERE session=? ORDER BY id",new String[]{r.session})){while(c.moveToNext())s.append(c.getLong(0)).append(' ').append(c.getString(1)).append('\n');}
        return s.toString();
    }
    static boolean state(Context c,String session,String... allowed){try(PhysicalEvidence e=new PhysicalEvidence(c)){Run r=e.read();return r!=null&&session.equals(r.session)&&Arrays.asList(allowed).contains(r.status);}}
    static boolean move(Context c,String session,String next,String marker,String... from){try(PhysicalEvidence e=new PhysicalEvidence(c)){boolean applied=e.transition(session,next,marker,from);if(applied)android.util.Log.i("MIN4PhysicalPilot",marker);return applied;}}
    static void log(Context c,String session,String marker){android.util.Log.i("MIN4PhysicalPilot",marker);try(PhysicalEvidence e=new PhysicalEvidence(c)){e.record(session,marker);}}
}
