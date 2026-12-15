package com.gaodynasty.gdynworld.internal.client.fx;

/** Render-thread policy. A higher pressure level reduces only optional visual work. */
final class AdaptiveBudget {
    private int level, target, count, slow, spare, highWindows, lowWindows;
    private long previous,elapsed;

    static int target(int desired,int cap,int refresh) {
        int fps=Math.clamp(desired,30,240);
        if(cap>0) fps=Math.min(fps,cap);
        if(refresh>0) fps=Math.min(fps,refresh);
        return fps;
    }

    void reset() {
        level=target=0;
        pause();
    }

    void pause() {
        previous=elapsed=0;
        highWindows=lowWindows=count=slow=spare=0;
    }

    void frame(long now,long worldNs,int fps) {
        if(target!=fps) {
            reset();
            target=fps;
        }
        long delta=now-previous;
        if(previous==0 || delta<=0 || delta>500_000_000L) {
            pause();
            previous=now;
            return;
        }
        previous=now;
        elapsed+=delta;
        count++;
        double budget=1e9/fps;
        if(delta>budget*1.10) slow++;
        // With VSync, frame time alone cannot show spare capacity.
        if(delta<=budget*1.05 && (delta<budget*.82 || (worldNs>0 && worldNs<budget*.78))) spare++;
        if(elapsed<500_000_000L || count<4) return;
        highWindows=slow*5>=count*3 ? highWindows+1 : 0;
        lowWindows=spare*5>=count*4 ? lowWindows+1 : 0;
        if(highWindows>=2 || lowWindows>=6) {
            level=Math.clamp(level+(highWindows>=2?1:-1),0,3);
            highWindows=lowWindows=0;
        }
        elapsed=0;
        count=slow=spare=0;
    }

    int level() { return level; }
    int target() { return target; }

    int particles(int requested) {
        return Math.max(1,requested*(4-level)/4);
    }

    int taps(int normal) {
        return Math.min(normal,Math.max(4,normal*(6-level)/6));
    }

    int lod(int normal) {
        return Math.min(normal,Math.max(12,(normal*(10-level)+5)/10));
    }

    long shadowAge() { return 50_000_000L+level*25_000_000L; }
}
