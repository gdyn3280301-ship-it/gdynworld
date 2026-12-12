package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.NpcChunkLoader;
import net.minecraft.server.level.ServerLevel;

/**
 * 区块加载。有活干的 NPC（命令、派单、战斗、自主的事）所在区块自动保持加载，闲下来 5 秒放掉；每个主人有预算（服务端设置 {@code chunkLoading}）。
 * <pre>{@code
 * ChunkLoading.keep(god, true);   // 神明类 NPC：闲着也一直加载（存档）
 * }</pre>
 */
public final class ChunkLoading {
    private ChunkLoading() {}

    /** 闲着也一直加载（仍受主人预算限制）。存档。 */
    public static void keep(GdynNpc npc, boolean on) {
        npc.setKeepLoaded(on);
    }

    public static boolean kept(GdynNpc npc) {
        return npc.keepLoaded();
    }

    /** 这个 NPC 现在拿着几块区块的加载票（0 = 没加载，比如闲着或预算用完）。 */
    public static int held(GdynNpc npc) {
        return npc.heldChunks();
    }

    /** 这个维度因为 NPC 加载着几块区块。 */
    public static int loaded(ServerLevel level) {
        return NpcChunkLoader.loaded(level);
    }
}
