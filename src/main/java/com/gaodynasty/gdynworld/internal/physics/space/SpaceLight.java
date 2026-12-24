package com.gaodynasty.gdynworld.internal.physics.space;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LightChunkGetter;

/** 隐藏世界不算光照，亮度由 {@link SpaceLevel#getBrightness} 回答。原版那份要靠区块加载流程才跑得起来。 */
final class SpaceLight extends ThreadedLevelLightEngine {
    SpaceLight(LightChunkGetter chunks, ChunkMap map) {
        super(chunks, map, false, null, null);
    }

    @Override
    public void checkBlock(BlockPos pos) {}

    @Override
    public void updateSectionStatus(SectionPos pos, boolean isEmpty) {}

    @Override
    public void propagateLightSources(ChunkPos pos) {}

    @Override
    public void setLightEnabled(ChunkPos pos, boolean enabled) {}

    @Override
    public void queueSectionData(LightLayer layer, SectionPos pos, DataLayer data) {}

    @Override
    public void retainData(ChunkPos pos, boolean retain) {}

    @Override
    public void tryScheduleUpdate() {}

    @Override
    public boolean hasLightWork() {
        return false;
    }
}
