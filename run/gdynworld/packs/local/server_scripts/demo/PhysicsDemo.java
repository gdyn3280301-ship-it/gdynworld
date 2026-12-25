package demo;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.Region;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.PlayerScript;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import physics.Buoyancy;
import physics.ConstantAccel;
import physics.GravityScale;
import physics.LinearDrag;
import physics.SpeedController;
import physics.WindSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 物理框架示例（挂到玩家，默认不启用）。用到脚本库 {@code physics/} 里的风场、线性阻力、恒定加速度和控速器。
 * <ul>
 * <li>「起风」：第一次在面前放一轻（质量 1）一重（质量 4）两个盔甲架，开一片 48 格的区域，
 *     沿视线吹风；之后每放一次再加一个风源（运行中增删，风先合成再算一次阻力）。</li>
 * <li>「冲量」：给两个盔甲架同一个向上的冲量，轻的跳得高、重的跳得低。</li>
 * <li>「控速」：开 / 关两个盔甲架身上的控速器，以 4 格/秒朝你走，同时还受风；再加一份上升的恒定加速度表示托举。</li>
 * <li>「低重力」：开 / 关你周围 48 格的低重力区（重力 ×0.25，掉落物、生物、船、盔甲架都算，流体里加浮力）；
 *     你自己走属性修饰（客户端没有延迟）。</li>
 * <li>「撤销」：关掉这次示例登记的所有来源，盔甲架删掉，原版行为恢复。</li>
 * </ul>
 */
public final class PhysicsDemo extends PlayerScript {
    private static final ResourceLocation HEAVY = ResourceLocation.fromNamespaceAndPath("demo", "physics_heavy");
    private static final Map<UUID, Demo> DEMOS = new HashMap<>();

    private static final class Demo {
        final WindSet wind = new WindSet();
        final List<ArmorStand> stands = new ArrayList<>();
        final List<Handle> controllers = new ArrayList<>();
        final List<Handle> gravity = new ArrayList<>();
        Region region;
    }

    @Effect(cooldown = 10)
    public static class Wind extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            ServerPlayer me = t.actor(ServerPlayer.class);
            ServerLevel level = me.serverLevel();
            Demo d = DEMOS.computeIfAbsent(me.getUUID(), k -> new Demo());
            Vec3 look = me.getLookAngle().multiply(1, 0, 1).normalize();
            if (d.region == null || !d.region.active()) {
                Vec3 front = me.position().add(look.scale(4));
                d.stands.add(stand(level, front.add(look.yRot((float) Math.PI / 2)), 0));
                d.stands.add(stand(level, front.add(look.yRot((float) -Math.PI / 2)), 3));   // 质量 1 + 3
                // 两个盔甲架和你都在同一片风里：阻力系数 6 质量单位/秒，只算水平
                d.region = Physics.region(level, new AABB(me.blockPosition()).inflate(24),
                        new LinearDrag(d.wind, 6, true));
            }
            d.wind.add(WindSet.breeze(me.position(), look.scale(8), 24, 0.3));
            me.sendSystemMessage(Component.translatable("message.demo.physics_wind", d.wind.size()));
            return null;
        }
    }

    @Effect(cooldown = 20)
    public static class Impulse extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            Demo d = DEMOS.get(t.actor(ServerPlayer.class).getUUID());
            if (d != null) {
                for (ArmorStand s : d.stands) {
                    Physics.impulse(s, new Vec3(0, 10, 0));   // Δv = 10 / m：轻的 10 格/秒，重的 2.5
                }
            }
            return null;
        }
    }

    @Effect(cooldown = 10)
    public static class Steer extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            ServerPlayer me = t.actor(ServerPlayer.class);
            Demo d = DEMOS.get(me.getUUID());
            if (d == null) return null;
            if (!d.controllers.isEmpty()) {
                d.controllers.forEach(Handle::close);
                d.controllers.clear();
                return null;
            }
            for (ArmorStand s : d.stands) {
                d.controllers.add(Physics.attach(s, new SpeedController(body -> {
                    Vec3 to = me.position().subtract(body.position()).multiply(1, 0, 1);
                    return to.lengthSqr() < 4 ? Vec3.ZERO : to.normalize().scale(4);
                }, 0.25, 40, true)));
                d.controllers.add(Physics.attach(s, new ConstantAccel(new Vec3(0, 6, 0))));
            }
            return null;
        }
    }

    private static final ResourceLocation LOW_G = ResourceLocation.fromNamespaceAndPath("demo", "physics_low_gravity");

    @Effect(cooldown = 10)
    public static class Gravity extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            ServerPlayer me = t.actor(ServerPlayer.class);
            Demo d = DEMOS.computeIfAbsent(me.getUUID(), k -> new Demo());
            if (!d.gravity.isEmpty()) {
                d.gravity.forEach(Handle::close);
                d.gravity.clear();
                me.sendSystemMessage(Component.translatable("message.demo.physics_gravity_off"));
                return null;
            }
            AABB box = new AABB(me.blockPosition()).inflate(24);
            // 区域里除了你自己的都按力源算；你自己走属性，免得客户端晚一刻
            d.gravity.add(Physics.region(me.serverLevel(), box, e -> e != me && !e.isSpectator() && e.isAlive(),
                    new GravityScale(0.25)));
            d.gravity.add(Physics.region(me.serverLevel(), box, new Buoyancy(0.6, 2)));
            d.gravity.add(Physics.gravityScale(me, LOW_G, 0.25));
            me.sendSystemMessage(Component.translatable("message.demo.physics_gravity_on"));
            return null;
        }
    }

    @Effect(cooldown = 10)
    public static class Clear extends Skill<ServerPlayer> {
        @Override
        public Behavior<ServerPlayer> task(SkillTarget t) {
            Demo d = DEMOS.remove(t.actor(ServerPlayer.class).getUUID());
            if (d != null) {
                if (d.region != null) d.region.close();
                d.controllers.forEach(Handle::close);   // 盔甲架没了也会自动撤，这里显式关
                d.gravity.forEach(Handle::close);
                d.stands.forEach(s -> s.discard());
            }
            return null;
        }
    }

    private static ArmorStand stand(ServerLevel level, Vec3 pos, double extraMass) {
        ArmorStand s = new ArmorStand(EntityType.ARMOR_STAND, level);
        s.moveTo(pos.x, pos.y, pos.z, 0, 0);
        if (extraMass > 0) {
            var mass = s.getAttribute(Physics.MASS);
            if (mass != null) mass.addPermanentModifier(new AttributeModifier(HEAVY, extraMass, AttributeModifier.Operation.ADD_VALUE));
            s.setCustomName(Component.translatable("message.demo.physics_heavy"));
            s.setCustomNameVisible(true);
        }
        level.addFreshEntity(s);
        return s;
    }
}
