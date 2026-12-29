package com.gaodynasty.gdynworld.internal.concurrent;

import net.minecraft.world.level.chunk.LevelChunk;

/** Server-thread scope around vanilla NPC ticks. No additional strong chunk references. */
public interface NpcChunks {
    void gdynworld$scope(int delta);
    LevelChunk gdynworld$recent(int x, int z);
}
