#!/usr/bin/env python3
"""Build an offline, isolated device harness around V2 native bell code.
Run from repository root AFTER applying the V2 patch. No live portal files are bundled.
"""
from pathlib import Path
import hashlib
import shutil
import sys

root=Path.cwd()
src=root/"android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal"
out=root/"pilot-build"
if out.exists():
    raise SystemExit("Refusing to overwrite existing pilot-build directory")
dest=out/"app/src/main/java/id/kemenag/min4batanghari/portal"
dest.mkdir(parents=True)

def write(p,s):
    f=out/p; f.parent.mkdir(parents=True,exist_ok=True); f.write_text(s,encoding="utf-8")

def replace_once(s,old,new):
    if s.count(old)!=1: raise RuntimeError("Instrumentation anchor not unique: "+old)
    return s.replace(old,new,1)

for name in ["AdaptiveBellPolicy","BellAlarmReceiver","BellAudioService","NativeBellScheduler","BellSimulation","SpecialBellNarration"]:
    p=src/(name+".java")
    shutil.copyfile(p,dest/p.name)
    print("SOURCE",name,hashlib.sha256(p.read_bytes()).hexdigest())
assert (dest/"AdaptiveBellPolicy.java").read_bytes()==(src/"AdaptiveBellPolicy.java").read_bytes()

# Pilot-only instrumentation; production candidate policy and playback rules unchanged.
p=dest/"BellAlarmReceiver.java"
s=p.read_text()
s=replace_once(s,"        final boolean simulation = BellSimulation.isSimulation(intent);","        if(!PilotDiagnostics.accept(context,intent))return;\n        final boolean simulation = BellSimulation.isSimulation(intent);")
s=replace_once(s,"        showNotification(context, title, message, id, decision);","        PilotDiagnostics.decision(context,id,decision,soundEnabled,voiceEnabled);\n        showNotification(context, title, message, id, decision);")
s=replace_once(s,"            BellAudioService.releaseLaunchWakeLock();","            BellAudioService.releaseLaunchWakeLock();\n            PilotDiagnostics.audio(context,id,\"FAILED\",\"Android menolak layanan audio\",null);")
p.write_text(s,encoding="utf-8")
p=dest/"BellAudioService.java"
s=p.read_text()
s=replace_once(s,"    private boolean adaptivePlayback;","    private boolean adaptivePlayback;\n    private String pilotEventId;")
s=replace_once(s,"        BellSimulation.reportAudio(this, simulationToken, stage, detail, accepted, null, null);","        BellSimulation.reportAudio(this, simulationToken, stage, detail, accepted, null, null);\n        PilotDiagnostics.audio(this,pilotEventId,stage,detail,accepted);")
s=replace_once(s,'        String id = intent.getStringExtra("id");','        String id = intent.getStringExtra("id");\n        pilotEventId=id;')
s=replace_once(s,"        finished = true;\n        handler.removeCallbacksAndMessages(null);","        finished = true;\n        PilotDiagnostics.done(this,pilotEventId);\n        handler.removeCallbacksAndMessages(null);")
p.write_text(s,encoding="utf-8")

write("settings.gradle",'''pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "MIN4OfflineBellPilot"
include ':app'
''')
write("build.gradle","plugins { id 'com.android.application' version '8.13.2' apply false }\n")
write("gradle.properties","android.useAndroidX=true\norg.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8\n")
write("app/build.gradle",'''plugins { id 'com.android.application' }
android {
    namespace 'id.kemenag.min4batanghari.portal'
    compileSdk 34
    defaultConfig {
        applicationId 'com.min4batanghari.portal.bellpilot'
        minSdk 24
        targetSdk 34
        versionCode 1
        versionName '1.0-V2-PILOT'
    }
    buildTypes { debug { debuggable true } }
    compileOptions {
        sourceCompatibility JavaVersion.VERSION_17
        targetCompatibility JavaVersion.VERSION_17
    }
}
dependencies { implementation 'androidx.core:core:1.12.0' }
''')
write("app/src/main/AndroidManifest.xml",'''<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <queries><intent><action android:name="android.intent.action.TTS_SERVICE" /></intent></queries>
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />
    <application android:allowBackup="false" android:label="Uji Bel MIN4 - Pilot" android:icon="@drawable/ic_pilot" android:theme="@android:style/Theme.Material.Light.NoActionBar">
        <activity android:name="id.kemenag.min4batanghari.portal.MainActivity" android:exported="true">
            <intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter>
        </activity>
        <receiver android:name="id.kemenag.min4batanghari.portal.BellAlarmReceiver" android:exported="false" />
        <service android:name="id.kemenag.min4batanghari.portal.BellAudioService" android:exported="false" android:foregroundServiceType="mediaPlayback" />
    </application>
</manifest>
''')
write("app/src/main/res/drawable/ic_pilot.xml",'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" android:viewportWidth="48" android:viewportHeight="48">
    <path android:fillColor="#075E45" android:pathData="M24,2 C36.15,2 46,11.85 46,24 C46,36.15 36.15,46 24,46 C11.85,46 2,36.15 2,24 C2,11.85 11.85,2 24,2 Z" />
    <path android:fillColor="#F9E7A5" android:pathData="M24,8 C22,8 20,10 20,12 C14,14 13,19 13,25 L10,31 L38,31 L35,25 C35,19 34,14 28,12 C28,10 26,8 24,8 Z" />
    <path android:fillColor="#FFFFFF" android:pathData="M20,34 L28,34 C28,39 20,39 20,34 Z" />
</vector>
''')
write("app/src/main/java/id/kemenag/min4batanghari/portal/SpecialBellBridge.java",'''package id.kemenag.min4batanghari.portal;
import android.content.Context;
import android.content.SharedPreferences;
/** Local test fixture only. No WebView, Firebase, GAS, token or internet. */
final class SpecialBellBridge {
    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("min4_special_bell_v1", Context.MODE_PRIVATE);
    }
}
''')
# MainActivity source supplied below; it is a local test harness, not production UI.
write("app/src/main/java/id/kemenag/min4batanghari/portal/MainActivity.java", r'''package id.kemenag.min4batanghari.portal;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final String ACTION="com.min4batanghari.portal.bellpilot.LOCAL_TEST";
    private static final int REQ=49031;
    private static final String[] SCENARIOS={
       "1. Bel rutin — sedang mengajar",
       "2. Bel rutin — di luar jam mengajar",
       "3. Pengingat lima menit sebelum mengajar",
       "4. Pengumuman biasa",
       "5. Pengumuman penting — sedang mengajar",
       "6. Pengumuman penting — di luar jam mengajar",
       "7. Alarm setelah logout simulasi",
       "8. Alarm setelah mode adaptif OFF",
       "9. Alarm dengan sesi kedaluwarsa",
       "10. Alarm setelah pergantian akun simulasi",
       "11. Pengumuman penting — suara/narasi dimatikan",
       "12. Alarm tanpa profil jadwal yang valid"
    };
    private static final String[] EXPECTED={
       "Getar/notifikasi; tanpa suara dan narasi.",
       "Nada pendek satu kali; tanpa narasi.",
       "Nada pendek satu kali; tanpa narasi.",
       "Notifikasi senyap; tanpa suara/narasi.",
       "Getar/notifikasi; tanpa suara/narasi.",
       "Nada khusus dan narasi uji; jika mode perangkat mengizinkan.",
       "Notifikasi senyap; tanpa suara/narasi.",
       "Notifikasi senyap; tanpa suara/narasi.",
       "Notifikasi senyap; tanpa suara/narasi.",
       "Notifikasi senyap; tanpa suara/narasi.",
       "Getar/notifikasi; tanpa suara/narasi.",
       "Notifikasi senyap; tanpa suara/narasi."
    };
    private final Handler h=new Handler(Looper.getMainLooper());
    private Spinner select;
    private TextView expectations,status,permissions;
    private final Runnable refresh=new Runnable(){public void run(){ renderStatus();h.postDelayed(this,500); }};
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("Uji Bel MIN4 - Pilot");
        ScrollView scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(18),dp(20),dp(18),dp(24));
        body.setBackgroundColor(Color.rgb(247,250,248));scroll.addView(body);
        TextView heading=line(body,"Uji Bel MIN4",27,Color.rgb(5,78,52));heading.setTypeface(null,1);
        line(body,"PILOT V2 • KHUSUS HP WAKAKUR",13,Color.rgb(120,93,28));
        line(body,"Aplikasi terpisah. Jadwal dan akun di sini adalah simulasi, bukan akun guru sebenarnya. Tidak terhubung Portal, Firebase, cloud atau pembaruan APK.",15,Color.DKGRAY);
        permissions=line(body,"",14,Color.DKGRAY);
        button(body,"1. Izinkan notifikasi",v->{if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},13);else toast("Izin notifikasi sudah tersedia atau tidak diperlukan.");});
        button(body,"2. Izinkan alarm tepat waktu",v->{
            if(Build.VERSION.SDK_INT>=31&&!exactAllowed()){
                try{startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:"+getPackageName())));}
                catch(RuntimeException e){toast("Buka Pengaturan > Alarm & pengingat untuk Uji Bel MIN4.");}
            }else toast("Izin alarm sudah tersedia.");
        });
        line(body,"Skenario pengujian",20,Color.rgb(5,78,52));
        select=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,SCENARIOS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);select.setAdapter(adapter);
        body.addView(select,new LinearLayout.LayoutParams(-1,dp(52)));
        expectations=line(body,EXPECTED[0],16,Color.DKGRAY);
        select.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){expectations.setText("Harapan: "+EXPECTED[pos]+"\nMode senyap/DND dapat membuat notifikasi tanpa getar.");}
            public void onNothingSelected(AdapterView<?> p){}
        });
        button(body,"Uji dalam 5 detik",v->schedule(5));
        button(body,"Uji dalam 1 menit (kunci layar HP)",v->schedule(60));
        button(body,"Batalkan alarm / hentikan suara uji",v->cancel(true));
        line(body,"Hasil perangkat",20,Color.rgb(5,78,52));
        status=line(body,"Belum ada pengujian.",15,Color.DKGRAY);
        line(body,"Setelah bunyi/getar, cocokkan hasil di layar dengan yang benar-benar terdengar. Jangan gunakan aplikasi ini untuk kegiatan madrasah.",14,Color.DKGRAY);
        setContentView(scroll);
    }
    @Override protected void onResume(){super.onResume();h.removeCallbacks(refresh);h.post(refresh);}
    @Override protected void onPause(){h.removeCallbacks(refresh);super.onPause();}
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView line(LinearLayout p,String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(8),0,dp(7));p.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;
    }
    private void button(LinearLayout p,String label,View.OnClickListener action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setOnClickListener(action);p.addView(b,new LinearLayout.LayoutParams(-1,-2));
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private AlarmManager manager(){return (AlarmManager)getSystemService(ALARM_SERVICE);}
    private boolean exactAllowed(){AlarmManager am=manager();return am!=null&&(Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms());}
    private boolean notificationsAllowed(){NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);return nm!=null&&nm.areNotificationsEnabled()&&(Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED);}
    private Intent alarmIntent(){return new Intent(this,BellAlarmReceiver.class).setAction(ACTION);}
    private void cancel(boolean show){
        PendingIntent old=PendingIntent.getBroadcast(this,REQ,alarmIntent(),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
        if(old!=null){AlarmManager am=manager();if(am!=null)am.cancel(old);old.cancel();}
        PilotDiagnostics.prefs(this).edit().putBoolean("pending",false).putString("state","DIBATALKAN").apply();
        SpecialBellBridge.prefs(this).edit().clear().apply();
        stopService(new Intent(this,BellAudioService.class));
        NativeBellScheduler.cancelAll(this);
        if(show){toast("Alarm dan audio pilot dibatalkan.");renderStatus();}
    }
    private void schedule(int delay){
        if(!notificationsAllowed()){toast("Izinkan notifikasi pilot dahulu.");return;}
        if(!exactAllowed()){toast("Izinkan alarm tepat waktu dahulu.");return;}
        int mode=select.getSelectedItemPosition();
        cancel(false);
        long now=System.currentTimeMillis(), due=now+delay*1000L, until=due+5*60000L;
        String token=UUID.randomUUID().toString().replace("-","");
        boolean special=(mode==3||mode==4||mode==5||mode==10);
        boolean teaching=(mode==0||mode==4);
        boolean audio=mode!=10;
        String id=special?((mode==3?"SPECIAL_UMUM_":"SPECIAL_PENTING_")+token):"school-pilot-"+token;
        try {
            JSONArray windows=new JSONArray();
            if(teaching)windows.put(new JSONArray().put(now-60000L).put(until));
            if(mode==2)windows.put(new JSONArray().put(due+300000L).put(due+330000L));
            JSONObject profile=new JSONObject().put("enabled",mode!=7).put("known",mode!=11)
                .put("from",now-60000L).put("until",until).put("windows",windows).put("sound",audio).put("voice",audio);
            SharedPreferences.Editor local=SpecialBellBridge.prefs(this).edit().clear();
            if(mode!=6)local.putString("ptk",mode==9?"GR-28":"GR-08");
            local.putLong("expiresAt",mode==8?now-1:until).putString("adaptiveProfile",profile.toString()).commit();
            PilotDiagnostics.prefs(this).edit().clear()
                .putString("id",id).putString("scenario",SCENARIOS[mode]).putString("expected",EXPECTED[mode])
                .putLong("due",due).putBoolean("pending",true).putString("state","TERJADWAL").commit();
            String msg="Assalamualaikum. Ini hanya narasi uji bel adaptif MIN empat Batang Hari. Tidak ada pengumuman kegiatan madrasah. Wassalamualaikum.";
            Intent event=alarmIntent().putExtra("id",id).putExtra("title","UJI LOKAL — "+SCENARIOS[mode])
                .putExtra("message",msg).putExtra("soundEnabled",true).putExtra("voiceEnabled",true);
            if(!special) event.putExtra("adaptive",true).putExtra("adaptiveDue",due).putExtra("adaptiveUntil",until).putExtra("adaptiveVibrate",false);
            event.putExtra("pilotDue",due);
            PendingIntent pi=PendingIntent.getBroadcast(this,REQ,event,PendingIntent.FLAG_CANCEL_CURRENT|PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
            manager().setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,pi);
            toast(delay==60?"Dijadwalkan 1 menit. Silakan kunci layar.":"Dijadwalkan 5 detik.");
        }catch(Exception e){cancel(false);PilotDiagnostics.prefs(this).edit().putString("state","GAGAL MENJADWALKAN").apply();toast("Gagal menjalankan tes. Periksa izin alarm.");}
        renderStatus();
    }
    private void renderStatus(){
        if(status==null)return;
        permissions.setText("Notifikasi: "+(notificationsAllowed()?"diizinkan":"belum")+
                "  •  Alarm tepat waktu: "+(exactAllowed()?"diizinkan":"belum"));
        SharedPreferences p=PilotDiagnostics.prefs(this);
        long due=p.getLong("due",0), now=System.currentTimeMillis();
        if(p.getBoolean("pending",false)&&due>0&&now>due+90000L){
            p.edit().putBoolean("pending",false).putString("state","KEDALUWARSA — alarm tidak diterima").apply();
        }
        StringBuilder t=new StringBuilder(p.getString("state","Belum ada pengujian."));
        if(p.contains("scenario"))t.append("\n").append(p.getString("scenario","")).append("\nHarapan: ").append(p.getString("expected",""));
        if(due>0)t.append("\nWaktu target: ").append(DateFormat.getTimeInstance(DateFormat.MEDIUM).format(new Date(due)));
        if(p.getBoolean("pending",false))t.append("\nSisa ≈ ").append(Math.max(0,(due-now+999)/1000)).append(" detik");
        if(p.contains("received")){
            t.append("\nDelay: ").append(p.getLong("delay",0)).append(" ms • Layar mati: ").append(p.getBoolean("screenOff",false)?"ya":"tidak");
            t.append("\nKeputusan: suara ").append(p.getBoolean("sound",false)?"YA":"TIDAK").append(", narasi ").append(p.getBoolean("voice",false)?"YA":"TIDAK").append(", getar ").append(p.getBoolean("vibrate",false)?"YA":"TIDAK");
            t.append("\nAudio: ").append(p.getString("audioStage","belum dimulai"));
            if(p.contains("toneAccepted"))t.append("\nNada diterima Android: ").append(p.getBoolean("toneAccepted",false)?"ya":"tidak");
            if(p.contains("ttsCompleted"))t.append("\nTTS selesai: ").append(p.getBoolean("ttsCompleted",false)?"ya":"tidak");
            if(p.contains("detail"))t.append("\n").append(p.getString("detail",""));
            if(p.getBoolean("audioDone",false))t.append("\nLayanan audio selesai.");
        }
        status.setText(t);
    }
}

final class PilotDiagnostics {
    static SharedPreferences prefs(Context c){return c.getApplicationContext().getSharedPreferences("offline_pilot_result",Context.MODE_PRIVATE);}
    static synchronized boolean accept(Context c,Intent i){
        if(i==null)return false;
        SharedPreferences p=prefs(c);
        String id=i.getStringExtra("id");
        long now=System.currentTimeMillis(),due=p.getLong("due",0);
        if(id==null||!id.equals(p.getString("id",""))||!p.getBoolean("pending",false))return false;
        if(due<=0||now<due-5000L||now-due>90000L){
            p.edit().putBoolean("pending",false).putString("state","KEDALUWARSA — tidak diputar").commit();return false;
        }
        PowerManager pm=(PowerManager)c.getSystemService(Context.POWER_SERVICE);
        return p.edit().putBoolean("pending",false).putString("state","ALARM DITERIMA")
            .putLong("received",now).putLong("delay",now-due).putBoolean("screenOff",pm!=null&&!pm.isInteractive()).commit();
    }
    static void decision(Context c,String id,AdaptiveBellPolicy.Decision d,boolean sound,boolean voice){
        SharedPreferences p=prefs(c);if(!id.equals(p.getString("id","")))return;
        p.edit().putBoolean("sound",sound).putBoolean("voice",voice).putBoolean("vibrate",d!=null&&d.vibrate)
            .putString("audioStage",!sound&&!voice?"SENYAP / GETAR (tidak memulai audio)":"MENUNGGU AUDIO").apply();
    }
    static synchronized void audio(Context c,String id,String stage,String detail,Boolean accepted){
        SharedPreferences p=prefs(c);if(id==null||!id.equals(p.getString("id",""))||"DIBATALKAN".equals(p.getString("state","")))return;
        SharedPreferences.Editor e=p.edit().putString("audioStage",stage);
        if(detail!=null)e.putString("detail",detail);
        if(accepted!=null)e.putBoolean("toneAccepted",accepted);
        if("TTS_STARTED".equals(stage))e.putBoolean("ttsCompleted",false);
        if("COMPLETE".equals(stage))e.putBoolean("ttsCompleted",true);
        if("FAILED".equals(stage))e.putString("state","AUDIO GAGAL");
        e.apply();
    }
    static void done(Context c,String id){
        SharedPreferences p=prefs(c);if(id==null||!id.equals(p.getString("id","")))return;
        p.edit().putBoolean("audioDone",true).apply();
    }
}
''')
print("Generated standalone pilot project; no internet, WebView, Firebase, update/install or production portal.")
