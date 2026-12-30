package id.min4.belloutputpilot;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.*;
import android.os.*;
import java.util.*;

/** Only used by the disposable emulator pilot. Non-sticky, one signed scheduled event,
 * bounded CPU wake lock, native audio lifecycle. No production messages or FCM. */
public final class BackgroundPlaybackService extends Service {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<String> trace=new ArrayList<>();
    private AudioHub hub;
    private PowerManager.WakeLock wake;
    private boolean started,finished,foreground,networkAppeared;
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback networkWatch;
    private final Runnable watchdog=()->finish("SERVICE_WATCHDOG",false);
    private void log(String s){BackgroundAlarmReceiver.log(s);}
    private void driverLog(String s){trace.add(s);log("BG_NATIVE "+s);}
    private boolean disconnected(){
        if(cm==null||cm.getActiveNetwork()!=null)return false;
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities cap=cm.getNetworkCapabilities(n);
            if(cap!=null&&cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))return false;
        }
        return android.provider.Settings.Global.getInt(getContentResolver(),android.provider.Settings.Global.AIRPLANE_MODE_ON,0)==1;
    }
    private boolean stateOk(){return "interactive=0 idle=1 power_save=1".equals(BackgroundAlarmReceiver.states(this));}
    private boolean contains(long g,String marker){return trace.contains(g+" "+marker);}
    private void finish(String reason,boolean success){
        if(finished)return;finished=true;
        main.removeCallbacks(watchdog);
        if(hub!=null){try{hub.revoke();}catch(RuntimeException e){success=false;reason="HUB_REVOKE_FAILED";}hub=null;}
        if(networkWatch!=null&&cm!=null){try{cm.unregisterNetworkCallback(networkWatch);}catch(RuntimeException e){success=false;reason="NETWORK_WATCH_RELEASE_FAILED";}networkWatch=null;}
        if(wake!=null&&wake.isHeld()){try{wake.release();}catch(RuntimeException e){success=false;reason="WAKE_RELEASE_FAILED";}}
        boolean released=wake==null||!wake.isHeld();
        log("ANDROID_BG_SERVICE_RELEASE wake_released="+(released?1:0)+" "+BackgroundAlarmReceiver.states(this));
        if(foreground){try{stopForeground(STOP_FOREGROUND_REMOVE);}catch(RuntimeException e){success=false;reason="STOP_FOREGROUND_FAILED";}foreground=false;}
        if(success&&released)log("PASS_ANDROID_BG_OUTPUT");
        else log("FAIL_ANDROID_BG_OUTPUT "+reason);
        stopSelf();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(started){log("ANDROID_BG_EXTRA_START_IGNORED");return START_NOT_STICKY;}
        started=true;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            NotificationChannel ch=new NotificationChannel("min4-test-bg","MIN4 isolated test",NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null,null);ch.enableVibration(false);nm.createNotificationChannel(ch);
            Notification n=new Notification.Builder(this,"min4-test-bg").setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("MIN4 — uji bel lokal").setContentText("Pengujian terisolasi, bukan pengumuman").setOngoing(true).build();
            startForeground(3401,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);foreground=true;
            log("ANDROID_BG_FGS_STARTED pid="+android.os.Process.myPid()+" "+BackgroundAlarmReceiver.states(this));
            UnifiedGate.Ticket ticket=UnifiedScheduler.ticket(intent);
            if(!BackgroundAlarmReceiver.valid(ticket)||!stateOk()){finish("TICKET_OR_POWER_STATE_BLOCKED",false);return START_NOT_STICKY;}
            cm=getSystemService(ConnectivityManager.class);
            if(!disconnected()){finish("NETWORK_NOT_DISCONNECTED",false);return START_NOT_STICKY;}
            networkWatch=new ConnectivityManager.NetworkCallback(){
                @Override public void onAvailable(Network n){main.post(()->{networkAppeared=true;if(!finished)finish("NETWORK_REAPPEARED",false);});}
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),networkWatch);
            PowerManager pm=getSystemService(PowerManager.class);
            wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MIN4Pilot:BackgroundOutput");
            wake.setReferenceCounted(false);wake.acquire(35000);
            log("ANDROID_BG_WAKE_ACQUIRED held="+(wake.isHeld()?1:0));
            main.postDelayed(watchdog,30000);
            NativeAudioDriver driver=new NativeAudioDriver(this,this::driverLog);
            PlaybackLifecycle lifecycle=new PlaybackLifecycle(driver,(g,next,reason)->main.post(()->{
                if(finished)return;
                boolean evidence="TTS_COMPLETE".equals(reason)&&next&&contains(g,"FOCUS_GRANTED")&&contains(g,"ANDROID_TONE_ACCEPTED")
                    &&contains(g,"ANDROID_TONE_TIMER_DONE")&&contains(g,"ANDROID_TTS_ON_START")&&contains(g,"ANDROID_TTS_ON_DONE")&&contains(g,"ANDROID_RELEASED")
                    &&trace.stream().anyMatch(s->s.startsWith(g+" ANDROID_TTS_SELECTED locale=id")&&s.endsWith("network_required=0 not_installed=0"));
                boolean state=stateOk(),offline=disconnected()&&!networkAppeared;
                log("ANDROID_BG_TERMINAL reason="+reason+" callbacks="+(evidence?1:0)+" offline="+(offline?1:0)+" "+BackgroundAlarmReceiver.states(this));
                if(evidence&&state&&offline)log("ANDROID_BG_OUTPUT_CALLBACK focus_granted=1 tone_accepted=1 tts_on_start=1 tts_on_done=1 released=1");
                finish(reason,evidence&&state&&offline);
            }));
            hub=new AudioHub(lifecycle);
            try(SqliteStore db=SqliteStore.background(this)){
                AudioHub.Result r=hub.routine(new UnifiedGate(db),ticket,UnifiedScheduler.now(this),driver.allowed());
                log("ANDROID_BG_DURABLE_CLAIM reason="+r.claim+" action="+r.action+" generation="+r.generation);
                if(r.action!=PlaybackArbiter.Action.START)finish("CLAIM_OR_POLICY_"+r.claim,false);
            }
        }catch(RuntimeException e){finish(e.getClass().getSimpleName(),false);}
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){
        if(!finished)finish("DESTROYED_BEFORE_COMPLETION",false);
        log("ANDROID_BG_SERVICE_DESTROYED");
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent i){return null;}
}
