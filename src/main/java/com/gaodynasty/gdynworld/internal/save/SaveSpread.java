package com.gaodynasty.gdynworld.internal.save;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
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

    private final LongOpenHashSet waiting = new LongOpenHashSet();
    private final LongArrayFIFOQueue order = new LongArrayFIFOQueue();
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
        chunks.forEach((LongConsumer) c -> {
            if (waiting.add(c)) order.enqueue(c);
        });
        least = Math.ceilDiv(order.size(), WITHIN);
    }

    public void clear() {
        waiting.clear();
        order.clear();
    }

    public int left() {
        return order.size();
    }

    /** 这一刻的份。 */
    public void run(LongConsumer save) {
        if (order.isEmpty()) return;
        long until = System.nanoTime() + BUDGET;
        for (int n = 0; !order.isEmpty() && (n < least || System.nanoTime() < until); n++) {
            long c = order.dequeueLong();
            waiting.remove(c);
            save.accept(c);
        }
    }
}
