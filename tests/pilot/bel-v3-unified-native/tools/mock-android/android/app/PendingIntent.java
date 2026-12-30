package android.app; import android.content.*; import java.util.*;
public final class PendingIntent {
 public static final int FLAG_NO_CREATE=1,FLAG_IMMUTABLE=2,FLAG_UPDATE_CURRENT=4;
 private static final Map<String,PendingIntent> all=new HashMap<>();final String key;public Intent intent;
 private PendingIntent(String k,Intent i){key=k;intent=i;}
 public static PendingIntent getBroadcast(Context c,int request,Intent i,int flags){String k=System.identityHashCode(c)+":"+request+":"+i.getAction()+":"+i.getData();PendingIntent p=all.get(k);if((flags&FLAG_NO_CREATE)!=0)return p;if(p==null){p=new PendingIntent(k,i);all.put(k,p);}if((flags&FLAG_UPDATE_CURRENT)!=0)p.intent=i;return p;}
 public void cancel(){all.remove(key);}
}
