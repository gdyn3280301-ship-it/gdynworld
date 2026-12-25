package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.Arrays;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL33C.*;

/** Render thread only. Timestamp pairs can overlap without owning GL_TIME_ELAPSED. */
final class RenderTimers implements AutoCloseable {
    enum Stage { WORLD, BLOOM, EFFECTS, HDR, VIEW, SHADOW, SURFACE, POST, DIRECTIONAL }
    static final Stage[] STAGES=Stage.values();
    static final int N=STAGES.length;
    private static final int RING=4;
    private static final int PASSES = 48;
    private final int[] queries;
    private int[] passQueries;
    private final String[] names = new String[RING * PASSES];
    private final int[] counts = new int[RING];
    final java.util.Map<String,long[]> passes = new java.util.HashMap<>();

    // Only enabled with the profiler. The world end timestamp fences the same ring slot.
    boolean beginPass(String name) {
        if (!recording || !gpu() || counts[slot] == PASSES) return false;
        if (passQueries == null) {
            passQueries = new int[RING * PASSES * 2];
            glGenQueries(passQueries);
        }
        int i = slot * PASSES + counts[slot]++;
        names[i] = name;
        glQueryCounter(passQueries[2*i], GL_TIMESTAMP);
        return true;
    }

    void endPass() {
        glQueryCounter(passQueries[2*(slot * PASSES + counts[slot])-1], GL_TIMESTAMP);
    }

    private void collectPasses(int ring) {
        for (int j = 0; j < counts[ring]; j++) {
            int i = ring * PASSES + j;
            long ns = glGetQueryObjectui64(passQueries[2*i+1], GL_QUERY_RESULT)
                    - glGetQueryObjectui64(passQueries[2*i], GL_QUERY_RESULT);
            if (ns >= 0 && ns <= 60_000_000_000L) {
                long[] values = passes.computeIfAbsent(names[i], k -> new long[3]);
                values[0] += ns;
                values[1] = Math.max(values[1], ns);
                values[2]++;
                if (tap != null) tap.time(names[i], ns/1e6);
            }
            names[i] = null;
        }
        counts[ring] = 0;
    }
    private final int[] pending=new int[RING],last=new int[RING];
    private final long[] start=new long[N];
    final long[] sum=new long[N],peak=new long[N];
    /** 要每一帧的数，不只是平均。 */
    RenderProfile.Tap tap;
    int samples,skipped;
    long lastWorld;
    private int slot,mask;
    private boolean recording;

    static boolean supported() {
        var caps=GL.getCapabilities();
        return (caps.OpenGL33 || caps.GL_ARB_timer_query) && glGetQueryi(GL_TIMESTAMP,GL_QUERY_COUNTER_BITS)>=32;
    }

    RenderTimers(boolean gpu) {
        queries=gpu?new int[RING*N*2]:null;
        if(gpu) glGenQueries(queries);
    }

    boolean gpu() { return queries!=null; }

    void next() {
        finish();
        if(gpu()) {
            for(int i=0;i<RING;i++) {
                if(pending[i]==0 || glGetQueryObjecti(last[i],GL_QUERY_RESULT_AVAILABLE)==0) continue;
                // All earlier queries of the same type are ready once the last timestamp is ready.
                for(int j=0;j<N;j++) if((pending[i] & (1<<j))!=0) {
                    int k=(i*N+j)*2;
                    add(j,glGetQueryObjectui64(queries[k+1],GL_QUERY_RESULT)-glGetQueryObjectui64(queries[k],GL_QUERY_RESULT));
                }
                collectPasses(i);
                pending[i]=0;
                samples++;
                if(tap!=null) tap.frame();
            }
            slot=(slot+1)%RING;
            for(int i=0;i<RING && pending[slot]!=0;i++) slot=(slot+1)%RING;
            if(pending[slot]!=0) { skipped++; return; }
        }
        recording=true;
        mask=0;
        begin(Stage.WORLD);
    }

    void begin(Stage stage) {
        if(!recording) return;
        int i=stage.ordinal();
        if(gpu()) glQueryCounter(queries[(slot*N+i)*2],GL_TIMESTAMP);
        else start[i]=System.nanoTime();
    }

    void end(Stage stage) {
        if(!recording) return;
        int i=stage.ordinal();
        if(gpu()) {
            int id=queries[(slot*N+i)*2+1];
            glQueryCounter(id,GL_TIMESTAMP);
            last[slot]=id;
        } else add(i,System.nanoTime()-start[i]);
        mask|=1<<i;
    }

    void finish() {
        if(!recording) return;
        end(Stage.WORLD);
        if(gpu()) pending[slot]=mask;
        else {
            samples++;
            if(tap!=null) tap.frame();
        }
        recording=false;
    }

    private void add(int i,long ns) {
        if(ns<0 || ns>60_000_000_000L) return;
        if(i==Stage.WORLD.ordinal()) lastWorld=ns;
        sum[i]+=ns;
        peak[i]=Math.max(peak[i],ns);
        if(tap!=null) tap.time("stage:"+STAGES[i].name().toLowerCase(java.util.Locale.ROOT),ns/1e6);
    }

    void reset() {
        passes.clear();
        samples=skipped=0;
        Arrays.fill(sum,0);
        Arrays.fill(peak,0);
    }

    @Override public void close() {
        if(passQueries!=null) glDeleteQueries(passQueries);
        if(gpu()) glDeleteQueries(queries);
    }
}
