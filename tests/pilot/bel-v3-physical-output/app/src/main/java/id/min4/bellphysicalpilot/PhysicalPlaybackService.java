package id.min4.bellphysicalpilot;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.*;
import android.os.*;
import java.util.*;

/** Physical diagnostic only: one finite local event, no internet, no settings changes, no repeated alert. */
public final class PhysicalPlaybackService extends Service {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<String> trace=new ArrayList<>();
    private String session="";private AudioHub hub;private PowerManager.WakeLock wake;
    private boolean started,finished,foreground,networkAppeared,technical;
    private boolean cleanupOk=true;
    private ConnectivityManager cm;private ConnectivityManager.NetworkCallback networkWatch;
    private final Runnable watchdog=()->finish("WATCHDOG",false);
    private final Runnable guard=new Runnable(){@Override public void run(){if(finished)return;
        if(!PhysicalEvidence.state(PhysicalPlaybackService.this,session,PhysicalEvidence.RUNNING)||!PhysicalConditions.screenOff(PhysicalPlaybackService.this)||!PhysicalConditions.offline(PhysicalPlaybackService.this))finish("CANCEL_OR_STATE_CHANGED",false);
        else main.postDelayed(this,250);
    }};
    private void log(String s){if(!session.isEmpty())PhysicalEvidence.log(this,session,s);}
    private void driverLog(String s){trace.add(s);log("PHYSICAL_NATIVE "+s);}
    private boolean contains(long g,String marker){return trace.contains(g+" "+marker);}
    private void finish(String reason,boolean callbacks){
        if(finished)return;finished=true;main.removeCallbacks(watchdog);main.removeCallbacks(guard);
        boolean ok=true;
        if(hub!=null){try{hub.revoke();}catch(RuntimeException e){ok=false;}hub=null;}
        if(networkWatch!=null&&cm!=null){try{cm.unregisterNetworkCallback(networkWatch);}catch(RuntimeException e){ok=false;}networkWatch=null;}
        if(wake!=null&&wake.isHeld()){try{wake.release();}catch(RuntimeException e){ok=false;}}
        boolean wakeReleased=wake==null||!wake.isHeld();
        if(foreground){try{stopForeground(STOP_FOREGROUND_REMOVE);}catch(RuntimeException e){ok=false;}foreground=false;}
        int routine=-1,special=-1;String owner="UNKNOWN";
        if(!session.isEmpty())try(SqliteStore db=SqliteStore.background(this,session)){UnifiedGate g=new UnifiedGate(db);UnifiedGate.View v=g.view();routine=v.claims;special=v.specialClaims;owner=v.owner.name();g.logout();}catch(RuntimeException e){ok=false;}
        log("PHYSICAL_SQLITE routine_claims="+routine+" special_claims="+special+" owner_before_revoke="+owner);
        boolean running=PhysicalEvidence.state(this,session,PhysicalEvidence.RUNNING);
        boolean screen=PhysicalConditions.screenOff(this),offline=PhysicalConditions.offline(this)&&!networkAppeared;
        cleanupOk=ok&&wakeReleased;
        technical=running&&PhysicalTestPolicy.technicalPass("TTS_COMPLETE".equals(reason),callbacks,screen,offline,cleanupOk&&"V3".equals(owner),routine,special);
        log("PHYSICAL_TERMINAL reason="+reason+" callbacks="+(callbacks?1:0)+" wake_released="+(wakeReleased?1:0)+" cleanup="+(cleanupOk?1:0)+" "+PhysicalConditions.states(this));
        if(technical)PhysicalEvidence.move(this,session,PhysicalEvidence.PASS_PENDING,"PHYSICAL_TECHNICAL_PENDING_DESTROY",PhysicalEvidence.RUNNING);
        else PhysicalEvidence.move(this,session,PhysicalEvidence.FAIL_PENDING,"PHYSICAL_INCOMPLETE "+reason,PhysicalEvidence.DELIVERED,PhysicalEvidence.RUNNING);
        stopSelf();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(started)return START_NOT_STICKY;started=true;long serviceEntry=SystemClock.elapsedRealtime();
        UnifiedGate.Ticket ticket=UnifiedScheduler.ticket(intent);if(PhysicalAlarmReceiver.valid(ticket))session=ticket.session;
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);if(nm==null)throw new IllegalStateException("notification service");
            NotificationChannel channel=new NotificationChannel("min4-local-physical","MIN4 uji lokal",NotificationManager.IMPORTANCE_LOW);channel.setSound(null,null);channel.enableVibration(false);nm.createNotificationChannel(channel);
            Notification n=new Notification.Builder(this,"min4-local-physical").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("MIN4 – Uji bel lokal").setContentText("Satu uji lokal, bukan pengumuman").setOngoing(true).build();
            startForeground(3402,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);foreground=true;
            if(session.isEmpty()||!PhysicalEvidence.move(this,session,PhysicalEvidence.RUNNING,"PHYSICAL_FGS_STARTED pid="+android.os.Process.myPid()+" "+PhysicalConditions.states(this),PhysicalEvidence.DELIVERED)){finish("TICKET_NOT_ARMED",false);return START_NOT_STICKY;}
            long request=intent.getLongExtra("physical_fgs_request_elapsed",-1),startedAt=SystemClock.elapsedRealtime();
            log("PHYSICAL_TIMING_FGS request_elapsed="+request+" service_entry_elapsed="+serviceEntry+" foreground_elapsed="+startedAt+" request_to_entry_ms="+PhysicalTestPolicy.elapsedDelay(request,serviceEntry)+" request_to_foreground_ms="+PhysicalTestPolicy.elapsedDelay(request,startedAt)+" due_to_foreground_ms="+PhysicalTestPolicy.elapsedDelay(ticket.elapsedAt,startedAt));
            NativeAudioDriver driver=new NativeAudioDriver(this,this::driverLog);
            boolean screenOff=PhysicalConditions.screenOff(this),offline=PhysicalConditions.offline(this),audioAllowed=driver.allowed();
            log("PHYSICAL_TIMING_PRECHECK screen_off="+(screenOff?1:0)+" offline="+(offline?1:0)+" audio_allowed="+(audioAllowed?1:0)+" elapsed="+SystemClock.elapsedRealtime());
            if(!PhysicalTestPolicy.admissible(true,false,screenOff,offline,audioAllowed)){finish("DEVICE_POLICY_OR_SCREEN_OR_NETWORK",false);return START_NOT_STICKY;}
            cm=getSystemService(ConnectivityManager.class);if(cm==null){finish("NETWORK_SERVICE_UNAVAILABLE",false);return START_NOT_STICKY;}
            networkWatch=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){main.post(()->{networkAppeared=true;if(!finished)finish("NETWORK_REAPPEARED",false);});}};
            cm.registerNetworkCallback(new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),networkWatch);
            PowerManager pm=getSystemService(PowerManager.class);if(pm==null){finish("POWER_SERVICE_UNAVAILABLE",false);return START_NOT_STICKY;}
            wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MIN4PhysicalPilot:Output");wake.setReferenceCounted(false);wake.acquire(35000);
            log("PHYSICAL_WAKE_ACQUIRED held="+(wake.isHeld()?1:0));if(!wake.isHeld()){finish("WAKE_NOT_HELD",false);return START_NOT_STICKY;}
            main.postDelayed(watchdog,30000);main.postDelayed(guard,250);
            PlaybackLifecycle lifecycle=new PlaybackLifecycle(driver,(g,next,reason)->main.post(()->{
                if(finished)return;
                boolean evidence="TTS_COMPLETE".equals(reason)&&next&&contains(g,"FOCUS_GRANTED")&&contains(g,"ANDROID_TONE_ACCEPTED")&&contains(g,"ANDROID_TONE_MEDIA_COMPLETED")&&contains(g,"ANDROID_TTS_ON_START")&&contains(g,"ANDROID_TTS_ON_DONE")&&contains(g,"ANDROID_RELEASED")&&trace.stream().anyMatch(s->s.startsWith(g+" ANDROID_TTS_SELECTED locale=id")&&s.endsWith("network_required=0 not_installed=0"));
                if(evidence)log("PHYSICAL_NATIVE_CALLBACKS focus_granted=1 tone_accepted=1 tone_media_completed=1 tts_on_start=1 tts_on_done=1 released=1");
                finish(reason,evidence);
            }));
            hub=new AudioHub(lifecycle);
            try(SqliteStore db=SqliteStore.background(this,session)){
                if(!PhysicalEvidence.state(this,session,PhysicalEvidence.RUNNING)){finish("CANCELLED_BEFORE_CLAIM",false);return START_NOT_STICKY;}
                AudioHub.Result r=hub.routine(new UnifiedGate(db),ticket,UnifiedScheduler.now(this),driver.allowed());
                log("PHYSICAL_DURABLE_CLAIM reason="+r.claim+" action="+r.action+" generation="+r.generation);
                if(r.action!=PlaybackArbiter.Action.START)finish("CLAIM_OR_POLICY_"+r.claim,false);
            }
        }catch(RuntimeException e){finish(e.getClass().getSimpleName(),false);}
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){if(!finished)finish("DESTROYED_BEFORE_COMPLETION",false);
        if(!session.isEmpty()){
            log("PHYSICAL_SERVICE_DESTROYED");
            PhysicalEvidence.move(this,session,PhysicalEvidence.PASS,"PASS_PHYSICAL_TECHNICAL (no acoustic measurement)",PhysicalEvidence.PASS_PENDING);
            PhysicalEvidence.move(this,session,PhysicalEvidence.FAILED,"PHYSICAL_TECHNICAL_NOT_PASS",PhysicalEvidence.FAIL_PENDING);
            PhysicalEvidence.move(this,session,cleanupOk?PhysicalEvidence.CANCELLED:PhysicalEvidence.FAILED,"PHYSICAL_CANCEL_TERMINAL cleanup="+(cleanupOk?1:0),PhysicalEvidence.CANCEL_REQUESTED);
        }super.onDestroy();}
    @Override public IBinder onBind(Intent intent){return null;}
}
