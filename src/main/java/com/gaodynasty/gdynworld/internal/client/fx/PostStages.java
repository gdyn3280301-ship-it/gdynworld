package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** A frame snapshot. Bucket order is the actual order of writes and last reads. */
final class PostStages<T> {
    static final int SKY=1, SOLID=2, ENTITIES=3, BLOCK_ENTITIES=4, OPAQUE=5, TRANSLUCENT=6,
            PARTICLES=7, WEATHER=8, BEFORE_TONE=9, FINAL=10;
    /** After the hands, before the GUI. Not a frame bucket: it runs on its own once world routing has finished. */
    static final int HAND=11;
    /** Script stage codes (PostStage uniform) stay stable; OPAQUE (10) and HAND (11) were added later. */
    private static final int[] CODE = {0, SKY, SOLID, ENTITIES, BLOCK_ENTITIES, TRANSLUCENT, PARTICLES, WEATHER, BEFORE_TONE, FINAL, OPAQUE, HAND};
    private final List<List<T>> buckets = new ArrayList<>(FINAL+1);
    private int mask;
    boolean planned;

    PostStages() {
        for (int i=0; i<=FINAL; i++) buckets.add(new ArrayList<>());
    }

    /** Bucket → script code (FrameInfo.x). */
    static int code(int phase) {
        for (int c=1;c<CODE.length;c++) if (CODE[c]==phase) return c;
        return 0;
    }

    static int stage(float[] tag) {
        if (tag==null) return FINAL;
        if (tag.length!=1 || !(tag[0]>=1 && tag[0]<CODE.length) || tag[0]!=(int)tag[0]) return 0;
        return CODE[(int)tag[0]];
    }

    void add(int phase, T value) {
        if (phase==0 || phase>FINAL) return;
        buckets.get(phase).add(value);
        mask |= 1<<phase;
    }

    List<T> at(int phase) { return buckets.get(phase); }
    boolean has(int phase) { return (mask & (1<<phase))!=0; }

    boolean take(int phase) {
        if (!has(phase)) return false;
        mask &= ~(1<<phase);
        return true;
    }

    void removeIf(Predicate<T> stopped) {
        if (!planned) return;
        for (int i=1;i<=FINAL;i++) if (has(i)) buckets.get(i).removeIf(stopped);
    }

    void clear() {
        if (planned || mask!=0) for (int i=1;i<=FINAL;i++) buckets.get(i).clear();
        mask=0;
        planned=false;
    }
}
