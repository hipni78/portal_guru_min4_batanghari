package id.min4.bellphysicalpilot;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.function.Function;

/** Isolated app-private DB. Every decision/claim is committed atomically before return. */
public final class SqliteStore extends SQLiteOpenHelper implements UnifiedGate.Store {
    private static final String NAME="min4_bell_output_test_only.db";
    static final String BG_NAME="min4_bell_background_test_only.db";
    public SqliteStore(Context c){this(c,NAME);}
    private SqliteStore(Context c,String name){super(c.getApplicationContext(),name,null,1);}
    static SqliteStore background(Context c){return new SqliteStore(c,BG_NAME);}
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE offline_test_state(singleton INTEGER PRIMARY KEY CHECK(singleton=1), state BLOB NOT NULL)");}
    @Override public void onUpgrade(SQLiteDatabase db,int old,int next){throw new IllegalStateException("Test DB version refused");}
    @Override public <T>T tx(Function<UnifiedGate.State,T> work){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            byte[] raw=null;
            try(Cursor c=db.rawQuery("SELECT state FROM offline_test_state WHERE singleton=1",null)){if(c.moveToFirst())raw=c.getBlob(0);}
            UnifiedGate.State s=UnifiedGate.State.decode(raw);T out=work.apply(s);
            ContentValues cv=new ContentValues();cv.put("singleton",1);cv.put("state",s.encode());
            if(db.insertWithOnConflict("offline_test_state",null,cv,SQLiteDatabase.CONFLICT_REPLACE)==-1)throw new IllegalStateException("Test state write failed");
            db.setTransactionSuccessful();return out;
        }finally{db.endTransaction();}
    }
}
