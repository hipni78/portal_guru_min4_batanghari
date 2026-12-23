package id.kemenag.min4batanghari.portal;

import android.content.Intent;
import android.content.SharedPreferences;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Data-only FCM. Invalid, expired, duplicate and wrong-account events are ignored. */
public class SpecialBellMessagingService extends FirebaseMessagingService {
    @Override public void onMessageReceived(RemoteMessage message) {
        Map<String,String> d=message.getData();
        if(!"MIN4_SPECIAL_BELL".equals(d.get("kind")))return;
        try {
            SharedPreferences p=SpecialBellBridge.prefs(this);
            String id=d.get("eventId"),title=d.get("title"),text=d.get("message"),tone=d.get("tone"),recipient=d.get("recipientPtk");
            long now=System.currentTimeMillis(),expires=Long.parseLong(d.get("expiresAt"));
            if(id==null||!id.matches("[a-f0-9]{32}")||title==null||title.isEmpty()||title.length()>80||text==null||text.isEmpty()||text.length()>3000||
               tone==null||!tone.matches("PULANG|RAPAT|PENTING|KHUSUS|UMUM")||expires<=now||expires>now+6*60000||
               recipient==null||!recipient.equals(p.getString("ptk",""))||p.getLong("expiresAt",0)<=now)return;
            synchronized(SpecialBellMessagingService.class){
                JSONObject seen=new JSONObject(p.getString("seen","{}"));
                if(seen.has(id))return;
                java.util.Iterator<String> keys=seen.keys();java.util.List<String> old=new java.util.ArrayList<>();
                while(keys.hasNext()){String k=keys.next();if(seen.optLong(k)<now-86400000L)old.add(k);}
                for(String k:old)seen.remove(k);
                seen.put(id,now);
                if(!p.edit().putString("seen",seen.toString())
                    .putLong("lastReceivedAt", now)
                    .putLong("lastDeliveryDelayMs", now - (expires - 300000L)).commit())return;
            }
            Intent i=new Intent(this,BellAlarmReceiver.class);
            i.putExtra("id","SPECIAL_"+tone+"_"+id);
            i.putExtra("title",title);i.putExtra("message",text);
            new BellAlarmReceiver().onReceive(this,i);
            ack(p,id); // receipt, not a claim that TTS finished.
        } catch(Exception ignored) {}
    }
    private void ack(SharedPreferences p,String id) {
        HttpURLConnection conn=null;
        try {
            String gas=p.getString("gasUrl","");
            if(!gas.matches("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec"))return;
            JSONObject data=new JSONObject().put("action","special_bell_ack").put("eventId",id)
                .put("deviceId",p.getString("deviceId","")).put("proof",p.getString("proof",""));
            byte[] body=data.toString().getBytes(StandardCharsets.UTF_8);
            conn=(HttpURLConnection)new URL(gas).openConnection();conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type","application/json");conn.setDoOutput(true);
            conn.setConnectTimeout(2500);conn.setReadTimeout(2500);conn.setInstanceFollowRedirects(false);
            try(java.io.OutputStream out=conn.getOutputStream()){out.write(body);}
            conn.getResponseCode();
        }catch(Exception ignored){}finally{if(conn!=null)conn.disconnect();}
    }
}
