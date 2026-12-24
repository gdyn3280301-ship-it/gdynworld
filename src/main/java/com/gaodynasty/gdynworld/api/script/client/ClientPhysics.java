package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.internal.client.physics.ClientBodies;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 客户端这边看到的刚体。编号由服务端脚本用 {@code RigidBody.syncId()} 发过来。 */
public final class ClientPhysics {
    private ClientPhysics() {}

    /** 画面上现在的位置和朝向，{@code partial} 传 {@code draw.partialTick()}。还没收到、太远了是 null。 */
    public static @Nullable Colliders.Pose pose(int syncId, float partial) {
        return ClientBodies.shown(syncId, partial);
    }

    /** 射线碰到的刚体。 */
    public record Hit(int syncId, Vec3 point, Vec3 normal, double distance) {}

    /** 从 {@code from} 朝 {@code way} 看，{@code reach} 格内最先碰到的刚体，零件和身上的方块都算。方块挡不挡自己判断。 */
    public static @Nullable Hit ray(Vec3 from, Vec3 way, double reach) {
        return ClientBodies.ray(from, way.normalize(), reach);
    }
}
