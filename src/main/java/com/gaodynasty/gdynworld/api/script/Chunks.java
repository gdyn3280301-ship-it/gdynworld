package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/** 叫醒区块脚本：这个区块有动静了（同一个区块最多每秒处理一次，多叫几次没关系）。 */
public final class Chunks {
    private Chunks() {}

    public static void wake(ServerLevel level, long chunk) {
        com.gaodynasty.gdynworld.internal.script.ScriptRuntime.wakeChunk(level, chunk);
    }

    /** 这个实体所在的区块。 */
    public static void wake(Entity entity) {
        if (entity.level() instanceof ServerLevel level) {
            wake(level, ChunkPos.asLong(entity.blockPosition()));
        }
    }
}
