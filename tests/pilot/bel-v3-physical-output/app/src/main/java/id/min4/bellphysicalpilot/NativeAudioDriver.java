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
    private Long active;private AudioFocusRequest request;private MediaPlayer tone;private TextToSpeech tts;
    private boolean focusGranted=false;private Consumer<String> focusLost;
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
        active=g;focusLost=lost;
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
        int audioSession=am.generateAudioSessionId();
        if(audioSession==AudioManager.ERROR){log(g,"TONE_SESSION_ERROR");return false;}
        try{
            final MediaPlayer player=MediaPlayer.create(c,R.raw.min4_test_bell,attrs(AudioAttributes.CONTENT_TYPE_SONIFICATION),audioSession);
            if(player==null){log(g,"TONE_CREATE_ERROR");return false;}
            tone=player;
            log(g,"ANDROID_TONE_SOURCE source=LOCAL_PCM_WAV duration_ms="+player.getDuration()+" alarm_volume="+am.getStreamVolume(AudioManager.STREAM_ALARM)+" alarm_max="+am.getStreamMaxVolume(AudioManager.STREAM_ALARM));
            if(player.getDuration()<1600||player.getDuration()>2200){log(g,"TONE_DURATION_ERROR");return false;}
            player.setOnErrorListener((mp,what,extra)->{
                if(current(g)&&tone==mp){log(g,"TONE_MEDIA_ERROR "+what+" "+extra);Consumer<String> cb=focusLost;if(cb!=null)cb.accept("TONE_MEDIA_ERROR");}
                return true;
            });
            player.setOnCompletionListener(mp->{
                if(!current(g)||tone!=mp)return;
                try{releaseTone();log(g,"ANDROID_TONE_MEDIA_COMPLETED");done.run();}
                catch(RuntimeException ex){log(g,"TONE_RELEASE_ERROR");Consumer<String> cb=focusLost;if(cb!=null)cb.accept("TONE_RELEASE_ERROR");}
            });
            player.start();
            log(g,"ANDROID_TONE_ACCEPTED");
            return true;
        }catch(RuntimeException ex){log(g,"TONE_MEDIA_EXCEPTION");return false;}
    }
    private void releaseTone(){if(tone!=null){MediaPlayer t=tone;tone=null;t.release();}}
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
        AudioFocusRequest req=request;request=null;focusGranted=false;focusLost=null;
        if(req!=null){try{am.abandonAudioFocusRequest(req);}catch(RuntimeException ex){failure=true;}}
        log(g,failure?"ANDROID_RELEASE_FAILED":"ANDROID_RELEASED");
        if(failure)throw new IllegalStateException("Android audio release failed");
    }
}
