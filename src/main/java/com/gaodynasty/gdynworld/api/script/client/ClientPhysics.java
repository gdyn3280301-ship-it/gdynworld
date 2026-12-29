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

    /** 一格热着的方块。{@code pos} 在船上时是隐藏世界的坐标，真正在哪用 {@link #place}。 */
    public interface HeatVisitor {
        void at(net.minecraft.core.BlockPos pos, float celsius, float charred);
    }

    /** 看得出热（一百五十度以上）或者烧焦了的格子，见 {@link com.gaodynasty.gdynworld.api.physics.Heat}。 */
    public static void heat(HeatVisitor out) {
        com.gaodynasty.gdynworld.internal.client.physics.ClientHeat.each(out);
    }

    /** 方块坐标系里的一点真正在哪；{@code pos} 是普通世界的方块就原样返回。 */
    public static net.minecraft.world.phys.Vec3 place(net.minecraft.core.BlockPos pos, net.minecraft.world.phys.Vec3 at) {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        var ship = level == null ? null : com.gaodynasty.gdynworld.internal.physics.space.FarZone.ship(level, pos);
        return ship == null ? at : ship.real(at);
    }

    /** Client thread. Replay only your local seat's unconfirmed inputs. No world mutations in model. */
    public static com.gaodynasty.gdynworld.api.script.Subscription drive(
            com.gaodynasty.gdynworld.api.script.ManagedScript owner,int syncId,
            com.gaodynasty.gdynworld.api.physics.Seats.Model model) {
        return owner.own(com.gaodynasty.gdynworld.internal.client.physics.DriveReplay.bind(syncId,model));
    }
}
