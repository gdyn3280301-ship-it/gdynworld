package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.data.NpcTable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * NPC 标签：带命名空间的字符串（比如 {@link #MINION} 小弟），存在 NPC 数据表里（按 UUID 一行，在场、室内、未加载都在），跟着存档，
 * 同步给客户端（{@link #hasClient}）。反查 {@link #tagged} 由同一个入口维护，不扫全表。只在服务端改。
 */
public final class NpcTags {
    /** 被召唤出来的小弟（{@link NpcSpawn#summoner} 自动加）。 */
    public static final String MINION = "lordera:minion";
    /** 只有数据、没放进世界的 NPC（{@link NpcSpawn#virtual}）。 */
    public static final String VIRTUAL = "lordera:virtual";

    private NpcTags() {}

    public static boolean add(GdynNpc npc, String tag) {
        return NpcTable.addTag(NpcTable.row(npc), tag);
    }

    public static boolean add(UUID npc, String tag) {
        int r = NpcTable.rowOf(npc);
        return r >= 0 && NpcTable.addTag(r, tag);
    }

    public static boolean remove(GdynNpc npc, String tag) {
        int r = NpcTable.rowOf(npc.getUUID());
        return r >= 0 && NpcTable.removeTag(r, tag);
    }

    public static boolean remove(UUID npc, String tag) {
        int r = NpcTable.rowOf(npc);
        return r >= 0 && NpcTable.removeTag(r, tag);
    }

    public static boolean has(GdynNpc npc, String tag) {
        if (npc.level().isClientSide) {
            return npc.hasTagSynced(tag);
        }
        int r = NpcTable.rowOf(npc.getUUID());
        return r >= 0 && NpcTable.hasTag(r, tag);
    }

    public static boolean has(UUID npc, String tag) {
        int r = NpcTable.rowOf(npc);
        return r >= 0 && NpcTable.hasTag(r, tag);
    }

    /** 客户端：同步过来的标签。 */
    public static boolean hasClient(GdynNpc npc, String tag) {
        return npc.hasTagSynced(tag);
    }

    public static List<String> of(GdynNpc npc) {
        int r = NpcTable.rowOf(npc.getUUID());
        return r >= 0 ? NpcTable.tags(r) : List.of();
    }

    /** 带这个标签的所有 NPC（只读集合）。要实体用 {@link NpcData#of(UUID)}{@code .entity()}。 */
    public static Set<UUID> tagged(String tag) {
        return NpcTable.tagged(tag);
    }
}
