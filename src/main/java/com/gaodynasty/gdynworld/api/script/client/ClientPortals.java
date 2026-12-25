package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.portal.ClientDoors;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** 客户端知道的传送门（{@link com.gaodynasty.gdynworld.api.script.Portals}），画门框用。门在动的话，是这一帧的样子。 */
public final class ClientPortals {
    private ClientPortals() {}

    /**
     * @param normal 正面朝外的方向
     * @param side 站在正面看过去的右手边
     * @param up 上边
     * @param outline 轮廓上的点，从正面看是逆时针，首尾没有重复
     * @param linked 连上了没有
     */
    public record Portal(int id, Vec3 center, Vec3 normal, Vec3 side, Vec3 up, double width, double height, List<Vec3> outline, boolean linked) {}

    /** 自己这个维度里的全部。 */
    public static List<Portal> all() {
        return ClientDoors.shown().stream().map(d -> new Portal(d.id(), d.at(), d.normal(), d.side(), d.up(), d.width(), d.height(), List.of(d.outline(0)), d.to() != 0)).toList();
    }
}
