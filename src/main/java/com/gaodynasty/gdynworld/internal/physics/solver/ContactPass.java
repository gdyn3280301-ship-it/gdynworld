package com.gaodynasty.gdynworld.internal.physics.solver;

/** Per-world scheduling for packed contact blocks. A color is a write barrier.
 * Arrays are borrowed from World after preparation and rebound after any growth. */
final class ContactPass {
    private final World owner;
    private float[] blocks, vel, dlt;
    private int[] blockBody, colorStart;
    private int blockCount, colors;

    ContactPass(World owner) { this.owner = owner; }

    void bind(float[] blocks, int[] blockBody, float[] vel, float[] dlt, int[] starts, int count) {
        this.blocks = blocks;
        this.blockBody = blockBody;
        this.vel = vel;
        this.dlt = dlt;
        colorStart = starts;
        colors = starts.length - 2; // last range is the serial overflow
        blockCount = count;
    }

    boolean rejected() { return nativeRejected; }

    private boolean[] accepted = new boolean[0];
    private boolean nativeRejected;
    static final int WARM = 2, BIASED = 1, RELAX = 0;

    private boolean tryRange(int start, int count, float inv, int phase) {
        int status;
        try {
            status = (int) NativeSolver.contacts().invokeExact(blocks, blockBody, vel, dlt, start, count, inv, phase);
        } catch (UnsatisfiedLinkError | java.lang.invoke.WrongMethodTypeException unavailable) {
            return false;
        } catch (Throwable failure) {
            throw new IllegalStateException("Contact pass interrupted", failure);
        }
        if (status < 0) throw new IllegalStateException("Partial native contact pass");
        return status == 1;
    }

    private void javaRange(Kernel kernel, int start, int end, float inv, int phase) {
        for (int b=start; b<end; b++) {
            if (phase==WARM) kernel.warm(blocks, blockBody, b, vel);
            else kernel.solve(blocks, blockBody, b, vel, dlt, inv, phase==BIASED);
        }
    }

    private void orderedRange(Kernel kernel, int start, int end, float inv, int phase) {
        for (int b=start; b<end; b+=1024) {
            if (nativeRejected || !tryRange(b, Math.min(1024,end-b), inv, phase)) {
                nativeRejected = true;
                javaRange(kernel,b,end,inv,phase);
                break;
            }
        }
    }

    // Colors are barriers. Combine small, consecutive colors into an ordered JNI call.
    // Only split a single color, where each dynamic body is owned by one lane.
    void run(Crew crew, Kernel kernel, float inv, int phase) {
        if (blockCount == 0) return;
        if (NativeSolver.contacts() == null || nativeRejected) {
            if (phase==WARM) forEach(crew, b -> kernel.warm(blocks, blockBody, b, vel));
            else forEach(crew, b -> kernel.solve(blocks, blockBody, b, vel, dlt, inv, phase==BIASED));
            return;
        }
        int cursor=0, workers=crew.parallelism();
        if (workers>1 && blockCount>=40) for (int c=0; c<colors; c++) {
            int first=colorStart[c], end=colorStart[c+1], n=end-first;
            if (n<40) continue;
            orderedRange(kernel,cursor,first,inv,phase);
            if (nativeRejected) { cursor=first; break; }
            int width=Math.min(1024,Math.max(12,(n+workers*2-1)/(workers*2)));
            int jobs=(n+width-1)/width;
            if (accepted.length<jobs) accepted=new boolean[jobs];
            crew.run(jobs, j -> {
                int start=first+j*width;
                accepted[j]=tryRange(start,Math.min(width,end-start),inv,phase);
            });
            // If a JVM provided copies instead of pins, retry only untouched chunks
            // after all workers have released their arrays.
            for (int j=0; j<jobs; j++) if (!accepted[j]) {
                nativeRejected=true;
                int start=first+j*width;
                javaRange(kernel,start,Math.min(start+width,end),inv,phase);
            }
            cursor=end;
            if (nativeRejected) break;
            owner.nativeGroups++;
        }
        orderedRange(kernel,cursor,blockCount,inv,phase);
        if (!nativeRejected) owner.nativePasses++;
    }

    void forEach(Crew crew, java.util.function.IntConsumer f) {
        for (int c = 0; c < colors; c++) {
            int from = colorStart[c], n = colorStart[c + 1] - from;
            if (n == 0) break;
            int per = 8;
            crew.run((n + per - 1) / per, t -> {
                for (int b = from + t * per; b < Math.min(from + n, from + t * per + per); b++) f.accept(b);
            });
        }
        for (int b = colorStart[colors]; b < blockCount; b++) f.accept(b);
    }
}
