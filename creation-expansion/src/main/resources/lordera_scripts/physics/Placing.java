package physics;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.function.Consumer;

/** 摆静态的场景物品：对着地面就钉在地上，对着船或模型就装上去，变成它的一个零件。 */
public final class Placing {
    private Placing() {}

    /**
     * 按玩家看着的地方摆一个，没看着东西、放不下返回 null。返回的是它现在所在的物体：装上去时是那艘船，放地上是它自己。
     *
     * @param name 零件名，也是单独放时的标签（前面带上包名和冒号）
     * @param plan 坐标以底面中心为原点，+Y 朝外，+Z 朝着玩家
     */
    public static RigidBody place(ScriptBase owner, ServerPlayer p, String name, Consumer<BodyPlan> plan) {
        return BlockPiece.outside(p, () -> put(owner, p, name, plan));   // 点的可能是船上的方块
    }

    private static RigidBody put(ScriptBase owner, ServerPlayer p, String name, Consumer<BodyPlan> plan) {
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition(), dir = p.getLookAngle();
        BlockHitResult ground = level.clip(new ClipContext(eye, eye.add(dir.scale(p.blockInteractionRange())), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        var hit = Bodies.ray(level, eye, ground.getLocation());
        if (hit == null) {
            if (ground.getType() == HitResult.Type.MISS) return null;
            BlockPos at = ground.getBlockPos();
            Pose pose = stand(center(ground.getLocation(), at, ground.getDirection().getAxis().ordinal()), Vec3.atLowerCornerOf(ground.getDirection().getNormal()), dir);
            var made = Bodies.part(level, name, new Pose(Vec3.ZERO), plan);
            if (!room(p, made, pose)) return null;
            // 钉在世界上：不会倒，也不花计算
            var body = made.at(pose.position()).rotation(pose.rotation()).keep("lordera_creation:physics/" + name).spawn();
            Joints.fix(owner, body, null);
            return body;
        }
        Vec3 at = hit.point();
        if (hit.piece() != null) {   // 踩在方块上的对齐格子
            Pose grid = hit.piece().pose();
            Vec3 n = grid.local(grid.position().add(hit.normal()));
            int axis = Math.abs(n.x) > 0.5 ? 0 : Math.abs(n.y) > 0.5 ? 1 : 2;
            at = grid.world(center(grid.local(at), hit.cell(), axis));
        }
        Pose world = stand(at, hit.normal(), dir), body = hit.body().pose();
        if (!room(p, Bodies.part(level, name, new Pose(Vec3.ZERO), plan), world)) return null;
        hit.body().mount(name, new Pose(body.local(world.position()), body.rotation().conjugate().mul(world.rotation())), plan);
        return hit.body();
    }

    /** 不让插进墙、方块和别的模型里。 */
    private static boolean room(ServerPlayer p, Bodies.Builder made, Pose at) {
        if (Bodies.free(p.serverLevel(), made.shape, at)) return true;
        p.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.physics.no_room"), true);
        return false;
    }

    /** 面上的点挪到这一格的正中，沿 axis 的那个坐标不动。 */
    private static Vec3 center(Vec3 at, BlockPos cell, int axis) {
        Vec3 c = Vec3.atCenterOf(cell);
        return new Vec3(axis == 0 ? at.x : c.x, axis == 1 ? at.y : c.y, axis == 2 ? at.z : c.z);
    }

    /** 站在这个面上，正面朝着玩家。 */
    private static Pose stand(Vec3 at, Vec3 up, Vec3 look) {
        Vec3 front = look.scale(-1).subtract(up.scale(-look.dot(up)));
        if (front.lengthSqr() < 1e-4) front = Math.abs(up.y) < 0.9 ? new Vec3(0, 1, 0).subtract(up.scale(up.y)) : new Vec3(0, 0, 1);
        front = front.normalize();
        Vec3 x = up.cross(front).normalize(), z = x.cross(up);
        return new Pose(at, new Quaterniond().setFromNormalized(new org.joml.Matrix3d(x.x, x.y, x.z, up.x, up.y, up.z, z.x, z.y, z.z)));
    }
}
