package com.gaodynasty.gdynworld.internal.npc;

import com.gaodynasty.gdynworld.api.script.Lod;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * 服务器忙的时候，远处的原版生物少想几次「接下来干什么」。正在做的事照常每刻推进，移动、受伤都不变。
 * 服务器不忙、离玩家近、正在打架、被人骑着的，和原版一样。我们自己的 NPC 有自己的降频，不归这里管。
 */
public final class FarMobs {
    private FarMobs() {}

    /** 这一刻跳过挑选新行为。{@code every}：原版隔几刻挑一次。 */
    public static boolean skips(LivingEntity e, int every) {
        if (!ServerLoad.atLeast(ServerLoad.Level.BUSY) || !GdynServerConfig.farMobs()) return false;
        if (!(e instanceof Mob m) || m instanceof GdynNpc || m.getTarget() != null || m.hurtTime > 0 || m.isVehicle() || !(m.level() instanceof ServerLevel level)) return false;
        Lod lod = Lod.atChunk(level, m.chunkPosition().toLong());
        if (lod == Lod.OFF) return false;
        return (m.tickCount + m.getId()) / every % times(lod) != 0;
    }

    /** 几次里只想一次。 */
    private static int times(Lod lod) {
        int t = switch (ServerLoad.level()) {
            case IDLE, NORMAL -> 1;
            case BUSY -> 2;
            case OVERLOADED -> 4;
            case CRITICAL -> 8;
        };
        return lod == Lod.HIGH ? t * 2 : t;
    }
}
