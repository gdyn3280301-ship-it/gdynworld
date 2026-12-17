package com.gaodynasty.gdynworld.internal.world;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;

/** 原版自然刷怪的占位实体，只用来借原版的选位置和名额，从不进世界。见 {@link NaturalSpawns}。 */
public final class SpawnMarker extends PathfinderMob {
    public SpawnMarker(EntityType<? extends SpawnMarker> type, Level level) {
        super(type, level);
    }

    @Override
    public void tick() {
        discard();   // 万一被别的途径放进世界了
    }
}
