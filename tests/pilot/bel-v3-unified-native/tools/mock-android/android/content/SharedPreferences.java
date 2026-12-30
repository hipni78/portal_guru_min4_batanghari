package android.content; import java.util.*;
public class SharedPreferences {
 private final Map<String,Object> data=new HashMap<>();
 @SuppressWarnings("unchecked") public Set<String> getStringSet(String k,Set<String> d){return (Set<String>)data.getOrDefault(k,d);}
 public int getInt(String k,int d){return (Integer)data.getOrDefault(k,d);}
 public String getString(String k,String d){return (String)data.getOrDefault(k,d);}
 public Editor edit(){return new Editor();}
 public class Editor { final Map<String,Object> next=new HashMap<>();boolean clear=false;public Editor putStringSet(String k,Set<String> v){next.put(k,new HashSet<>(v));return this;} public Editor putString(String k,String v){next.put(k,v);return this;} public Editor putInt(String k,int v){next.put(k,v);return this;} public Editor clear(){clear=true;return this;} public boolean commit(){if(clear)data.clear();data.putAll(next);return true;} }
}
