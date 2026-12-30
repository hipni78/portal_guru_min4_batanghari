package id.min4.bellphysicalpilot;

/** Sink models single-player commands; deliberately has no ToneGenerator, TTS or audio output. */
final class DryRunAudioProbe implements AudioHub.Sink {
    int starts,preemptions,stops,skips,queued,stale,urgentStarts,routineStarts,normalStarts;
    PlaybackArbiter.Kind active;
    long generation;
    @Override public synchronized void apply(PlaybackArbiter.Outcome o){
        switch(o.action){
            case START:
                // A new START can follow the completion callback for the old generation.
                active=o.next.kind;generation=o.generation;countStart(active);break;
            case PREEMPT_START:
                preemptions++;active=null;active=o.next.kind;generation=o.generation;countStart(active);break;
            case STOP:stops++;active=null;generation=o.generation;break;
            case IDLE:active=null;break;
            case SKIP:skips++;break;
            case QUEUE:queued++;break;
            case IGNORE_STALE:stale++;break;
        }
    }
    private void countStart(PlaybackArbiter.Kind k){starts++;if(k==PlaybackArbiter.Kind.ROUTINE)routineStarts++;if(k==PlaybackArbiter.Kind.SPECIAL_URGENT)urgentStarts++;if(k==PlaybackArbiter.Kind.SPECIAL_NORMAL)normalStarts++;}
}
