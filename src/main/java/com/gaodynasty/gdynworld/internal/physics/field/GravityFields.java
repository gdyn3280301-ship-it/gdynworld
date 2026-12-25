package com.gaodynasty.gdynworld.internal.physics.field;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Gravity;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.PhysicsEngine;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** {@link Gravity} 的实现。没摆引力源时只查一次空表。 */
public final class GravityFields {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "gravity_field");
    private static final Vec3 NORMAL = new Vec3(0, -1, 0);
    private static final Emitters<Gravity.Field> ALL = new Emitters<>();
    /** 重力属性正被我们改着的活物。 */
    private static final Map<ServerLevel, Set<LivingEntity>> CHANGED = com.gaodynasty.gdynworld.api.script.PerLevel.map();

    private GravityFields() {}

    public static Gravity.Source add(ScriptBase owner, ServerLevel level, @Nullable RigidBody on, Vec3 at, Gravity.Field field) {
        return ALL.add(owner, level, on, at, field, (s, remove) -> new Gravity.Source() {
            private boolean on = true;

            @Override public void field(Gravity.Field f) { s.what = f; }

            @Override public void at(Vec3 to) {
                Emitters.finite(to);
                s.at = to;
            }

            @Override public void close() {
                if (!on) return;
                on = false;
                remove.run();
                owner.disown(this);
            }

            @Override public boolean active() {
                return on && (s.on == null || s.on.active());
            }
        });
    }

    public static void hold(ServerLevel level, BlockPos pos, Gravity.Field field, int ticks) {
        ALL.hold(level, pos, field, ticks);
    }

    public static Vec3 at(ServerLevel level, Vec3 point) {
        return PhysicsRule.GRAVITY.on() ? sum(ALL.live(level), point, null, 0) : NORMAL;
    }

    public static void clear() {
        ALL.clear();
        CHANGED.clear();
    }

    /** 这一点的重力。{@code self} 是受力的物体，装在它身上的不算；{@code weight} 不是 0 就把反作用力还给源所在的物体。 */
    private static Vec3 sum(List<Emitters.Source<Gravity.Field>> all, Vec3 at, @Nullable BodyBase self, double weight) {
        Vec3 out = NORMAL;
        Emitters.Source<Gravity.Field> room = null;
        double size = Double.MAX_VALUE;
        for (var s : all) {
            if (!(s.what instanceof Gravity.Zone z) || self != null && s.body == self || !z.box().contains(s.pose.local(at))) continue;
            double v = z.box().getXsize() * z.box().getYsize() * z.box().getZsize();
            if (v >= size) continue;
            size = v;
            room = s;
        }
        if (room != null) {
            out = room.pose.rotate(((Gravity.Zone) room.what).times());
            if (weight != 0 && room.body != null) room.body.forceAt(at, out.scale(-weight));
        }
        for (var s : all) {
            if (!(s.what instanceof Gravity.Well w) || self != null && s.body == self) continue;
            Vec3 d = s.pose.position().subtract(at);
            double r = d.length();
            if (r >= w.reach() || r < 1e-6) continue;
            double edge = r / w.reach();
            // 边上慢慢没掉，不会一步跨进去就猛拽一下
            Vec3 pull = d.scale(w.times() / r * (r > w.core() ? w.core() * w.core() / (r * r) : r / w.core()) * Math.min(1, (1 - edge) * 5));
            out = out.add(pull);
            if (weight != 0 && s.body != null) s.body.forceAt(s.pose.position(), pull.scale(-weight));
        }
        return out;
    }

    private static @Nullable AABB bounds(Emitters.Source<Gravity.Field> s) {
        if (s.what instanceof Gravity.Well w) return AABB.ofSize(s.pose.position(), w.reach() * 2, w.reach() * 2, w.reach() * 2);
        AABB b = ((Gravity.Zone) s.what).box(), out = null;
        for (int i = 0; i < 8; i++) {
            Vec3 p = s.pose.world(new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ));
            out = out == null ? new AABB(p, p) : out.minmax(new AABB(p, p));
        }
        return out;
    }

    public static void tick(ServerLevel level, Collection<? extends BodyBase> bodies) {
        var before = CHANGED.get(level);
        if (ALL.empty(level) && before == null) return;
        var all = PhysicsRule.GRAVITY.on() ? ALL.live(level) : List.<Emitters.Source<Gravity.Field>>of();
        Set<Entity> near = new LinkedHashSet<>();
        for (var s : all) near.addAll(level.getEntities((Entity) null, bounds(s), PhysicsEngine.DEFAULT_FILTER));
        Set<LivingEntity> now = null;
        for (Entity e : near) {
            if (e.isNoGravity() || e.isPassenger()) continue;
            Vec3 g = sum(all, e.position().add(0, Math.min(0.1, e.getBbHeight() / 2), 0), null, 0);
            if (g.equals(NORMAL)) continue;
            var attr = e instanceof LivingEntity living ? living.getAttribute(Attributes.GRAVITY) : null;
            if (attr == null) {
                double own = e.getGravity() / Physics.DT;
                PhysicsEngine.impulse(e, new Vec3(g.x * own, (g.y + 1) * own, g.z * own), false);
                continue;
            }
            // 竖直的一份走原版重力属性：玩家自己的客户端照着算，不晚一刻，悬空也不会被当成作弊踢掉
            var living = (LivingEntity) e;
            double change = Math.round((-g.y - 1) * 64) / 64.0;
            var old = attr.getModifier(ID);
            if (old == null || old.amount() != change) attr.addOrUpdateTransientModifier(new AttributeModifier(ID, change, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (now == null) now = new java.util.HashSet<>();
            now.add(living);
            double own = attr.getBaseValue() / Physics.DT;
            if (g.x != 0 || g.z != 0) PhysicsEngine.impulse(e, new Vec3(g.x * own, 0, g.z * own), false);
            // 摔多疼看落地时多快：重力小，掉得再高也不快
            double fall = Math.min(0, living.getKnownMovement().y);
            if (-g.y < 1) living.fallDistance = (float) Math.min(living.fallDistance, fall * fall / (2 * attr.getBaseValue()));
        }
        if (before != null) for (LivingEntity e : before) if (now == null || !now.contains(e)) {
            var attr = e.getAttribute(Attributes.GRAVITY);
            if (attr != null) attr.removeModifier(ID);
        }
        if (now == null) CHANGED.remove(level);
        else CHANGED.put(level, now);
        if (all.isEmpty()) return;
        for (BodyBase b : bodies) {
            if (!b.simulated() || b.still()) continue;
            double weight = b.gravity() * b.mass();
            if (weight == 0) continue;
            Vec3 g = sum(all, b.center(), b, weight);
            if (!g.equals(NORMAL)) b.force(g.x * weight, (g.y + 1) * weight, g.z * weight, 0, 0, 0);
        }
    }
}
