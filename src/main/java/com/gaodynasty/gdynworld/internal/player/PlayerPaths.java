package com.gaodynasty.gdynworld.internal.player;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.registry.GdynEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 给玩家找路：用 NPC 的寻路（{@code NpcNavigation} / {@code NpcNodeEvaluator}：门、建筑权限、非整方块踏面都一样）。
 * 每个维度一个不进世界的 NPC 替身，找路前挪到玩家脚下、照玩家的碰撞箱和归属，找完返回路点（方块底面中心）。
 * 替身不进世界、不存档、不推进，只借它的导航算路。
 */
public final class PlayerPaths {
    private static final Map<ServerLevel, GdynNpc> PROXIES = PerLevel.map();

    private PlayerPaths() {}

    @Nullable
    public static List<Vec3> find(ServerPlayer player, Vec3 goal, int accuracy) {
        ServerLevel level = player.serverLevel();
        GdynNpc proxy = PROXIES.computeIfAbsent(level, l -> {
            GdynNpc n = GdynEntities.NPC.get().create(l);
            if (n != null) {
                var range = n.getAttribute(Attributes.FOLLOW_RANGE);
                if (range != null) {
                    range.setBaseValue(64);
                }
            }
            return n;
        });
        if (proxy == null) {
            return null;
        }
        proxy.setPos(player.getX(), player.getY(), player.getZ());
        proxy.setOnGround(true);   // 原版地面导航要求「在地上」才找路
        proxy.setOwner(player.getUUID());
        Path path = proxy.getNavigation().createPath(BlockPos.containing(goal), accuracy);
        if (path == null || path.getNodeCount() == 0) {
            return null;
        }
        List<Vec3> out = new ArrayList<>(path.getNodeCount());
        for (int i = 0; i < path.getNodeCount() && i < 512; i++) {
            Node node = path.getNode(i);
            out.add(new Vec3(node.x + 0.5, node.y, node.z + 0.5));
        }
        return out;
    }
}
