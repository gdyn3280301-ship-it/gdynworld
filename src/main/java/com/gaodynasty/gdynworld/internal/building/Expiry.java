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
 * Stops buildings being used to squat land. In your own territory you may build as slowly as you
 * like. Elsewhere (border or wild chunks):
 * <ul>
 *   <li>a building that never got finished is given up after {@link #UNFINISHED_TICKS} without any
 *       progress, if nobody of its owner is around (no NPC nearby, owner not nearby);</li>
 * </ul>
 * Anywhere: a building that worked once but has been broken for {@link #BROKEN_TICKS} without a
 * repair site is given up. Giving up = the place stops being a building; the blocks stay.
 * TODO: config values.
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

    /** Its owner, or any NPC (TODO: of the owner's faction), is near the building. */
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
