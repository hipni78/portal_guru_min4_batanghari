package android.content; import java.util.*; import android.app.*; import android.os.PowerManager; import android.database.sqlite.SQLiteOpenHelper;
public class Context {
 final Map<String,SharedPreferences> prefs=new HashMap<>();final AlarmManager alarm=new AlarmManager();final PowerManager pm=new PowerManager();
 public static final int MODE_PRIVATE=0;public Context getApplicationContext(){return this;} public ContentResolver getContentResolver(){return new ContentResolver();}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs.computeIfAbsent(name,v->new SharedPreferences());}
 public <T>T getSystemService(Class<T> c){if(c==AlarmManager.class)return c.cast(alarm);if(c==PowerManager.class)return c.cast(pm);return null;}
 public boolean deleteDatabase(String n){SQLiteOpenHelper.drop(n);return true;}
}
