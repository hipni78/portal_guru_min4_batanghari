package android.database.sqlite; import android.content.ContentValues;import android.database.Cursor;public class SQLiteDatabase {
 public static final int CONFLICT_REPLACE=5;byte[] value,temp;boolean success;
 public void execSQL(String s){} public void beginTransaction(){temp=value;success=false;}public Cursor rawQuery(String s,String[] x){return new Cursor(temp);}
 public long insertWithOnConflict(String table,String col,ContentValues v,int conflict){temp=(byte[])v.get("state");return 1;}
 public void setTransactionSuccessful(){success=true;}public void endTransaction(){if(success)value=temp;temp=null;}
}
