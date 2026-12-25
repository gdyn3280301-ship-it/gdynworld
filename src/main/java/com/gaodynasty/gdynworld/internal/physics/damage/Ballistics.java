package com.gaodynasty.gdynworld.internal.physics.damage;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Shots;
import com.gaodynasty.gdynworld.internal.physics.backend.Backends;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import com.gaodynasty.gdynworld.internal.physics.space.Ship;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** {@link Shots} 的算法，原版弹体也用它的跳弹。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Ballistics {
    /** 和表面夹角的正弦小于它就弹开，石头那么硬的。大约 18 度。 */
    private static final double GRAZE = 0.31;
    /** 弹开后剩多少：沿着表面的，和离开表面的。 */
    private static final double ALONG = 0.85, AWAY = 0.45;

    private Ballistics() {}

    public static Shots.Flight fly(ServerLevel level, Vec3 from, Vec3 velocity, double mass, double radius, double left, @Nullable Entity shooter) {
        List<Vec3> path = new ArrayList<>();
        List<Shots.Mark> marks = new ArrayList<>();
        path.add(from);
        double area = Math.max(0.01, Math.PI * radius * radius);
        for (int n = 0; n < 32 && left > 1e-4 && velocity.lengthSqr() > 1; n++) {
            Vec3 way = velocity.normalize();
            var hit = level.clip(new ClipContext(from, from.add(way.scale(left)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter == null ? CollisionContext.empty() : CollisionContext.of(shooter)));
            Vec3 at = hit.getLocation();
            left -= at.distanceTo(from);
            path.add(at);
            if (hit.getType() == HitResult.Type.MISS) return new Shots.Flight(path, velocity, marks);
            BlockPos pos = hit.getBlockPos().immutable();
            Ship ship = FarZone.ship(level, pos);
            ServerLevel in = ship == null ? level : (ServerLevel) ship.space();
            BlockState state = in.getBlockState(pos);
            Vec3 normal = Vec3.atLowerCornerOf(face(in, pos, hit, ship == null ? at : ship.inside(at)).getNormal());
            if (ship != null) normal = ship.turn(normal);
            BodyBase body = body(level, ship);
            Vec3 bounce = bounce(level, state, ship != null && !(ship instanceof Piece), velocity, normal);
            if (bounce != null) {
                marks.add(new Shots.Mark(Shots.What.BOUNCED, at, normal, at, pos, state));
                sparks(level, at, normal);
                if (body != null) body.knock(at, velocity.subtract(bounce).scale(mass));
                velocity = bounce;
                from = at.add(normal.scale(0.02));
                continue;
            }
            double energy = mass * velocity.lengthSqr() / 2;
            boolean harms = PhysicsRule.IMPACT.on() && (ship == null || ship instanceof Piece) && DamageStore.fair(level, pos);
            double need = harms ? DamageStore.cost(state) * (1 - DamageStore.get(in, pos)) * area : Double.POSITIVE_INFINITY;
            // 粗的一下子打没一整格，细的只留个眼
            double hole = Math.clamp(area * 6, 0.08, 1);
            if (energy > need) {
                Vec3 out = through(level, ship, pos, at, way);
                Vec3 slower = way.scale(Math.sqrt((energy - need) * 2 / mass));
                DamageStore.add(in, pos, hole, 1, false);
                if (body != null) body.knock(at, velocity.subtract(slower).scale(mass));
                marks.add(new Shots.Mark(Shots.What.PIERCED, at, normal, out, pos, state));
                left -= out.distanceTo(at);
                velocity = slower;
                from = out;
                continue;
            }
            if (harms) DamageStore.add(in, pos, hole * energy / need, 1, false);
            if (body != null) {
                body.knock(at, velocity.scale(mass));
                if (!(ship instanceof Piece) && body.fragile()) body.damage(new RigidBody.Damage(body, body.partAt(at), at, Math.sqrt(energy), shooter));
            }
            marks.add(new Shots.Mark(Shots.What.STOPPED, at, normal, at, pos, state));
            return new Shots.Flight(path, Vec3.ZERO, marks);
        }
        return new Shots.Flight(path, velocity.lengthSqr() > 1 ? velocity : Vec3.ZERO, marks);
    }

    private static @Nullable BodyBase body(ServerLevel level, @Nullable Ship ship) {
        if (ship == null) return null;
        for (BodyBase b : Backends.of(level).all(level)) if (b.net == ship.owner()) return b;
        return null;
    }

    /** 正好打在两块方块的棱上，射线会说打中了夹在中间那一面。换成露在外面、离落点最近的那一面。 */
    private static net.minecraft.core.Direction face(Level in, BlockPos pos, BlockHitResult hit, Vec3 at) {
        var said = hit.getDirection();
        if (!in.getBlockState(pos.relative(said)).isCollisionShapeFullBlock(in, pos.relative(said))) return said;
        var best = said;
        double least = 0.05;
        for (var d : net.minecraft.core.Direction.values()) {
            var n = d.getNormal();
            double off = Math.abs((at.x - pos.getX() - 0.5) * n.getX() + (at.y - pos.getY() - 0.5) * n.getY() + (at.z - pos.getZ() - 0.5) * n.getZ() - 0.5);
            if (off >= least || in.getBlockState(pos.relative(d)).isCollisionShapeFullBlock(in, pos.relative(d))) continue;
            least = off;
            best = d;
        }
        return best;
    }

    /** 从这一格的另一头出来。 */
    private static Vec3 through(ServerLevel level, @Nullable Ship ship, BlockPos pos, Vec3 at, Vec3 way) {
        for (double d = 0.05; d < 1.8; d += 0.05) {
            Vec3 p = at.add(way.scale(d));
            if (!BlockPos.containing(ship == null ? p : ship.inside(p)).equals(pos)) return p;
        }
        return at.add(way.scale(1.8));
    }

    /** 弹开以后的速度，弹不开是 null。 */
    private static @Nullable Vec3 bounce(Level level, BlockState state, boolean model, Vec3 v, Vec3 normal) {
        if (!PhysicsRule.RICOCHET.on(level)) return null;
        double into = -v.dot(normal), hard = model ? 1 : Materials.hard(state) * Math.min(1, Materials.tough(state));
        if (into <= 0 || hard < 0.5 || into / v.length() > GRAZE * hard) return null;
        return v.add(normal.scale(into)).scale(ALONG).add(normal.scale(into * AWAY));
    }

    private static void sparks(ServerLevel level, Vec3 at, Vec3 normal) {
        level.sendParticles(ParticleTypes.CRIT, at.x, at.y, at.z, 6, 0.05, 0.05, 0.05, 0.25);
        level.sendParticles(ParticleTypes.SMALL_FLAME, at.x + normal.x * 0.05, at.y + normal.y * 0.05, at.z + normal.z * 0.05, 2, 0.02, 0.02, 0.02, 0.03);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.NEUTRAL, 0.9F, 1.7F + level.random.nextFloat() * 0.3F);
    }

    /** 箭头和钉子一样，只留个眼：按能量算出来的再打一折。 */
    private static final double TIP = 0.1;

    /** 原版和模组的弹体打中方块。两边都算，客户端才不会先插在上面。 */
    @SubscribeEvent(priority = EventPriority.HIGH)
    static void hit(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof BlockHitResult hit) || hit.getType() == HitResult.Type.MISS) return;
        var p = event.getProjectile();
        Level level = p.level();
        Vec3 v = p.getDeltaMovement();
        if (v.lengthSqr() < 0.6) return;
        Ship ship = FarZone.ship(level, hit.getBlockPos());
        boolean model = hit instanceof Colliders.SurfaceHit s && !(ship instanceof Piece) && ship != null;
        BlockState state = model ? Blocks.IRON_BLOCK.defaultBlockState() : (ship == null ? level : ship.space()).getBlockState(hit.getBlockPos());
        Vec3 normal = hit instanceof Colliders.SurfaceHit s ? s.normal : Vec3.atLowerCornerOf(face(level, hit.getBlockPos(), hit, hit.getLocation()).getNormal());
        Vec3 out = p instanceof net.minecraft.world.entity.projectile.AbstractArrow ? bounce(level, state, model, v, normal) : null;
        if (out != null) {
            event.setCanceled(true);
            Vec3 at = hit.getLocation().add(normal.scale(0.06));
            p.setPos(at);
            p.setDeltaMovement(out);
            p.hasImpulse = true;
            if (level instanceof ServerLevel s) sparks(s, at, normal);
            return;
        }
        if (!(level instanceof ServerLevel s) || model || !PhysicsRule.IMPACT.on() || !DamageStore.fair(s, hit.getBlockPos())) return;
        double w = p.getBbWidth(), mass = Math.clamp(w * w * p.getBbHeight() * 0.4, 0.02, 5);
        double much = TIP * mass * v.lengthSqr() * 200 / DamageStore.cost(state);
        if (much > 0.01) DamageStore.add(ship == null ? s : (ServerLevel) ship.space(), hit.getBlockPos(), much, 1, false);
    }
}
