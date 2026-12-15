package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.Arrays;
import org.lwjgl.opengl.GL;
import static org.lwjgl.opengl.GL33C.*;

/** Render thread only. Timestamp pairs can overlap without owning GL_TIME_ELAPSED. */
final class RenderTimers implements AutoCloseable {
    enum Stage { WORLD, BLOOM, EFFECTS, HDR, VIEW, SHADOW, SURFACE, POST }
    static final Stage[] STAGES=Stage.values();
    static final int N=STAGES.length;
    private static final int RING=4;
    private final int[] queries;
    private final int[] pending=new int[RING],last=new int[RING];
    private final long[] start=new long[N];
    final long[] sum=new long[N],peak=new long[N];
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
                pending[i]=0;
                samples++;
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
        else samples++;
        recording=false;
    }

    private void add(int i,long ns) {
        if(ns<0 || ns>60_000_000_000L) return;
        if(i==Stage.WORLD.ordinal()) lastWorld=ns;
        sum[i]+=ns;
        peak[i]=Math.max(peak[i],ns);
    }

    void reset() {
        samples=skipped=0;
        Arrays.fill(sum,0);
        Arrays.fill(peak,0);
    }

    @Override public void close() {
        if(gpu()) glDeleteQueries(queries);
    }
}
