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
    private TextView status,report,voice,manualStatus;private Button arm,stop,witness,retest,manualButton,manualWitness;private TextToSpeech catalog;
    private boolean resumed;private PhysicalManualOutput manual;
    private boolean voiceReady,probing;private int probeVersion;
    private final Runnable polling=new Runnable(){@Override public void run(){refresh();main.postDelayed(this,1000);}};
    private static final int GREEN=0xff16654e,DARK=0xff172d29;
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView label(LinearLayout root,String s,int size){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(DARK);v.setPadding(0,dp(5),0,dp(5));root.addView(v);return v;}
    private Button button(LinearLayout root,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->action.run());root.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    @Override public void onCreate(Bundle saved){super.onCreate(saved);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(20));scroll.addView(root);setContentView(scroll);
        TextView title=label(root,"MIN4 · Uji bel lokal",25);title.setTextColor(GREEN);title.setTypeface(null,1);
        label(root,"Aplikasi diagnostik mandiri. Tidak masuk akun, tidak terhubung ke portal. Satu bel per konfirmasi. Versi 0.4.",14);
        status=label(root,"Memeriksa kondisi...",15);voice=label(root,"Suara Indonesia offline: belum diperiksa",14);
        button(root,"Periksa suara offline",this::probeVoice);
        button(root,"Buka pengaturan suara Indonesia",this::openInstaller);
        button(root,"Buka izin alarm tepat waktu",this::openExact);
        button(root,"Izinkan notifikasi uji",this::requestNotifications);
        label(root,"Aktifkan mode pesawat, matikan Wi-Fi jika masih menyala, dan gunakan mode suara normal. Opsional: aktifkan hemat baterai. Aplikasi tidak mengubah setelan HP.",14);
        arm=button(root,"Siapkan satu bel uji",this::confirmArm);
        label(root,"Setelah waktu tampil, kunci layar. Uji normal: tunggu sampai 35 detik setelah target. Bel yang terlambat di luar batas 10 detik tidak boleh diputar. Jangan menguji saat menunggu panggilan penting.",14);
        stop=button(root,"Batalkan uji / hentikan",this::cancel);
        witness=button(root,"Catat suara bel terjadwal yang terdengar",()->chooseWitness(false));
        button(root,"Salin hasil diagnostik",this::copyReport);
        retest=button(root,"Arsipkan hasil dan siapkan uji baru",this::confirmRetest);
        manualButton=button(root,"Uji nada dan narasi langsung",this::confirmManual);
        manualStatus=label(root,"Uji suara langsung: belum dijalankan",14);
        manualWitness=button(root,"Catat suara uji langsung yang terdengar",()->chooseWitness(true));
        report=label(root,"",12);report.setTextIsSelectable(true);report.setTypeface(android.graphics.Typeface.MONOSPACE);
        refresh();
    }
    @Override protected void onResume(){super.onResume();resumed=true;main.removeCallbacks(polling);refresh();main.postDelayed(polling,1000);}
    @Override protected void onPause(){resumed=false;if(manual!=null)manual.stop();main.removeCallbacks(polling);super.onPause();}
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
                boolean revoked=revoke(r.session);
                PhysicalEvidence.log(this,r.session,"PHYSICAL_EXPIRY_GATE_REVOKED="+(revoked?1:0));
                if(!revoked)toast("Pembersihan belum terverifikasi; jangan jadwalkan ulang.");
            }
            r=e.read();
        }
        boolean ready=exact()&&notified()&&allowed()&&PhysicalConditions.offline(this)&&voiceReady;
        String text="Alarm tepat: "+(exact()?"diizinkan":"belum diizinkan")+"  |  Notifikasi: "+(notified()?"diizinkan":"belum")+"\nOffline: "+(PhysicalConditions.offline(this)?"YA":"BELUM")+"  |  Kebijakan suara: "+(allowed()?"SIAP":"DIBLOKIR");
        if(r!=null)text+="\nStatus uji: "+r.status+"\nTarget: "+Instant.ofEpochMilli(r.due).atOffset(ZoneOffset.ofHours(7)).format(DateTimeFormatter.ofPattern("HH:mm:ss 'WIB'"))+"\nSaksi pengguna: "+(r.observation.isEmpty()?"belum dicatat":r.observation)+" (observation="+(r.observation.isEmpty()?"NOT_RECORDED":r.observation)+")";
        boolean terminal=r!=null&&PhysicalTestPolicy.terminal(r.status),manualActive=manualActive();
        text+="\nArsip uji: "+e.archiveCount();
        status.setText(text);arm.setEnabled(r==null&&ready&&!manualActive);stop.setEnabled(manualActive||(r!=null&&!terminal));
        witness.setEnabled(terminal);manualWitness.setEnabled(manual!=null&&manual.canObserve()&&!manualActive);retest.setEnabled(terminal&&!manualActive&&e.archiveCount()<20);
        manualButton.setEnabled(r==null&&ready&&!manualActive&&resumed&&PhysicalConditions.screenOn(this));report.setText(e.report());
    }catch(RuntimeException e){status.setText("Bukti lokal tidak dapat dibaca; uji tidak diizinkan.");arm.setEnabled(false);retest.setEnabled(false);manualButton.setEnabled(false);}}
    private void confirmArm(){new AlertDialog.Builder(this).setTitle("Konfirmasi uji lokal").setMessage("Satu nada bel lokal dan narasi uji akan dijadwalkan sebagai alarm Android yang terlihat di sistem. Tidak ada pengumuman atau pengiriman ke orang lain. Kunci layar setelah waktu target ditampilkan. Lanjutkan?").setNegativeButton("Tidak",null).setPositiveButton("Ya, jadwalkan",(d,w)->armNow()).show();}
    private static String b64(byte[] x){return Base64.getUrlEncoder().withoutPadding().encodeToString(x);}
    private void armNow(){String session=PhysicalTestPolicy.newSession(UUID.randomUUID());boolean began=false;String stage="PRECHECK";
        try(PhysicalEvidence e=new PhysicalEvidence(this)){
            if(manualActive()||!exact()||!notified()||!allowed()||!PhysicalConditions.offline(this)||!voiceReady){toast("Prasyarat berubah; pengujian tidak dijadwalkan");return;}
            UnifiedGate.Time t=UnifiedScheduler.now(this);long at=PhysicalTestPolicy.due(t.wall),end=Math.min(t.wall+PhysicalTestPolicy.LEASE,Instant.ofEpochMilli(t.wall).atOffset(ZoneOffset.ofHours(7)).toLocalDate().plusDays(1).atStartOfDay().toInstant(ZoneOffset.ofHours(7)).toEpochMilli());
            if(t.boot<0||!PhysicalTestPolicy.fits(t.wall,at,end)){toast("Waktu/boot tidak memenuhi batas uji; coba lagi nanti");return;}
            if(!(began=e.begin(session,at,Math.addExact(t.elapsed,at-t.wall),t.boot))){toast("Arsipkan hasil terminal dahulu; tidak ada pengulangan otomatis");return;}
            stage="LEASE_SIGN";
            KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));KeyPair key=gen.generateKeyPair();
            String body=String.join("\n","MIN4-OFFLINE-TEST-V1",PhysicalAlarmReceiver.DEVICE,PhysicalAlarmReceiver.ACCOUNT,session,"1",""+t.wall,""+end,Lease.date(t.wall),"physical-one-shot","1","1",at+"|"+(at+PhysicalTestPolicy.DEADLINE)+"|PERGANTIAN_JAM");byte[] raw=body.getBytes(StandardCharsets.UTF_8);Signature signer=Signature.getInstance("SHA256withECDSA");signer.initSign(key.getPrivate());signer.update(raw);
            stage="SESSION_DB_OPEN";
            try(SqliteStore db=SqliteStore.background(this,session)){
                stage="LEASE_INSTALL";
                UnifiedGate g=new UnifiedGate(db);if(g.view().claims!=0||g.view().specialClaims!=0)throw new IllegalStateException("test database not fresh");g.bind(PhysicalAlarmReceiver.DEVICE,PhysicalAlarmReceiver.ACCOUNT,session,b64(key.getPublic().getEncoded()));g.enabled(true);
                if(!"INSTALLED".equals(g.install(b64(raw),b64(signer.sign()),t)))throw new IllegalStateException("lease rejected");
                stage="ALARM_ACTIVATE";
                if(!"COMMITTED".equals(new AlarmController(g,PhysicalAlarmReceiver.platform(this)).activate(UnifiedGate.Engine.V3)))throw new IllegalStateException("alarm rejected");
                stage="ARM_COMMIT";
                String marker="PHYSICAL_ARMED pid="+android.os.Process.myPid()+" due_wall="+at+" lead_ms="+(at-System.currentTimeMillis())+" durable_claims="+g.view().claims;
                if(!e.transition(session,PhysicalEvidence.ARMED,marker,PhysicalEvidence.PREPARING))throw new IllegalStateException("arm evidence rejected");android.util.Log.i("MIN4PhysicalPilot",marker);
            }
        }catch(Exception ex){if(began){boolean revoked=revoke(session);PhysicalEvidence.move(this,session,PhysicalEvidence.FAILED,"PHYSICAL_ARM_FAILED "+ex.getClass().getSimpleName()+" stage="+stage+" gate_revoked="+(revoked?1:0),PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED);}toast("Gagal menyiapkan uji, tidak ada pengulangan otomatis");}refresh();
    }
    private boolean revoke(String session){try(SqliteStore db=SqliteStore.background(this,session)){
        UnifiedGate gate=new UnifiedGate(db);UnifiedScheduler.AndroidPlatform platform=PhysicalAlarmReceiver.platform(this);
        return "LOGOUT".equals(new AlarmController(gate,platform).logout())&&platform.records().isEmpty()&&gate.scope(UnifiedScheduler.now(this))==null&&gate.view().owner==UnifiedGate.Engine.LEGACY;
    }catch(RuntimeException e){return false;}}
    private boolean manualActive(){return manual!=null&&manual.active();}
    private void confirmRetest(){new AlertDialog.Builder(this).setTitle("Arsipkan hasil sebelumnya?")
        .setMessage("Alarm lama akan dicabut dan hasil lengkap disimpan. Tidak ada alarm baru sampai Bapak/Ibu mengonfirmasi jadwal baru.").setNegativeButton("Tidak",null)
        .setPositiveButton("Ya, arsipkan",(d,w)->{
            try(PhysicalEvidence e=new PhysicalEvidence(this)){PhysicalEvidence.Run r=e.read();
                if(r==null||!PhysicalTestPolicy.terminal(r.status)||manualActive())return;
                boolean revoked=revoke(r.session),empty=PhysicalAlarmReceiver.platform(this).records().isEmpty();
                if(e.archiveTerminal(r.session,revoked,empty,manualActive())){android.util.Log.i("MIN4PhysicalPilot","PHYSICAL_USER_RETEST_ARCHIVED gate_revoked=1 alarm_ledger_empty=1");toast("Hasil diarsipkan. Tidak ada alarm aktif.");}
                else toast("Arsip/pembersihan belum terverifikasi; uji baru tidak diizinkan.");
            }catch(RuntimeException ex){toast("Arsip belum terverifikasi; jangan jadwalkan ulang.");}refresh();
        }).show();}
    private void confirmManual(){new AlertDialog.Builder(this).setTitle("Konfirmasi uji suara langsung")
        .setMessage("Nada bel lokal akan diputar lebih dahulu, lalu narasi uji, bukan alarm atau pengumuman. Tetap di layar ini, mode pesawat dan Wi-Fi mati.").setNegativeButton("Tidak",null)
        .setPositiveButton("Ya, uji suara",(d,w)->{
            if(manualActive()||!resumed||!voiceReady)return;
            manualStatus.setText("Uji suara langsung: BERJALAN");
            manual=new PhysicalManualOutput(this,()->resumed,result->{manualStatus.setText("Uji suara langsung: "+result);refresh();});
            manual.start();refresh();
        }).show();}
    private void cancel(){if(manualActive()){manual.stop();refresh();return;}try(PhysicalEvidence e=new PhysicalEvidence(this)){PhysicalEvidence.Run r=e.read();if(r==null)return;
        PhysicalEvidence.move(this,r.session,PhysicalEvidence.CANCEL_REQUESTED,"PHYSICAL_USER_CANCEL",PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED,PhysicalEvidence.DELIVERED,PhysicalEvidence.RUNNING,PhysicalEvidence.PASS_PENDING,PhysicalEvidence.FAIL_PENDING);
        boolean revoked=revoke(r.session);boolean stopped=stopService(new Intent(this,PhysicalPlaybackService.class));
        if(!stopped&&Arrays.asList(PhysicalEvidence.PREPARING,PhysicalEvidence.ARMED).contains(r.status))PhysicalEvidence.move(this,r.session,revoked?PhysicalEvidence.CANCELLED:PhysicalEvidence.FAILED,"PHYSICAL_CANCEL_GATE_REVOKED="+(revoked?1:0),PhysicalEvidence.CANCEL_REQUESTED);
        if(!revoked)toast("Pembersihan alarm belum terverifikasi; jangan jadwalkan lagi. Hapus aplikasi uji bila perlu.");
    }catch(RuntimeException e){toast("Pembatalan belum terverifikasi. Hapus aplikasi uji bila perlu.");}refresh();}
    private void chooseWitness(boolean direct){
        String[] labels={"Nada bel DAN narasi","Hanya nada bel","Hanya narasi","Tidak terdengar keduanya"};
        String[] values={"HEARD_BOTH","TONE_ONLY","SPEECH_ONLY","NOT_HEARD"};
        new AlertDialog.Builder(this).setTitle(direct?"Apa yang Bapak/Ibu dengar pada uji langsung?":"Apa yang terdengar dari bel terjadwal?")
            .setItems(labels,(d,which)->{if(direct){if(manual!=null&&manual.observe(values[which]))toast("Saksi uji langsung: "+labels[which]);}else observe(values[which]);refresh();})
            .setNegativeButton("Batal",null).show();
    }
    private void observe(String observation){try(PhysicalEvidence e=new PhysicalEvidence(this)){PhysicalEvidence.Run r=e.read();if(r!=null)e.observe(r.session,observation);}refresh();}
    private void copyReport(){refresh();try(PhysicalEvidence e=new PhysicalEvidence(this)){android.content.ClipboardManager c=getSystemService(android.content.ClipboardManager.class);if(c!=null){c.setPrimaryClip(ClipData.newPlainText("MIN4 uji lokal",e.fullReport()));toast("Hasil disalin; kirim setelah internet aktif kembali");}}}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
