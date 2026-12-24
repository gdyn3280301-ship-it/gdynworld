package com.gaodynasty.gdynworld.internal.physics.movement;

/**
 * 本地玩家蹭着刚体时还算不算「能往前走」。刚体会被推开，接触时有时无，按单刻判断疾跑会断断续续。
 * 这里把每刻走成的比例平滑一下：一直走不动才算真撞上，蹭过去和推着走都不断疾跑。
 */
public final class Scrape {
    private static final double KEEP = 0.8, BLOCKED = 0.2;
    private double progress = 1;
    private long last = Long.MIN_VALUE;

    /** 这一刻想走的里面走成了多少（0 到 1）。中间没碰到刚体的刻都按走成了算。 */
    public void note(long tick, double part) {
        long missed = last == Long.MIN_VALUE || tick < last ? 100 : Math.max(0, tick - last - 1);
        progress = 1 - (1 - progress) * Math.pow(KEEP, missed);
        progress = progress * KEEP + Math.max(0, Math.min(1, part)) * (1 - KEEP);
        last = tick;
    }

    public boolean blocked() {
        return progress < BLOCKED;
    }
}
