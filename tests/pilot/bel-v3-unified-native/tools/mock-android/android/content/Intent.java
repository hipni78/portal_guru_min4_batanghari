package android.content; import java.util.*; import android.net.Uri;
public class Intent {
 private String action; private Uri uri; private final Map<String,Object> extra=new HashMap<>(); public Intent(Context c,Class<?> cls){}
 public Intent setAction(String a){action=a;return this;} public String getAction(){return action;} public Intent setData(Uri u){uri=u;return this;} public Uri getData(){return uri;}
 public Intent putExtra(String k,long v){extra.put(k,v);return this;} public Intent putExtra(String k,String v){extra.put(k,v);return this;}
 public long getLongExtra(String k,long d){Object v=extra.get(k);return v instanceof Long?(Long)v:d;} public String getStringExtra(String k){Object v=extra.get(k);return v instanceof String?(String)v:null;}
}
