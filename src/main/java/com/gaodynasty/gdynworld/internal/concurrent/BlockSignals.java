package com.gaodynasty.gdynworld.internal.concurrent;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.SpatialSignal;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Never call scripts from inside LevelChunk.setBlockState. Listener edits go to the following tick. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class BlockSignals {
    private static final java.util.Map<ServerLevel, BlockSignals> LEVELS = PerLevel.map();
    private static final java.util.Map<net.minecraft.world.level.Level,BlockSignals> CLIENT = new java.util.IdentityHashMap<>();
    public static SpatialSignal<BlockPos> of(net.minecraft.world.level.Level level) {
        if (level instanceof ServerLevel server) return of(server);
        if (!level.isClientSide()) throw new IllegalArgumentException("Expected a live level");
        return CLIENT.computeIfAbsent(level,k -> new BlockSignals()).signal;
    }
    public static void clientChanged(net.minecraft.world.level.Level level,BlockPos pos) {
        if (!level.isClientSide()) return;
        var s=CLIENT.get(level);
        if (s!=null && s.signal.listened()) s.pending.add(pos.asLong());
    }
    private final SpatialSignal<BlockPos> signal = new SpatialSignal<>("lordera:blocks_changed");
    private LongLinkedOpenHashSet pending = new LongLinkedOpenHashSet(), draining = new LongLinkedOpenHashSet();

    public static SpatialSignal<BlockPos> of(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Server thread required");
        return LEVELS.computeIfAbsent(level, ignored -> new BlockSignals()).signal;
    }

    public static void changed(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread()) return;
        BlockSignals s = LEVELS.get(level);
        if (s != null && s.signal.listened()) s.pending.add(pos.asLong());
    }

    @SubscribeEvent static void tick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            drain(LEVELS.get(level));
            var space=com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.existing(level);
            if (space!=null) drain(LEVELS.get(space));
        } else drain(CLIENT.get(event.getLevel()));
    }

    private static void drain(BlockSignals s) {
        if (s == null || s.pending.isEmpty()) return;
        var batch = s.pending;
        s.pending = s.draining;
        s.draining = batch;
        try {
            var it = batch.iterator();
            while (it.hasNext() && s.signal.listened()) {
                var p = BlockPos.of(it.nextLong());
                s.signal.emit(p.getX()+.5, p.getY()+.5, p.getZ()+.5, p);
            }
        } finally { batch.clear(); }
    }

    @SubscribeEvent static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel owner) {
            var space=com.gaodynasty.gdynworld.internal.physics.space.SpaceLevel.existing(owner);
            var signal=space==null ? null : LEVELS.remove(space);
            if (signal!=null) signal.signal.close();
        }
        var s = event.getLevel() instanceof ServerLevel level ? LEVELS.remove(level) : CLIENT.remove(event.getLevel());
        if (s != null) s.signal.close();
    }
}
