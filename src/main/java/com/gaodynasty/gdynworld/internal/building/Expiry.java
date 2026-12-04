package com.gaodynasty.gdynworld.internal.building;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.BuildOrder;
import com.gaodynasty.gdynworld.internal.npc.task.WorkSites;
import com.gaodynasty.gdynworld.internal.territory.Territory;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/**
 * 在自己的领土上，你可以慢慢地建造。在其他地方 (边境或野生 区块):
 * <ul>
 * <li>一个未完成的建筑物在 {@link #UNFINISHED_TICKS}后被放弃，没有任何进展，如果没有所有者附近 (没有 NPC附近，所有者不在附近); </li>
 * </ul>
 * 不限位置。建筑曾经运作，损坏持续 {@link #BROKEN_TICKS} 个游戏刻且没有维修工地时，建筑会被放弃。放弃后建筑记录会移除，原有方块会留在世界中。TODO：将数值移入配置。
 */
final class Expiry {
    static final long UNFINISHED_TICKS = 20L * 60 * 10;
    static final long BROKEN_TICKS = 20L * 60 * 60 * 2;
    private static final double PRESENCE_RANGE = 48.0;

    private Expiry() {}

    static boolean expired(ServerLevel level, BuildingInstance b) {
        long now = level.getGameTime();
        if (b.demolishing() || hasSite(level, b)) {
            return false;
        }
        if (!b.activated()) {
            if (b.lastProgress < 0 || now - b.lastProgress < UNFINISHED_TICKS) {
                return false;
            }
            ChunkPos chunk = new ChunkPos(b.bounds().getCenter());
            return !Territory.isOwnLand(level, chunk, b.owner()) && !ownerAround(level, b);
        }
        return b.brokenSince >= 0 && now - b.brokenSince >= BROKEN_TICKS;
    }

    private static boolean hasSite(ServerLevel level, BuildingInstance b) {
        return WorkSites.get(level).all().stream().anyMatch(s -> s instanceof BuildOrder o && b.id().equals(o.building()) && !s.isFinished());
    }

    /** 检查建筑所有者或任意 NPC 是否在附近。TODO：限定为所有者所在阵营的 NPC。 */
    private static boolean ownerAround(ServerLevel level, BuildingInstance b) {
        AABB area = AABB.of(b.bounds()).inflate(PRESENCE_RANGE);
        if (b.owner() != null) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(b.owner());
            if (owner != null && owner.level() == level && area.contains(owner.position())) {
                return true;
            }
        }
        return !level.getEntitiesOfClass(GdynNpc.class, area).isEmpty();
    }

    static void notifyOwner(ServerLevel level, BuildingInstance b, BuildingType type) {
        if (b.owner() != null) {
            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(b.owner());
            if (owner != null) {
                owner.sendSystemMessage(Component.translatable(b.activated()
                        ? "message.gdynworld.building_expired_broken" : "message.gdynworld.building_expired_unfinished", type.displayName()));
            }
        }
    }
}
