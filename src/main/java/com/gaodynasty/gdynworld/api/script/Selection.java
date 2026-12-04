package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.network.SelectUnitsPayload;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;

/**
 * 服务端脚本改玩家的选区（控制模式里选中的单位）。只能选这个玩家能下令的 NPC，其他的忽略。
 * <pre>{@code
 * Selection.set(player, recruits);      // 换成这些
 * Selection.add(player, List.of(npc));  // 加到现有选区
 * }</pre>
 */
public final class Selection {
    private Selection() {}

    public static void set(ServerPlayer player, Collection<GdynNpc> npcs) {
        send(player, npcs, false);
    }

    public static void add(ServerPlayer player, Collection<GdynNpc> npcs) {
        send(player, npcs, true);
    }

    private static void send(ServerPlayer player, Collection<GdynNpc> npcs, boolean append) {
        var ids = npcs.stream()
                .filter(n -> n.isAlive() && n.level() == player.level()
                        && com.gaodynasty.gdynworld.internal.npc.NpcCommands.canCommand(player, n))
                .map(GdynNpc::getId).toList();
        SelectUnitsPayload.send(player, ids, append);
    }
}
