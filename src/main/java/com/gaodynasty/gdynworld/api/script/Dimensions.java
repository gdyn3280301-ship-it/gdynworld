package com.gaodynasty.gdynworld.api.script;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 维度工具：跨维度传送走原版 {@code changeDimension}（玩家、NPC、原版实体都行）。 */
public final class Dimensions {
    private Dimensions() {}

    /** 传过去（维度还没建返回 null）；返回传送后的实体（非玩家跨维度时原版会换一个新实体）。 */
    @Nullable
    public static Entity teleport(Entity e, ResourceKey<Level> dimension, Vec3 pos) {
        if (e.getServer() == null) {
            return null;
        }
        ServerLevel target = e.getServer().getLevel(dimension);
        if (target == null) {
            return null;
        }
        return e.changeDimension(new DimensionTransition(target, pos, Vec3.ZERO, e.getYRot(), e.getXRot(), DimensionTransition.DO_NOTHING));
    }
}
