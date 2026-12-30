package id.min4.bellphysicalpilot;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.speech.tts.*;
import android.view.*;
import android.widget.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** User-controlled, one-shot physical test UI. No production account or connection. */
public final class PhysicalTestActivity extends Activity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextView status,report,voice;private Button arm,stop,heard,notHeard;private TextToSpeech catalog;
    private boolean voiceReady,probing;private int probeVersion;
    private final Runnable polling=new Runnable(){@Override public void run(){refresh();main.postDelayed(this,1000);}};
    private static final int GREEN=0xff16654e,DARK=0xff172d29;
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView label(LinearLayout root,String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(DARK);v.setPadding(0,dp(5),0,dp(5));root.addView(v);return v;}
    private Button button(LinearLayout root,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->action.run());root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(20));scroll.addView(root);setContentView(scroll);
        TextView title=label(root,"MIN4 · Uji bel lokal",25);title.setTextColor(GREEN);title.setTypeface(null,1);
        label(root,"Aplikasi diagnostik mandiri. Tidak masuk akun, tidak terhubung ke portal. Satu bel uji saja.",14);
        status=label(root,"Memeriksa kondisi...",15);voice=label(root,"Suara Indonesia offline: belum diperiksa",14);
        button(root,"Periksa suara offline",this::probeVoice);
        button(root,"Buka pengaturan suara Indonesia",this::openInstaller);
        button(root,"Buka izin alarm tepat waktu",this::openExact);
        button(root,"Izinkan notifikasi uji",this::requestNotifications);
        label(root,"Aktifkan mode pesawat, matikan Wi-Fi jika masih menyala, dan gunakan mode suara normal. Opsional: aktifkan hemat baterai. Aplikasi tidak mengubah setelan HP.",14);
        arm=button(root,"Siapkan satu bel uji",this::confirmArm);
        label(root,"Setelah waktu tampil, kunci layar. Tunggu sampai 35 detik setelah waktu target sebelum membuka layar. Jangan menguji ketika perlu menerima panggilan penting.",14);
        stop=button(root,"Batalkan uji / hentikan",this::cancel);
        heard=button(root,"Saya mendengar nada dan narasi",()->observe("HEARD_BOTH"));
        notHeard=button(root,"Tidak mendengar keduanya",()->observe("NOT_HEARD"));
        button(root,"Salin hasil diagnostik",this::copyReport);
        report=label(root,"",12);report.setTextIsSelectable(true);report.setTypeface(android.graphics.Typeface.MONOSPACE);
        refresh();
    }
    @Override protected void onResume(){super.onResume();main.removeCallbacks(polling);refresh();main.postDelayed(polling,1000);}
    @Override protected void onPause(){main.removeCallbacks(polling);super.onPause();}
    @Override protected void onDestroy(){main.removeCallbacks(polling);probeVersion++;if(catalog!=null){catalog.shutdown();catalog=null;}super.onDestroy();}
    private boolean notified(){return Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;}
    private boolean exact(){return PhysicalAlarmReceiver.platform(this).exactAllowed();}
    private boolean allowed(){return new NativeAudioDriver(this,s->{}).allowed();}
    private void requestNotifications(){if(Build.VERSION.SDK_INT>=33&&!notified())requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},11);else toast("Izin notifikasi sudah ada");}
    private void openExact(){if(exact()){toast("Izin alarm sudah ada");return;}try{startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));}catch(ActivityNotFoundException e){toast("Halaman izin alarm tidak tersedia");}}
    private void openInstaller(){try{Intent i=new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);if(i.resolveActivity(getPackageManager())!=null)startActivity(i);else toast("Pemasang suara resmi tidak tersedia");}catch(RuntimeException e){toast("Tidak dapat membuka pemasang suara");}}
    private void probeVoice(){if(probing)return;voiceReady=false;probing=true;int version=++probeVersion;String probeId=UUID.randomUUID().toString();boolean offlineAtStart=PhysicalConditions.offline(this);voice.setText("Suara Indonesia offline: memeriksa...");voice.setContentDescription(null);refresh();
        android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_CATALOG_PROBE_STARTED probe_id="+probeId+" offline="+(offlineAtStart?1:0));
        if(catalog!=null){catalog.shutdown();catalog=null;}
        try{catalog=new TextToSpeech(this,result->main.post(()->{
            if(version!=probeVersion||isDestroyed())return;int candidates=0,total=0,indo=0,offline=0,uninstalled=0,localeStatus=-99;String engine="unavailable";
            try{if(result==TextToSpeech.SUCCESS&&catalog!=null){engine=catalog.getDefaultEngine();localeStatus=catalog.setLanguage(Locale.forLanguageTag("id-ID"));Set<Voice> voices=catalog.getVoices();if(voices!=null)for(Voice v:voices){if(v==null||v.getLocale()==null)continue;total++;if(!TtsVoicePolicy.indonesian(v.getLocale()))continue;indo++;if(v.isNetworkConnectionRequired())continue;offline++;boolean missing=v.getFeatures()!=null&&v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);if(missing)uninstalled++;if(TtsVoicePolicy.eligible(v.getLocale(),false,missing))candidates++;}}}catch(RuntimeException ex){candidates=0;android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_CATALOG_ERROR "+ex.getClass().getSimpleName());}
            voiceReady=candidates>0;probing=false;String marker="PHYSICAL_CATALOG engine="+engine+" init_status="+result+" locale_status="+localeStatus+" voices="+total+" id_voices="+indo+" id_offline="+offline+" id_not_installed="+uninstalled+" id_candidates="+candidates+" probe_id="+probeId+" offline="+(PhysicalConditions.offline(this)?1:0);android.util.Log.i("MIN4PhysicalPilot",marker);String catalogStatus="Suara Indonesia offline: "+(voiceReady?"SIAP ("+candidates+" pilihan)":"BELUM SIAP");voice.setText(catalogStatus);voice.setContentDescription(catalogStatus+"; probe_id="+probeId);if(catalog!=null){catalog.shutdown();catalog=null;}refresh();
        }));main.postDelayed(()->{if(version==probeVersion&&probing){probeVersion++;probing=false;if(catalog!=null){catalog.shutdown();catalog=null;}android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_CATALOG_BLOCKER=ENGINE_TIMEOUT probe_id="+probeId);voice.setText("Suara Indonesia offline: gagal memeriksa mesin TTS");refresh();}},16000);
        }catch(RuntimeException e){probing=false;android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_CATALOG_BLOCKER=ENGINE_CONSTRUCTOR probe_id="+probeId);voice.setText("Suara Indonesia offline: mesin tidak tersedia");refresh();}}
    private void refresh(){try(PhysicalEvidence e=new PhysicalEvidence(this)){
        PhysicalEvidence.Run r=e.read();
        // This UI-side expiry is not another alarm, not a timer that wakes the phone.
        // Atomically racing a receiver: only an actually ARMED run can expire.
        if(r!=null&&PhysicalEvidence.ARMED.equals(r.status)){
            UnifiedGate.Time now=UnifiedScheduler.now(this);
            String reason=PhysicalTestPolicy.undeliveredExpiry(r.dueElapsed,r.armedBoot,now.elapsed,now.boot);
            if(reason!=null&&PhysicalEvidence.move(this,r.session,PhysicalEvidence.FAILED,"PHYSICAL_UNDELIVERED_EXPIRED reason="+reason+" now_elapsed="+now.elapsed+" due_elapsed="+r.dueElapsed,PhysicalEvidence.ARMED)){
                boolean revoked=revoke();
                PhysicalEvidence.log(this,r.session,"PHYSICAL_EXPIRY_GATE_REVOKED="+(revoked?1:0));
                if(!revoked)toast("Pembersihan belum terverifikasi; jangan jadwalkan ulang.");
            }
            r=e.read();
        }
        boolean ready=exact()&&notified()&&allowed()&&PhysicalConditions.offline(this)&&voiceReady;
        String text="Alarm tepat: "+(exact()?"diizinkan":"belum diizinkan")+"  |  Notifikasi: "+(notified()?"diizinkan":"belum")+"\nOffline: "+(PhysicalConditions.offline(this)?"YA":"BELUM")+"  |  Kebijakan suara: "+(allowed()?"SIAP":"DIBLOKIR");
        if(r!=null)text+="\nStatus uji: "+r.status+"\nTarget: "+Instant.ofEpochMilli(r.due).atOffset(ZoneOffset.ofHours(7)).format(DateTimeFormatter.ofPattern("HH:mm:ss 'WIB'"))+"\nSaksi pengguna: "+(r.observation.isEmpty()?"belum dicatat":r.observation)+" (observation="+(r.observation.isEmpty()?"NOT_RECORDED":r.observation)+")";
        status.setText(text);arm.setEnabled(r==null&&ready);stop.setEnabled(r!=null&&!Arrays.asList(PhysicalEvidence.PASS,PhysicalEvidence.FAILED,PhysicalEvidence.CANCELLED).contains(r.status));
        boolean terminal=r!=null&&Arrays.asList(PhysicalEvidence.PASS,PhysicalEvidence.FAILED,PhysicalEvidence.CANCELLED).contains(r.status);heard.setEnabled(terminal);notHeard.setEnabled(terminal);report.setText(e.report());
    }catch(RuntimeException e){status.setText("Bukti lokal tidak dapat dibaca; uji tidak diizinkan.");arm.setEnabled(false);}}
    private void confirmArm(){new AlertDialog.Builder(this).setTitle("Konfirmasi uji lokal").setMessage("Satu nada pendek dan narasi uji akan dijadwalkan. Tidak ada pengumuman atau pengiriman ke orang lain. Kunci layar setelah waktu target ditampilkan. Lanjutkan?").setNegativeButton("Tidak",null).setPositiveButton("Ya, jadwalkan",(d,w)->armNow()).show();}
    private static String b64(byte[] x){return Base64.getUrlEncoder().withoutPadding().encodeToString(x);}
    private void armNow(){String session="physical-"+UUID.randomUUID();boolean began=false;
        try(PhysicalEvidence e=new PhysicalEvidence(this)){
            if(!exact()||!notified()||!allowed()||!PhysicalConditions.offline(this)||!voiceReady){toast("Prasyarat berubah; pengujian tidak dijadwalkan");return;}
            UnifiedGate.Time t=UnifiedScheduler.now(this);long at=PhysicalTestPolicy.due(t.wall),end=Math.min(t.wall+PhysicalTestPolicy.LEASE,Instant.ofEpochMilli(t.wall).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
            if(t.boot<0||!PhysicalTestPolicy.fits(t.wall,at,end)){toast("Waktu/boot tidak memenuhi batas uji; coba lagi nanti");return;}
            if(!(began=e.begin(session,at,Math.addExact(t.elapsed,at-t.wall),t.boot))){toast("Satu uji per instalasi; hasil sebelumnya tetap disimpan");return;}
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair key=gen.generateKeyPair();
            String body=String.join("\n","MIN4-OFFLINE-TEST-V1",PhysicalAlarmReceiver.DEVICE,PhysicalAlarmReceiver.ACCOUNT,session,"1",""+t.wall,""+end,Lease.date(t.wall),"physical-one-shot","1","1",at+"|"+(at+PhysicalTestPolicy.DEADLINE)+"|PERGANTIAN_JAM");byte[] raw=body.getBytes(StandardCharsets.UTF_8);Signature signer=Signature.getInstance("SHA256withECDSA");signer.initSign(key.getPrivate());signer.update(raw);
            try(SqliteStore db=SqliteStore.background(this)){
                UnifiedGate g=new UnifiedGate(db);if(g.view().claims!=0||g.view().specialClaims!=0)throw new IllegalStateException("test database not fresh");g.bind(PhysicalAlarmReceiver.DEVICE,PhysicalAlarmReceiver.ACCOUNT,session,b64(key.getPublic().getEncoded()));g.enabled(true);
                if(!"INSTALLED".equals(g.install(b64(raw),b64(signer.sign()),t)))throw new IllegalStateException("lease rejected");
                if(!"COMMITTED".equals(new AlarmController(g,PhysicalAlarmReceiver.platform(this)).activate(UnifiedGate.Engine.V3)))throw new IllegalStateException("alarm rejected");
                String marker="PHYSICAL_ARMED pid="+android.os.Process.myPid()+" due_wall="+at+" lead_ms="+(at-System.currentTimeMillis())+" durable_claims="+g.view().claims;
                if(!e.transition(session,PhysicalEvidence.ARMED,marker,PhysicalEvidence.PREPARING))throw new IllegalStateException("arm evidence rejected");android.util.Log.i("MIN4PhysicalPilot",marker);
            }
        }catch(Exception ex){if(began){revoke();PhysicalEvidence.move(this,session,PhysicalEvidence.FAILED,"PHYSICAL_ARM_FAILED "+ex.getClass().getSimpleName(),PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED);}toast("Gagal menyiapkan uji, tidak ada pengulangan otomatis");}refresh();
    }
    private boolean revoke(){try(SqliteStore db=SqliteStore.background(this)){return "LOGOUT".equals(new AlarmController(new UnifiedGate(db),PhysicalAlarmReceiver.platform(this)).logout());}catch(RuntimeException e){return false;}}
    private void cancel(){try(PhysicalEvidence e=new PhysicalEvidence(this)){PhysicalEvidence.Run r=e.read();if(r==null)return;
        PhysicalEvidence.move(this,r.session,PhysicalEvidence.CANCEL_REQUESTED,"PHYSICAL_USER_CANCEL",PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED,PhysicalEvidence.DELIVERED,PhysicalEvidence.RUNNING,PhysicalEvidence.PASS_PENDING,PhysicalEvidence.FAIL_PENDING);
        boolean revoked=revoke();boolean stopped=stopService(new Intent(this,PhysicalPlaybackService.class));
        if(!stopped&&Arrays.asList(PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED).contains(r.status))PhysicalEvidence.move(this,r.session,revoked?PhysicalEvidence.CANCELLED:PhysicalEvidence.FAILED,"PHYSICAL_CANCEL_GATE_REVOKED="+(revoked?1:0),PhysicalEvidence.CANCEL_REQUESTED);
        if(!revoked)toast("Pembersihan alarm belum terverifikasi; jangan jadwalkan lagi. Hapus aplikasi uji bila perlu.");
    }catch(RuntimeException e){toast("Pembatalan belum terverifikasi. Hapus aplikasi uji bila perlu.");}refresh();}
    private void observe(String observation){try(PhysicalEvidence e=new PhysicalEvidence(this)){PhysicalEvidence.Run r=e.read();if(r!=null)e.observe(r.session,observation);}refresh();}
    private void copyReport(){refresh();try(PhysicalEvidence e=new PhysicalEvidence(this)){android.content.ClipboardManager c=getSystemService(android.content.ClipboardManager.class);if(c!=null){c.setPrimaryClip(ClipData.newPlainText("MIN4 uji lokal",e.report()));toast("Hasil disalin; kirim setelah internet aktif kembali");}}}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
