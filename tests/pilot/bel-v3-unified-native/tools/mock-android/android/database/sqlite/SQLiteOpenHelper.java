package android.database.sqlite;import android.content.Context;import java.util.*;public abstract class SQLiteOpenHelper implements AutoCloseable {
 private static final Map<String,SQLiteDatabase> dbs=new HashMap<>();private final String name;public SQLiteOpenHelper(Context c,String name,Object f,int v){this.name=name;}
 public SQLiteDatabase getWritableDatabase(){return dbs.computeIfAbsent(name,n->{SQLiteDatabase d=new SQLiteDatabase();onCreate(d);return d;});}
 public static void drop(String n){dbs.remove(n);}public abstract void onCreate(SQLiteDatabase db);public abstract void onUpgrade(SQLiteDatabase db,int old,int next);public void close(){}
}
