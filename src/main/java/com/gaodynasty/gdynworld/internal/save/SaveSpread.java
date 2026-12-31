package com.gaodynasty.gdynworld.internal.save;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongConsumer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * 每五分钟一次的自动存档，原版在一刻里存完；这里先记下要存哪些区块，之后每刻存一点。存什么、怎么存还是原版做。
 * 只管自动那次：关服、暂停、{@code /save-all} 照旧当场存完，并把没存完的清单作废。区块和实体各有一份清单。
 */
public final class SaveSpread {
    /** 一份清单一刻最多花多久。 */
    private static final long BUDGET = 1_500_000;
    /** 再忙也要在这么多刻里存完，拖太久崩了就白存了。 */
    private static final int WITHIN = 200;

    /** 正在做的这次存档是到点自动的那种。只在服务端主线程上变。 */
    private static boolean periodic;

    // Both vanilla sources are sets. Copy once in iteration order, without
    // hashing every entry twice or shrinking a FIFO while draining the batch.
    private long[] order = new long[0];
    private int first, end;
    private int least;

    /** 包住到点的那次存档。 */
    public static void periodic(Runnable save) {
        periodic = GdynServerConfig.saveSpread();
        try {
            save.run();
        } finally {
            periodic = false;
        }
    }

    public static boolean periodic() {
        return periodic;
    }

    public void add(LongCollection chunks) {
        if (chunks.isEmpty()) return;
        if (first == end && chunks instanceof LongSet) {
            if (order.length < chunks.size()) order = new long[chunks.size()];
            order = chunks.toArray(order);
            first = 0;
            end = chunks.size();
        } else {
            // A second autosave may overlap a paused /save-off batch.
            var unique = new LongOpenHashSet(left() + chunks.size());
            int remaining = left();
            System.arraycopy(order, first, order, 0, remaining);
            first = 0;
            end = remaining;
            if (order.length < remaining + chunks.size())
                order = java.util.Arrays.copyOf(order, remaining + chunks.size());
            for (int i = 0; i < end; i++) unique.add(order[i]);
            chunks.forEach((LongConsumer) c -> {
                if (unique.add(c)) order[end++] = c;
            });
        }
        least = Math.ceilDiv(left(), WITHIN);
    }

    public void clear() {
        first = end = 0;
    }

    public int left() {
        return end - first;
    }

    /** 这一刻的份。 */
    public void run(LongConsumer save) {
        if (first == end) return;
        long until = System.nanoTime() + BUDGET;
        for (int n = 0; first < end && (n < least || System.nanoTime() < until); n++) {
            save.accept(order[first++]);
        }
    }
}
