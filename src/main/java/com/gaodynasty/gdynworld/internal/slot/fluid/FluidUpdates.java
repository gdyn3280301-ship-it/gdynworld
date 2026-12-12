package com.gaodynasty.gdynworld.internal.slot.fluid;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

/**
 * 不为无回调的方块创建周期刻。区块加载与热改时用原版调色板过滤，只处理含流体空位的区块。
 * 原版在启动时缓存 randomTick 标记，动态添加回调使用原版定时方块刻。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
final class FluidUpdates {
    private static final Map<LevelChunk, ServerLevel> CHUNKS = new IdentityHashMap<>();
    private static final LinkedHashSet<LevelChunk> PENDING = new LinkedHashSet<>();
    private static final BitSet ERRORS = new BitSet();
    private static ScriptFluid[] scripts = new ScriptFluid[0];

    private FluidUpdates() {}

    private static ScriptFluid script(int slot) { return slot < scripts.length ? scripts[slot] : null; }

    static void bind(MinecraftServer server, ScriptFluid[] current, FluidSlots.Settings[] before, FluidSlots.Settings[] after) {
        var physics = new BitSet();
        var light = new BitSet();
        var started = new BitSet();
        for (int i = 0; i < after.length; i++) {
            var old = i < before.length ? before[i] : null;
            var next = after[i];
            if (old == null ? next.light() != 0 : old.light() != next.light()) light.set(i);
            if (old == null ? next.id() != null : !java.util.Objects.equals(old.id(), next.id())
                    || old.distance() != next.distance() || old.tickRate() != next.tickRate() || old.infinite() != next.infinite()) {
                physics.set(i);
            }
            var previousScript = script(i);
            if (current[i] != null && current[i].tickerInterval() > 0
                    && (previousScript == null || previousScript.tickerInterval() != current[i].tickerInterval())) started.set(i);
        }
        scripts = current;
        ERRORS.clear();
        var changed = (BitSet) physics.clone();
        changed.or(light);
        changed.or(started);
        if (changed.isEmpty()) return;
        CHUNKS.forEach((chunk, level) -> {
            if (level.getServer() != server) return;
            chunk.findBlocks(state -> state.getBlock() instanceof SlotLiquidBlock block && changed.get(block.slot), (pos, state) -> {
                var block = (SlotLiquidBlock) state.getBlock();
                if (light.get(block.slot)) level.getChunkSource().getLightEngine().checkBlock(pos.immutable());
                if (physics.get(block.slot)) {
                    var fluid = state.getFluidState().getType();
                    level.scheduleTick(pos.immutable(), fluid, fluid.getTickDelay(level));
                }
                if (started.get(block.slot)) schedule(level, pos, block);
            });
        });
    }

    static void placed(ServerLevel level, BlockPos pos, SlotLiquidBlock block) {
        CHUNKS.put(level.getChunkAt(pos), level);
        schedule(level, pos, block);
    }

    private static void schedule(ServerLevel level, BlockPos pos, SlotLiquidBlock block) {
        var script = script(block.slot);
        if (script != null && script.tickerInterval() > 0) level.scheduleTick(pos.immutable(), block, script.tickerInterval());
    }

    static void touch(ServerLevel level, BlockPos pos, FluidState state, SlotLiquidBlock block, Entity entity) {
        var script = script(block.slot);
        var callback = script == null ? null : script.touchCallback();
        if (callback == null || entity.getBoundingBox().minY >= pos.getY() + state.getHeight(level, pos)) return;
        try {
            callback.touch(level, pos.immutable(), state, entity);
        } catch (RuntimeException e) {
            failed(block, e);
        }
    }

    static void tick(ServerLevel level, BlockPos pos, FluidState state, SlotLiquidBlock block) {
        var script = script(block.slot);
        var callback = script == null ? null : script.tickCallback();
        if (callback == null) return;
        try {
            callback.tick(level, pos, state);
        } catch (RuntimeException e) {
            failed(block, e);
        }
        if (level.getBlockState(pos).is(block)) schedule(level, pos, block);
    }

    private static void failed(SlotLiquidBlock block, RuntimeException e) {
        if (!ERRORS.get(block.slot)) {
            ERRORS.set(block.slot);
            LogUtils.getLogger().error("Fluid script {} callback failed", FluidSlots.settings(block.slot).id(), e);
        }
    }

    @SubscribeEvent
    static void load(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) return;
        for (var section : chunk.getSections()) {
            if (section.maybeHas(state -> state.getBlock() instanceof SlotLiquidBlock)) {
                CHUNKS.put(chunk, level);
                PENDING.add(chunk);
                break;
            }
        }
    }

    @SubscribeEvent
    static void unload(ChunkEvent.Unload event) {
        if (event.getChunk() instanceof LevelChunk chunk) {
            CHUNKS.remove(chunk);
            PENDING.remove(chunk);
        }
    }

    @SubscribeEvent
    static void afterTick(ServerTickEvent.Post event) {
        // 等区块完成加载、原版 LevelTicks 注册后再补历史流体的定时任务。
        if (PENDING.isEmpty()) return;
        for (LevelChunk chunk : PENDING) {
            var level = CHUNKS.get(chunk);
            if (level == null) continue;
            chunk.findBlocks(state -> state.getBlock() instanceof SlotLiquidBlock block && script(block.slot) != null,
                    (pos, state) -> schedule(level, pos, (SlotLiquidBlock) state.getBlock()));
        }
        PENDING.clear();
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) {
        CHUNKS.clear();
        PENDING.clear();
        ERRORS.clear();
        scripts = new ScriptFluid[0];
    }
}
