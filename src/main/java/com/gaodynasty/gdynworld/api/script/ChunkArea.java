package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** 一个区块（区块脚本挂在它上面）：哪个维度、哪个区块，里面有谁（区块普查，大家共用一份）。 */
public final class ChunkArea {
    private final ServerLevel level;
    private final long chunk;
    private final AttachmentList attachments;

    /** 引擎用：{@code attachments} 是这个区块的挂载列表（单独编辑过的存档，没编辑过的只在内存里）。 */
    public ChunkArea(ServerLevel level, long chunk, AttachmentList attachments) {
        this.level = level;
        this.chunk = chunk;
        this.attachments = attachments;
    }

    public ServerLevel level() {
        return level;
    }

    /** 区块坐标打包成的 long（{@link ChunkPos#asLong}）。 */
    public long chunk() {
        return chunk;
    }

    public ChunkPos pos() {
        return new ChunkPos(chunk);
    }

    /** 区块中心（y 是 0）。 */
    public Vec3 center() {
        return new Vec3((ChunkPos.getX(chunk) << 4) + 8, 0, (ChunkPos.getZ(chunk) << 4) + 8);
    }

    /** 区块里的活体（最多晚半秒）。 */
    public List<LivingEntity> living() {
        return ChunkCensus.in(level, chunk);
    }

    /** 区块里活着的 NPC。 */
    public List<GdynNpc> npcs() {
        List<GdynNpc> out = new ArrayList<>();
        for (LivingEntity e : living()) {
            if (e instanceof GdynNpc npc && npc.isAlive()) {
                out.add(npc);
            }
        }
        return out;
    }

    /** 引擎用：这个区块的挂载列表。 */
    public AttachmentList attachments() {
        return attachments;
    }
}
