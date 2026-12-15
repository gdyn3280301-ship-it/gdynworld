package com.gaodynasty.gdynworld.api.script.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;
import java.util.function.DoubleConsumer;

/** Script-owned sequence. Advance with elapsed game seconds. No global listeners or wall clock. */
public final class EffectTimeline {
    private record Cue(double start,double end,DoubleConsumer action) {}
    private final ArrayList<Cue> cues=new ArrayList<>();
    private double previous=-1;
    private boolean stopped,dispatching;

    public EffectTimeline at(double seconds,Runnable action) {
        Objects.requireNonNull(action);
        return during(seconds,seconds,p->action.run());
    }

    /** Reports progress in [0,1], including a final 1 even when the whole interval was skipped. */
    public EffectTimeline during(double start,double end,DoubleConsumer action) {
        if(previous>=0 || stopped) throw new IllegalStateException("Timeline already started");
        if(!Double.isFinite(start) || !Double.isFinite(end) || start<0 || end<start)
            throw new IllegalArgumentException("Invalid effect interval");
        cues.add(new Cue(start,end,Objects.requireNonNull(action)));
        return this;
    }

    /** Returns true while more updates remain. */
    public boolean advance(double seconds) {
        if(dispatching) throw new IllegalStateException("Recursive timeline advance");
        if(!Double.isFinite(seconds) || seconds<0 || seconds<previous)
            throw new IllegalArgumentException("Expected nondecreasing elapsed seconds");
        if(stopped || seconds==previous) return !stopped;
        if(previous<0) cues.sort(Comparator.comparingDouble(Cue::start));
        double last=previous;
        previous=seconds;
        dispatching=true;
        boolean pending=false;
        try {
            for(var cue:cues) {
                if(stopped) break;
                if(cue.start>seconds) { pending=true; break; }
                if(last>=cue.end) continue;
                pending|=seconds<cue.end;
                cue.action.accept(seconds>=cue.end?1:(seconds-cue.start)/(cue.end-cue.start));
            }
            if(!pending) stop();
            return !stopped;
        } finally {
            dispatching=false;
            if(stopped) cues.clear();
        }
    }

    public void stop() {
        stopped=true;
        if(!dispatching) cues.clear();
    }
}
