package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import java.util.BitSet;

/** Server block updates carry no destruction cause. Only group nearby removals in a short window. */
public final class BreakBurst {
    private static final Long2ObjectOpenHashMap<BitSet> removed = new Long2ObjectOpenHashMap<>();
    private static java.lang.ref.WeakReference<ClientLevel> owner = new java.lang.ref.WeakReference<>(null);
    private static long last, first;
    private static int count;
    private static volatile Thread lighting;
    private static long deadline;

    private BreakBurst() {}

    public static void changed(ClientLevel level, BlockPos p, boolean air) {
        if ((!air && removed.isEmpty()) || FarZone.far(p) || !GdynClientConfig.burstUpdates() || Minecraft.getInstance().level != level) return;
        long now = System.nanoTime();
        if (owner.get() != level || now-last > 350_000_000L) {
            owner = new java.lang.ref.WeakReference<>(level);
            removed.clear();
            first = count = 0;
        }
        long key = SectionPos.asLong(p);
        int bit = (p.getY()&15)*256+(p.getZ()&15)*16+(p.getX()&15);
        if (!air) {
            BitSet mask = removed.get(key);
            if (mask != null) mask.clear(bit);
            return;
        }
        if (count < 4 && (count == 0 || now-first > 80_000_000L)) { first = now; count = 0; }
        if (count < 4) count++;
        last = now;
        if (removed.size() >= 256 && !removed.containsKey(key)) removed.clear();
        removed.computeIfAbsent(key, k -> new BitSet()).set(bit);
        for (int x=(p.getX()-1)>>4;x<=((p.getX()+1)>>4);x++)
            for (int y=(p.getY()-1)>>4;y<=((p.getY()+1)>>4);y++)
                for (int z=(p.getZ()-1)>>4;z<=((p.getZ()+1)>>4);z++)
                    removed.computeIfAbsent(SectionPos.asLong(x,y,z), k -> new BitSet());
    }

    public static boolean active() {
        return count >= 4 && System.nanoTime()-last <= 350_000_000L
                && owner.get() == Minecraft.getInstance().level && GdynClientConfig.burstUpdates();
    }

    public static BitSet mask(BlockPos origin) { return removed.get(SectionPos.asLong(origin)); }

    public static void beginLight() {
        deadline = System.nanoTime()+900_000L;
        lighting = Thread.currentThread();
    }
    public static void endLight() { lighting = null; }
    public static boolean budgeting() { return lighting == Thread.currentThread(); }
    public static boolean timeLeft() { return System.nanoTime() < deadline; }
}
