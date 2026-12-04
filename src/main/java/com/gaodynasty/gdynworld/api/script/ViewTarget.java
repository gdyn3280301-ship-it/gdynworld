package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * 界面视图看的是谁：一个实体（实体 ID）、一座建筑（建筑 ID），或者都没有（只看玩家自己的东西、说明书这种）。
 */
public record ViewTarget(int entity, @Nullable UUID building) {
    public static final ViewTarget NONE = new ViewTarget(-1, null);

    public static ViewTarget of(net.minecraft.world.entity.Entity e) {
        return new ViewTarget(e.getId(), null);
    }

    public static ViewTarget of(UUID building) {
        return new ViewTarget(-1, building);
    }

    /** 服务端：看的 NPC（不是 NPC、或者不在这个维度就是 null）。 */
    @Nullable
    public GdynNpc npc(ServerLevel level) {
        return entity >= 0 && level.getEntity(entity) instanceof GdynNpc n ? n : null;
    }

    /** 服务端：看的建筑。 */
    @Nullable
    public BuildingInstance building(ServerLevel level) {
        return building != null ? BuildingManager.get(level).get(building) : null;
    }
}
