package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.physics.damage.Digging;
import com.gaodynasty.gdynworld.internal.physics.damage.WearPayload;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** 坏了的方块：画面交给原版的裂纹，和正在挖的取深的那个；自己挖的时候接着坏掉的往下挖。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientWear {
    private record Mark(int id, float much) {}

    private static final Long2ObjectOpenHashMap<Mark> MARKS = new Long2ObjectOpenHashMap<>();
    private static ClientLevel level;
    private static int next;

    static {
        Digging.client = pos -> {
            Mark m = MARKS.isEmpty() ? null : MARKS.get(pos.asLong());
            return m == null ? 0 : m.much;
        };
    }

    private ClientWear() {}

    public static void receive(WearPayload p) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            MARKS.clear();
            level = mc.level;
        }
        for (int i = 0; i < p.at().length; i++) {
            long at = p.at()[i];
            float v = (p.much()[i] & 0xFF) / 200F;
            Mark m = MARKS.get(at);
            if (v <= 0) {
                if (MARKS.remove(at) != null) mc.levelRenderer.destroyBlockProgress(m.id, BlockPos.of(at), -1);
                continue;
            }
            MARKS.put(at, m = new Mark(m == null ? Integer.MIN_VALUE + (next = (next + 1) & 0xFFFFFFF) : m.id, v));
            show(at, m);
        }
    }

    private static void show(long at, Mark m) {
        Minecraft.getInstance().levelRenderer.destroyBlockProgress(m.id, BlockPos.of(at), Math.min(9, (int) (m.much * 10)));
    }

    // 原版的裂纹二十秒没动静就没了
    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != level) {
            MARKS.clear();
            level = mc.level;
        }
        if (MARKS.isEmpty() || mc.level.getGameTime() % 200 != 0) return;
        MARKS.keySet().removeIf((long at) -> {
            BlockPos p = BlockPos.of(at);
            return !com.gaodynasty.gdynworld.internal.physics.space.FarZone.far(p) && !mc.level.hasChunkAt(p);
        });
        for (var e : MARKS.long2ObjectEntrySet()) show(e.getLongKey(), e.getValue());
    }
}
