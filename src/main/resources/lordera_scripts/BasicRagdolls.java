package core;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.Actions;
import com.gaodynasty.gdynworld.api.script.Damage;
import com.gaodynasty.gdynworld.api.script.Explosions;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientCamera;
import com.gaodynasty.gdynworld.api.script.client.ClientDecor;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 核心内置脚本 core:BasicRagdolls：死了不再侧着倒下，变成布娃娃，顺着最后挨的那一下飞出去，挂在台阶上、掉进坑里、漂在水上。
 * 服务端只说谁死了、往哪飞多快；拆模型和物理都在各人的客户端上（{@link ClientDecor}），不挡路、不影响玩法。
 * 关掉这个脚本，或者在客户端脚本里关掉它，就是原版的倒下。用 GLB 模型的 NPC 拆不开，照原版倒。
 */
@Script(defaultOn = true)
public class BasicRagdolls extends RuleScript {
    static final Param.Dbl FORCE = Param.decimal("force", 1).range(0, 5).step(0.25);
    static final Param.Dbl DOWN_SPEED = Param.decimal("down_speed", 9).range(2, 60).step(1);
    static final Param<Boolean> DOWN_PLAYERS = Param.bool("down_players", true), DOWN_NPCS = Param.bool("down_npcs", true), DOWN_MOBS = Param.bool("down_mobs", true);
    private static final String DIED = "lordera:ragdoll", DOWN = "lordera:down";

    @Override
    public void onAttach(MinecraftServer server) {
        own(Damage.KILLED.on(this::died));
        own(Bodies.BLOW.on(b -> {
            if (b.body() != null && b.speed() * Math.min(1, b.body().mass() / 2) >= DOWN_SPEED.get(this)) fell(b.victim(), b.push().scale(b.speed()), (int) Math.min(60, 10 + b.speed()));
        }));
        own(Explosions.BLAST.on(b -> {
            if (!PhysicsRule.KNOCKDOWN.on()) return;
            double reach = b.radius() * 1.3;
            for (LivingEntity e : b.level().getEntitiesOfClass(LivingEntity.class, AABB.ofSize(b.center(), reach * 2, reach * 2, reach * 2))) {
                Vec3 way = e.getBoundingBox().getCenter().subtract(b.center());
                double d = way.length();
                if (d < reach && Explosion.getSeenPercent(b.center(), e) > 0.4) fell(e, way.normalize().scale(8 * (1 - d / reach) + 3), 25);
            }
        }));
        own(Actions.DOWNED.on(d -> ScriptEvents.of(DOWN).entity("entity", d.who()).integer("phase", d.phase().ordinal())
                .vec("speed", d.who().getDeltaMovement().scale(20)).vec("push", d.way().scale(0.5)).tracking(d.who())));
    }

    /** 撞飞、炸飞了还活着：翻滚倒地，自己爬起来。站得越稳的越不容易倒。 */
    private void fell(LivingEntity who, Vec3 way, int lie) {
        if (!PhysicsRule.KNOCKDOWN.on() || !(who instanceof GdynNpc ? DOWN_NPCS : who instanceof Player ? DOWN_PLAYERS : DOWN_MOBS).get(this)) return;
        if (who.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 0.8) Actions.knockdown(who, lie, way);
    }

    private void died(Damage.Killed k) {
        LivingEntity who = k.victim();
        var by = k.source().getDirectEntity();
        Vec3 way = k.way();
        // 箭和弹幕往它飞的方向带，不是从射手指过来
        if (by != null && k.source().is(DamageTypeTags.IS_PROJECTILE) && by.getDeltaMovement().lengthSqr() > 1e-4) way = by.getDeltaMovement().normalize();
        double push = k.source().is(DamageTypeTags.IS_EXPLOSION) ? 9 : way == Vec3.ZERO ? 0 : 4;
        ScriptEvents.of(DIED).entity("entity", who).vec("speed", who.getDeltaMovement().scale(20))
                .vec("push", way.scale(push).add(0, push * 0.35, 0).scale(FORCE.get(this))).tracking(who);
    }

    public static class Client extends ClientScript {
        static final Param<Double> LIFE = Param.decimal("life", 8).range(1, 120).step(1).label("hud.gdynworld.param.ragdoll_life");
        static final Param<Double> STIFF = Param.decimal("stiff", 1).range(0, 5).step(0.25).label("hud.gdynworld.param.ragdoll_stiff");
        static final Param<Integer> MOST = Param.integer("most", 24).range(0, 200).step(4).label("hud.gdynworld.param.ragdoll_most");
        static final Param<Boolean> NPCS = Param.bool("npcs", true).label("hud.gdynworld.param.ragdoll_npcs");
        static final Param<Boolean> PLAYERS = Param.bool("players", true).label("hud.gdynworld.param.ragdoll_players");
        static final Param<Boolean> MOBS = Param.bool("mobs", true).label("hud.gdynworld.param.ragdoll_mobs");
        private static final double RANGE = 64;

        /** 已经变成布娃娃的不再画原来的。 */
        private final Map<Integer, LivingEntity> hidden = new HashMap<>();
        private final ArrayDeque<List<ClientDecor.Piece>> dolls = new ArrayDeque<>();

        @Override
        public void init() {
            ClientEvents.on(DIED, this::fall);
            ClientEvents.on(DOWN, this::down);
            RenderHooks.ENTITY.on((e, draw) -> hidden.get(e.getId()) == e ? false : draw);
        }

        @Override
        public void tick() {
            // 尸体没了，或者又活过来了
            if (!hidden.isEmpty()) hidden.values().removeIf(e -> e.isRemoved() || !downs.containsKey(e.getId()) && e.isAlive() && e.tickCount - born.getOrDefault(e.getId(), 0) > 10);
            if (hidden.isEmpty()) born.clear();
            downs.entrySet().removeIf(d -> !hold(d.getValue()));
            lean(Minecraft.getInstance());
            dolls.removeIf(d -> d.stream().noneMatch(ClientDecor.Piece::active));
        }

        private final Map<Integer, Integer> born = new HashMap<>();

        /** 活着倒下的：布娃娃拴在实体身上，起来时一节一节挪回站着的样子。 */
        private static final class Fallen {
            LivingEntity who;
            List<ClientDecor.Piece> doll;
            List<Colliders.Pose> from, to;
            int rise = -1;
        }

        private final Map<Integer, Fallen> downs = new HashMap<>();
        /** 自己倒着时镜头歪多少。 */
        private double tilt, lean;

        private void down(ScriptEvents.Data data) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || !(data.entity("entity", mc.level) instanceof LivingEntity who)) return;
            int phase = data.integer("phase");
            if (who == mc.player) lean = phase == 0 ? data.vec("push").dot(new Vec3(-Math.cos(Math.toRadians(who.getYRot())), 0, -Math.sin(Math.toRadians(who.getYRot())))) < 0 ? -55 : 55 : 0;
            Fallen f = downs.get(who.getId());
            if (phase == 0 && f == null) {
                fall(data);
                if (hidden.get(who.getId()) != who || !who.isAlive()) return;
                f = new Fallen();
                f.who = who;
                f.doll = dolls.peekLast();
                downs.put(who.getId(), f);
            } else if (phase == 1 && f != null && f.rise < 0) {
                f.rise = 0;
                var limbs = ClientDecor.limbs(who);
                f.from = new ArrayList<>();
                f.to = new ArrayList<>();
                if (limbs.size() == f.doll.size()) for (int i = 0; i < limbs.size(); i++) {
                    f.from.add(about(f.doll.get(i).pose(1), who.position(), -1));
                    f.to.add(about(limbs.get(i).at(), who.position(), -1));
                }
            } else if (phase == 2 && f != null) f.rise = Actions.RISE;
        }

        private static Colliders.Pose about(Colliders.Pose p, Vec3 at, int sign) {
            return new Colliders.Pose(p.position().add(at.scale(sign)), p.x(), p.y(), p.z(), p.w());
        }

        /** 返回 false：完了，换回原来的模型。 */
        private boolean hold(Fallen f) {
            LivingEntity who = f.who;
            if (!who.isAlive()) return false;   // 躺着死了，就这样留着
            if (who.isRemoved() || f.rise >= Actions.RISE || f.doll.stream().noneMatch(ClientDecor.Piece::active)) {
                f.doll.forEach(ClientDecor.Piece::remove);
                hidden.remove(who.getId(), who);
                return false;
            }
            if (f.rise >= 0) {
                double t = Math.min(1, ++f.rise / (double) (Actions.RISE - 1));
                t = t * t * (3 - 2 * t);
                for (int i = 0; i < f.from.size(); i++) f.doll.get(i).place(about(f.from.get(i).interpolate(f.to.get(i), t), who.position(), 1));
                return true;
            }
            // 真身在哪是服务端说了算，身子偏了就拉回来
            ClientDecor.Piece body = f.doll.get(0);
            Vec3 off = who.position().add(0, 0.35, 0).subtract(body.pose(1).position());
            if (off.length() > 0.25) for (var p : f.doll) {
                Vec3 pull = off.scale(5).subtract(p.velocity());
                p.push(new Vec3(pull.x, off.y > 0.6 ? pull.y : 0, pull.z).scale(0.012), p.pose(1).position());
            }
            return true;
        }

        private void lean(Minecraft mc) {
            if (mc.player == null || !mc.player.isAlive()) lean = 0;
            if (tilt == 0 && lean == 0) return;
            tilt += (lean - tilt) * 0.25;
            if (Math.abs(tilt - lean) < 0.5) tilt = lean;
            ClientCamera.roll(mc.options.getCameraType().isFirstPerson() ? tilt : 0);
        }

        private void fall(ScriptEvents.Data data) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || !(data.entity("entity", mc.level) instanceof LivingEntity who) || hidden.get(who.getId()) == who) return;
            if (!(who instanceof GdynNpc ? NPCS : who instanceof Player ? PLAYERS : MOBS).get(this) || MOST.get(this) <= 0) return;
            if (who == mc.player && mc.options.getCameraType().isFirstPerson()) return;
            if (who.distanceToSqr(mc.gameRenderer.getMainCamera().getPosition()) > RANGE * RANGE) return;
            var limbs = ClientDecor.limbs(who);
            if (limbs.isEmpty()) return;
            // 站在船上跟着走的，服务端的速度里没有船的那份
            Vec3 speed = data.vec("speed"), seen = who.position().subtract(who.xo, who.yo, who.zo).scale(20);
            if (seen.lengthSqr() > speed.lengthSqr() && seen.lengthSqr() < 60 * 60) speed = seen;
            var random = who.getRandom();
            Vec3 push = data.vec("push"), middle = who.getBoundingBox().getCenter();
            // 从腰上面一点推，人会往后翻
            Vec3 spin = new Vec3(0, 1, 0).cross(push).scale(0.35 / Math.max(0.6, who.getBbHeight() / 1.8))
                    .add(random.nextGaussian() * 0.8, random.nextGaussian() * 0.8, random.nextGaussian() * 0.8);
            List<ClientDecor.Piece> doll = new ArrayList<>();
            for (var limb : limbs) {
                var box = limb.box();
                Vec3 size = new Vec3(Math.max(0.06, box.getXsize()), Math.max(0.06, box.getYsize()), Math.max(0.06, box.getZsize()));
                var shape = new Colliders.Shape(List.of(new Colliders.Box(new Colliders.Pose(box.getCenter()), size)));
                Vec3 off = limb.at().world(box.getCenter()).subtract(middle);
                var piece = ClientDecor.spawn(Decor.shape(shape).mass(Math.max(0.01, size.x * size.y * size.z * 0.9)).material(0.7, 0.05)
                        .velocity(speed.add(push).add(spin.cross(off)), spin).life((int) (LIFE.get(this) * 20)), limb.at(), limb.paint());
                if (piece == null) return;
                if (!doll.isEmpty()) {
                    Vec3 out = limb.at().world(box.getCenter()).subtract(limb.at().position());
                    if (out.lengthSqr() < 1e-4) out = new Vec3(0, 1, 0);
                    ClientDecor.join(doll.get(0), piece, limb.at().position(), out, 70, 35, STIFF.get(this));
                }
                doll.add(piece);
            }
            hidden.put(who.getId(), who);
            born.put(who.getId(), who.tickCount);
            dolls.add(doll);
            while (dolls.size() > MOST.get(this)) dolls.poll().forEach(ClientDecor.Piece::remove);
        }
    }
}
