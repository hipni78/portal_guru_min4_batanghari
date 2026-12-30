package id.min4.bellphysicalpilot;

import android.app.NotificationManager;
import android.content.Context;
import android.media.*;
import android.os.*;
import android.speech.tts.*;
import java.util.*;
import java.util.function.Consumer;

/** Android API pilot only. Actual tone, focus and offline Indonesian TTS APIs.
 * No network, no volume changes, no production content. Caller runs on main looper. */
final class NativeAudioDriver implements PlaybackLifecycle.Driver {
    private final Context c;private final Handler h=new Handler(Looper.getMainLooper());
    private final AudioManager am;private final NotificationManager nm;private final Consumer<String> evidence;
    private boolean personalMuted;
    private Long active;private AudioFocusRequest request;private ToneGenerator tone;private TextToSpeech tts;
    private boolean focusGranted=false;
    NativeAudioDriver(Context c,Consumer<String> evidence){this.c=c.getApplicationContext();am=c.getSystemService(AudioManager.class);nm=c.getSystemService(NotificationManager.class);this.evidence=evidence;}
    void mute(boolean muted){personalMuted=muted;}
    private void log(long g,String s){evidence.accept(g+" "+s);}
    private boolean current(long g){return active!=null&&active==g;}
    @Override public boolean allowed(){
        // Conservative proposed policy: all DND modes count as silent; never bypass OS settings.
        return !personalMuted&&am!=null&&nm!=null&&am.getRingerMode()==AudioManager.RINGER_MODE_NORMAL
            &&am.getStreamVolume(AudioManager.STREAM_ALARM)>0
            &&nm.getCurrentInterruptionFilter()==NotificationManager.INTERRUPTION_FILTER_ALL;
    }
    private AudioAttributes attrs(int content){return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(content).build();}
    @Override public boolean focus(long g,Consumer<String> lost){
        if(active!=null||!allowed())return false;
        active=g;
        request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs(AudioAttributes.CONTENT_TYPE_SONIFICATION))
            .setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(change->{if(current(g)&&change<0){log(g,"FOCUS_LOSS "+change);lost.accept("FOCUS_LOST");}},h).build();
        focusGranted=am.requestAudioFocus(request)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        log(g,focusGranted?"FOCUS_GRANTED":"FOCUS_DENIED");
        if(focusGranted)monitor(g,lost);
        return focusGranted;
    }
    private void monitor(long g,Consumer<String> lost){h.postDelayed(()->{
        if(!current(g))return;
        if(!allowed()){log(g,"POLICY_STOP");lost.accept("POLICY_CHANGED");}else monitor(g,lost);
    },250);}
    @Override public boolean tone(long g,Runnable done){
        if(!current(g)||!focusGranted||!allowed())return false;
        tone=new ToneGenerator(AudioManager.STREAM_ALARM,30);
        // Basic signaling beep only. Duration completion is a timer, not acoustic measurement.
        if(!tone.startTone(ToneGenerator.TONE_PROP_BEEP,700)){log(g,"TONE_REJECTED");return false;}
        log(g,"ANDROID_TONE_ACCEPTED");
        h.postDelayed(()->{if(!current(g))return;try{releaseTone();log(g,"ANDROID_TONE_TIMER_DONE");done.run();}
            catch(RuntimeException e){log(g,"TONE_TIMER_ERROR");/* lifecycle watchdog will fail closed */}},850);
        return true;
    }
    private void releaseTone(){if(tone!=null){ToneGenerator t=tone;tone=null;try{t.stopTone();}finally{t.release();}}}
    private static boolean notInstalled(Voice v){return v.getFeatures()!=null&&v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);}
    private static boolean eligible(Voice v){return v!=null&&TtsVoicePolicy.eligible(v.getLocale(),v.isNetworkConnectionRequired(),notInstalled(v));}
    @Override public boolean speech(long g,PlaybackLifecycle.SpeechCompletion completion){
        if(!current(g)||!allowed())return false;
        try{
            tts=new TextToSpeech(c,status->h.post(()->{
                if(!current(g))return;
                if(status!=TextToSpeech.SUCCESS||tts==null){log(g,"BLOCKED_TTS_ENGINE_INIT");completion.finish(false,"TTS_ENGINE_INIT");return;}
                try{
                    if(!allowed()){completion.finish(false,"POLICY_CHANGED");return;}
                    int lang=tts.setLanguage(Locale.forLanguageTag("id-ID"));
                    // Diagnose catalog and language separately; an installed offline voice is still mandatory.
                    Set<Voice> voices=tts.getVoices();
                    List<Voice> candidates=new ArrayList<>();int total=0,indonesian=0,offline=0,notInstalled=0,modernRaw=0,legacyRaw=0;
                    if(voices!=null)for(Voice v:voices){
                        if(v==null||v.getLocale()==null)continue;
                        total++;
                        String raw=v.getLocale().getLanguage();
                        if("id".equals(raw))modernRaw++;
                        if("in".equals(raw))legacyRaw++;
                        if(!TtsVoicePolicy.indonesian(v.getLocale()))continue;
                        indonesian++;
                        if(v.isNetworkConnectionRequired())continue;
                        offline++;
                        if(notInstalled(v)){notInstalled++;continue;}
                        if(eligible(v))candidates.add(v);
                    }
                    candidates.sort(Comparator.comparing(Voice::getName));
                    log(g,"ANDROID_TTS_CATALOG locale_status="+lang+" voices="+total+" id_voices="+indonesian+" id_offline="+offline+" id_not_installed="+notInstalled+" id_candidates="+candidates.size());
                    log(g,"ANDROID_TTS_LANGUAGE_CODES id_raw="+modernRaw+" in_raw="+legacyRaw);
                    if(candidates.isEmpty()){log(g,"BLOCKED_TTS_ID_OFFLINE_UNAVAILABLE");completion.finish(false,"TTS_ID_OFFLINE_UNAVAILABLE");return;}
                    Voice actual=null;
                    for(Voice v:candidates){
                        if(tts.setVoice(v)!=TextToSpeech.SUCCESS)continue;
                        Voice returned=tts.getVoice();
                        // Revalidate the engine-selected voice, not just the requested catalog entry.
                        if(eligible(returned)&&Objects.equals(v.getName(),returned.getName())){actual=returned;break;}
                    }
                    if(actual==null){log(g,"BLOCKED_TTS_VOICE_REJECTED");completion.finish(false,"TTS_VOICE_REJECTED");return;}
                    log(g,"ANDROID_TTS_SELECTED locale="+actual.getLocale().toLanguageTag()+" raw="+actual.getLocale().getLanguage()+" network_required=0 not_installed=0");
                    if(tts.setAudioAttributes(attrs(AudioAttributes.CONTENT_TYPE_SPEECH))!=TextToSpeech.SUCCESS){completion.finish(false,"TTS_ATTRIBUTES_REJECTED");return;}
                    final String utterance="MIN4_DUMMY_"+g;
                    final boolean[] started={false}; // main looper only
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
                        @Override public void onStart(String id){h.post(()->{if(current(g)&&utterance.equals(id)&&!started[0]){started[0]=true;log(g,"ANDROID_TTS_ON_START");}});}
                        @Override public void onDone(String id){h.post(()->{if(current(g)&&utterance.equals(id)){log(g,"ANDROID_TTS_ON_DONE");completion.finish(started[0],started[0]?"TTS_COMPLETE":"TTS_DONE_WITHOUT_START");}});}
                        @Override public void onError(String id){error(id,"TTS_ERROR");}
                        @Override public void onError(String id,int code){error(id,"TTS_ERROR_"+code);}
                        @Override public void onStop(String id,boolean interrupted){error(id,"TTS_STOP");}
                        private void error(String id,String why){h.post(()->{if(current(g)&&utterance.equals(id)){log(g,why);completion.finish(false,why);}});}
                    });
                    if(tts.speak("Pengujian lokal MIN empat. Ini bukan pengumuman.",TextToSpeech.QUEUE_FLUSH,new Bundle(),utterance)!=TextToSpeech.SUCCESS){completion.finish(false,"TTS_SPEAK_REJECTED");return;}
                    log(g,"ANDROID_TTS_REQUEST_ACCEPTED");
                }catch(RuntimeException e){log(g,"TTS_EXCEPTION");completion.finish(false,"TTS_EXCEPTION");}
            }));
            return true;
        }catch(RuntimeException ex){log(g,"TTS_CONSTRUCTOR_EXCEPTION");return false;}
    }
    @Override public void timeout(long g,Runnable expired){h.postDelayed(()->{if(current(g)){log(g,"WATCHDOG");expired.run();}},25000);}
    @Override public void release(long g){
        if(!current(g))return;
        active=null; boolean failure=false;
        try{releaseTone();}catch(RuntimeException ex){failure=true;}
        TextToSpeech engine=tts;tts=null;
        if(engine!=null){try{engine.stop();}catch(RuntimeException ex){failure=true;}try{engine.shutdown();}catch(RuntimeException ex){failure=true;}}
        AudioFocusRequest req=request;request=null;focusGranted=false;
        if(req!=null){try{am.abandonAudioFocusRequest(req);}catch(RuntimeException ex){failure=true;}}
        log(g,failure?"ANDROID_RELEASE_FAILED":"ANDROID_RELEASED");
        if(failure)throw new IllegalStateException("Android audio release failed");
    }
}
