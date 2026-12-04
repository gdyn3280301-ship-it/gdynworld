package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.Effects;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Orig;
import com.gaodynasty.gdynworld.api.script.Select;
import com.gaodynasty.gdynworld.api.script.SelectionSpec;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class ShadowSwords extends NpcScript {
    private static final double RAIN_RANGE = 23;
    private static final double RAIN_RADIUS = 6;
    private static final double GOLD_RANGE = 12;
    private static final double RANK_RANGE = 17;
    private static final double ORBIT_RADIUS = 3.6;
    private static final int ORBIT_TICKS = 42;
    private static final int CAST_TICK = 9;
    private static final String SIGIL = "ShadowSwords:sigil";
    private static final String STRIKE = "ShadowSwords:strike";
    private static final int VIOLET = 0xFF9860FF;
    private static final int GOLD = 0xFFFFBD35;
    private static final ResourceLocation SUMMON = ResourceLocation.parse("gdynworld:npc/shadow_swords_summon");
    private static final ResourceLocation SWEEP = ResourceLocation.parse("gdynworld:npc/shadow_swords_sweep");
    private static final ResourceLocation CLEAVE = ResourceLocation.parse("gdynworld:npc/shadow_swords_cleave");
    private static final DustParticleOptions SHADOW_DUST = dust(0x9A49FF, 1.15F);
    private static final DustParticleOptions GOLD_DUST = dust(0xFFBB26, 1.3F);
    private static final Vec3 DOWN = new Vec3(0, -1, 0);
    private long retreatAfter;

    @Override
    public void onAttach(GdynNpc npc) {
        AnimationDefs.define(SUMMON, spellPose(0, 30));
        AnimationDefs.define(SWEEP, spellPose(65, 32));
        AnimationDefs.define(CLEAVE, spellPose(-23, 32));
        Fx.define(SIGIL, Fx.create()
                .ring().size(1.1F, 6).alpha(0.95F, 0).time(0, 1150).thickness(0.12F)
                .diamond().size(1.3F, 5.6F).alpha(0.9F, 0).spin(105).time(0, 1100).thickness(0.11F)
                .square().size(1.2F, 4.3F).alpha(0.65F, 0).spin(-85).time(120, 940).color(0xFFC9B2FF));
        Fx.define(STRIKE, Fx.create()
                .ring().size(0.35F, 4.3F).alpha(1, 0).time(0, 380).thickness(0.19F)
                .diamond().size(0.5F, 3.1F).alpha(0.85F, 0).spin(170).time(25, 390));
    }

    private static KeyframeAnim spellPose(int swingYaw, int priority) {
        return KeyframeAnim.of(17, false, priority)
                .rotation("body", 0, 0, 0, 0).rotation("body", 6, -13, -swingYaw / 2.0F, 0)
                .rotation("body", CAST_TICK, 18, swingYaw, 0).rotation("body", 17, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 6, -158, 0, -30)
                .rotation("right_arm", CAST_TICK, -85, swingYaw / 2.0F, -28).rotation("right_arm", 17, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 6, -149, 0, 30)
                .rotation("left_arm", CAST_TICK, -85, swingYaw / 2.0F, 28).rotation("left_arm", 17, 0, 0, 0);
    }

    @Around("tree:lordera:combat/utility")
    public Node addSwordArts(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        if (selector == null) {
            return original;
        }
        return selector.withTask(6, (actor, enemy) -> combatSpell(actor, enemy, skill(Orbit.class), "Orbit", 4.2, ""))
                .withCandidate(this::chooseRetreat)
                .withTask(4.6, (actor, enemy) -> combatSpell(actor, enemy, skill(Gilded.class), "Gilded",
                        GOLD_RANGE, actor.getRandom().nextBoolean() ? "sweep" : "cleave"))
                .withTask(4.3, (actor, enemy) -> combatSpell(actor, enemy, skill(Rain.class), "Rain", RAIN_RANGE, ""))
                .withTask(3, (actor, enemy) -> combatSpell(actor, enemy, skill(Rank.class), "Rank", RANK_RANGE, ""))
                .withCandidate(this::chooseHold);
    }

    private static NpcTask combatSpell(GdynNpc npc, LivingEntity enemy, SwordSkill skill, String key, double reach, String mode) {
        if (skill == null || !skill.isReady() || !skill.hasSword(npc) || npc.distanceToSqr(enemy) > reach * reach
                || !npc.hasLineOfSight(enemy)) {
            return null;
        }
        SkillTarget target = key.equals("Orbit") ? SkillTarget.none(npc.position())
                : new SkillTarget(TargetType.POINT, enemy.position(), enemy, null, null).withMode(mode);
        return Effects.task(npc, "ShadowSwords." + key, target, true);
    }

    private UtilitySelector.Choice chooseRetreat(GdynNpc npc, LivingEntity enemy) {
        return npc.distanceToSqr(enemy) < 36 && npc.level().getGameTime() >= retreatAfter && hasAnySword(npc)
                ? new UtilitySelector.Choice(5, () -> new Spacing(enemy, true)) : null;
    }

    private UtilitySelector.Choice chooseHold(GdynNpc npc, LivingEntity enemy) {
        double distance = npc.distanceToSqr(enemy);
        return distance >= 36 && distance <= 15 * 15 && npc.hasLineOfSight(enemy) && hasAnySword(npc)
                ? new UtilitySelector.Choice(1.2, () -> new Spacing(enemy, false)) : null;
    }

    private final class Spacing implements Node {
        private final LivingEntity enemy;
        private final boolean retreat;
        private int ticks;

        private Spacing(LivingEntity enemy, boolean retreat) {
            this.enemy = enemy;
            this.retreat = retreat;
        }

        @Override
        public void start(GdynNpc npc) {
            npc.getNavigation().stop();
            if (!retreat) {
                return;
            }
            Vec3 away = npc.position().subtract(enemy.position()).multiply(1, 0, 1).normalize();
            if (away.lengthSqr() < 0.01) {
                away = new Vec3(1, 0, 0);
            }
            for (float angle : new float[]{0, 0.72F, -0.72F}) {
                BlockPos goal = BlockPos.containing(npc.position().add(away.yRot(angle).scale(8)));
                var path = npc.getNavigation().createPath(goal, 1);
                if (path != null && path.canReach() && npc.getNavigation().moveTo(path, 1.28)) {
                    return;
                }
            }
        }

        @Override
        public Status tick(GdynNpc npc) {
            npc.getLookControl().setLookAt(enemy, 40, 40);
            double distance = npc.distanceToSqr(enemy);
            boolean done = !enemy.isAlive() || (retreat
                    ? ++ticks >= 28 || distance >= 100 || npc.getNavigation().isDone()
                    : ++ticks >= 8 || distance < 36 || distance > 225);
            return done ? Status.SUCCESS : Status.RUNNING;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (retreat) {
                npc.getNavigation().stop();
                retreatAfter = npc.level().getGameTime() + 10;
            }
        }

        @Override public String phase() { return ""; }
        @Override public long body() { return BodyParts.LEGS.bit(); }
    }

    public abstract static class SwordSkill extends Skill<GdynNpc> {
        private final Item primary;
        private final Item secondary;
        private final int wear;

        protected SwordSkill(Item primary, Item secondary, int wear) {
            this.primary = primary;
            this.secondary = secondary;
            this.wear = wear;
        }

        final boolean hasSword(GdynNpc npc) {
            return slotOf(npc, primary) >= 0 || secondary != null && slotOf(npc, secondary) >= 0;
        }

        final SelectionSpec root() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(hasSword(npc), "fail.gdynworld.shadow_swords.missing"));
        }

        @Override
        public final NpcTask task(SkillTarget target) {
            return new Cast(this, target);
        }

        protected ResourceLocation animation(SkillTarget target) {
            return SUMMON;
        }

        protected abstract boolean release(ServerLevel level, GdynNpc npc, SkillTarget target, Item first, Item second);
    }

    @Effect(target = TargetType.POINT, range = RAIN_RANGE, walkTo = false, cooldown = 120,
            tags = "attack", body = "lordera:hands", color = VIOLET, castFx = "")
    public static final class Rain extends SwordSkill {
        public Rain() { super(Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, 5); }
        @Override public SelectionSpec selection() { return root().point("at"); }

        @Override
        protected boolean release(ServerLevel level, GdynNpc npc, SkillTarget target, Item first, Item second) {
            Vec3 at = target.currentPos();
            Fx.at(level, at.add(0, 0.13, 0), SIGIL, VIOLET);
            rainWave(level, npc, at, first, second, 0);
            return true;
        }
    }

    @Effect(cooldown = 90, tags = "defense", body = "lordera:hands", color = 0xFFC9DCF3, castFx = "")
    public static final class Orbit extends SwordSkill {
        public Orbit() { super(Items.IRON_SWORD, null, 3); }
        @Override public SelectionSpec selection() { return root(); }

        @Override
        protected boolean release(ServerLevel level, GdynNpc npc, SkillTarget target, Item first, Item second) {
            Fx.on(npc, SIGIL, 0xFFC9DCF3);
            boolean displayed = false;
            for (int i = 0; i < 8; i++) {
                final double offset = i * Math.PI / 4;
                displayed |= display(level, npc, first, 1.55F, ORBIT_TICKS, tick -> {
                    double angle = offset + tick * 0.32;
                    Vec3 p = npc.position().add(Math.cos(angle) * 2.4, 1.05, Math.sin(angle) * 2.4);
                    return new Frame(p, new Vec3(-Math.sin(angle), 0, Math.cos(angle)));
                });
            }
            if (displayed) {
                orbitStrike(level, npc, 0);
            }
            return displayed;
        }
    }

    @Effect(target = TargetType.POINT, range = GOLD_RANGE, walkTo = false, cooldown = 160,
            modes = {"sweep", "cleave"}, tags = "attack", body = "lordera:hands", color = GOLD, castFx = "")
    public static final class Gilded extends SwordSkill {
        public Gilded() { super(Items.GOLDEN_SWORD, null, 4); }

        @Override
        public SelectionSpec selection() {
            return root().then(Select.mode("form").branch("sweep", Select.point("at")).branch("cleave", Select.point("at")));
        }

        @Override
        protected ResourceLocation animation(SkillTarget target) {
            return isCleave(target) ? CLEAVE : SWEEP;
        }

        @Override
        protected boolean release(ServerLevel level, GdynNpc npc, SkillTarget target, Item first, Item second) {
            return giantSword(level, npc, target.currentPos(), isCleave(target));
        }

        private static boolean isCleave(SkillTarget target) {
            return target.args().is("form", "cleave") || "cleave".equals(target.mode());
        }
    }

    @Effect(target = TargetType.POINT, range = RANK_RANGE, walkTo = false, cooldown = 64,
            tags = "attack", body = "lordera:hands", color = 0xFFCDAAA2, castFx = "")
    public static final class Rank extends SwordSkill {
        public Rank() { super(Items.STONE_SWORD, Items.WOODEN_SWORD, 2); }
        @Override public SelectionSpec selection() { return root().point("at"); }

        @Override
        protected boolean release(ServerLevel level, GdynNpc npc, SkillTarget target, Item first, Item second) {
            Vec3 forward = forward(npc, target.currentPos());
            if (first != null) {
                swordRank(level, npc, forward, first, first == Items.STONE_SWORD);
            }
            if (second != null) {
                swordRank(level, npc, forward, second, false);
            }
            return true;
        }
    }

    private static final class Cast implements NpcTask {
        private final SwordSkill skill;
        private final SkillTarget target;
        private int ticks;
        private int animation;
        private boolean cast;

        Cast(SwordSkill skill, SkillTarget target) {
            this.skill = skill;
            this.target = target;
        }

        @Override
        public void start(GdynNpc npc) {
            if (skill.hasSword(npc)) {
                animation = NpcAnimation.play(npc, skill.animation(target), 17);
                Fx.on(npc, SIGIL, skill.color());
                npc.playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.8F, 0.86F);
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0) {
                return true;
            }
            if (target.type() != TargetType.NONE) {
                Vec3 aim = target.currentPos();
                npc.getLookControl().setLookAt(aim.x, aim.y + 0.5, aim.z, 45, 45);
            }
            if (++ticks < CAST_TICK) {
                return false;
            }
            if (!(npc.level() instanceof ServerLevel level)
                    || target.type() != TargetType.NONE && npc.distanceToSqr(target.currentPos()) > skill.range() * skill.range()) {
                return true;
            }
            int first = slotOf(npc, skill.primary);
            int second = skill.secondary == null ? -1 : slotOf(npc, skill.secondary);
            if (first < 0 && second < 0) {
                return true;
            }
            cast = skill.release(level, npc, target, first < 0 ? null : skill.primary, second < 0 ? null : skill.secondary);
            if (cast) {
                wearSword(level, npc, first, skill.wear);
                wearSword(level, npc, second, skill.wear);
                npc.playSound(SoundEvents.TRIDENT_THROW.value(), 0.86F, 1.19F);
            }
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (!cast && animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
        }

        @Override public boolean succeeded() { return cast; }
        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static void rainWave(ServerLevel level, GdynNpc npc, Vec3 at, Item first, Item second, int wave) {
        if (!active(level, npc)) {
            return;
        }
        var focus = level.getEntitiesOfClass(LivingEntity.class, new AABB(at, at).inflate(RAIN_RADIUS, 4, RAIN_RADIUS),
                enemy -> Fight.isEnemy(npc, enemy) && inRainArea(at, enemy)).stream()
                .sorted(Comparator.comparingDouble(enemy -> enemy.distanceToSqr(at))).limit(6).toList();
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4 + wave * 0.74;
            LivingEntity mark = i < 6 && !focus.isEmpty() ? focus.get(i % focus.size()) : null;
            double r = mark == null ? 0.45 + npc.getRandom().nextDouble() * 5.4 : i < focus.size() ? 0 : 0.48;
            Vec3 base = mark == null ? at : mark.position();
            Vec3 point = base.add(Math.cos(angle) * r, 10 + npc.getRandom().nextDouble() * 2.5, Math.sin(angle) * r);
            Item sword = first != null && (second == null || i % 2 == 0) ? first : second;
            flySword(level, npc, sword, point, DOWN.scale(1.65), 1.65F, sword == Items.NETHERITE_SWORD ? 13 : 10, at, mark);
            sparks(level, point, SHADOW_DUST, 5);
        }
        if (wave < 2) {
            Gdyn.later(level, 6, () -> rainWave(level, npc, at, first, second, wave + 1));
        }
    }

    private static boolean inRainArea(Vec3 center, LivingEntity entity) {
        Vec3 offset = entity.position().subtract(center);
        return offset.horizontalDistanceSqr() <= RAIN_RADIUS * RAIN_RADIUS && Math.abs(offset.y) <= 4;
    }

    private static void swordRank(ServerLevel level, GdynNpc npc, Vec3 forward, Item sword, boolean horizontal) {
        Vec3 side = new Vec3(-forward.z, 0, forward.x);
        Vec3 start = npc.position().add(forward.scale(1.05)).add(0, 0.84, 0);
        int count = horizontal ? 7 : 5;
        for (int i = 0; i < count; i++) {
            Vec3 point = horizontal ? start.add(side.scale((i - 3) * 0.83))
                    : start.add(forward.scale(i * 0.57)).add(side.scale((i % 2 == 0 ? -1 : 1) * 0.56));
            flySword(level, npc, sword, point, forward.scale(1.23), 1.3F, horizontal ? 8 : 5, null, null);
            sparks(level, point, SHADOW_DUST, 5);
        }
    }

    private static void flySword(ServerLevel level, GdynNpc npc, Item sword, Vec3 origin, Vec3 velocity,
                                 float scale, float damage, Vec3 rainCenter, LivingEntity mark) {
        boolean rain = rainCenter != null;
        Motion motion = tick -> {
            Vec3 at = origin.add(velocity.scale(tick));
            if (tick > 0 && mark != null && Fight.isEnemy(npc, mark) && mark.level() == level && inRainArea(rainCenter, mark)) {
                Vec3 offset = mark.position().subtract(at).multiply(1, 0, 1);
                double correction = Math.min(offset.length(), Math.min(3, tick * 0.42));
                at = at.add(offset.normalize().scale(correction));
            }
            return new Frame(at, velocity);
        };
        display(level, npc, sword, scale, rain ? 26 : 17, motion, (blade, from, to) -> {
            var block = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, npc));
            Vec3 limit = block.getLocation();
            var entity = ProjectileUtil.getEntityHitResult(level, npc, from, limit, new AABB(from, limit).inflate(0.25),
                    e -> e instanceof LivingEntity living && living.isAlive() && (!rain || Fight.isEnemy(npc, living)),
                    rain ? 0.30F : 0.15F);
            if (entity == null && block.getType() == HitResult.Type.MISS) {
                if (blade.tickCount % 3 == 0) {
                    sparks(level, to, SHADOW_DUST, rain ? 5 : 3);
                }
                return false;
            }
            Vec3 p = entity == null ? limit : entity.getLocation();
            if (entity != null && entity.getEntity() instanceof LivingEntity enemy && Fight.isEnemy(npc, enemy)) {
                enemy.hurt(npc.damageSources().indirectMagic(blade, npc), damage);
            } else if (rain && block.getType() == HitResult.Type.BLOCK && block.getDirection() == Direction.UP) {
                rainSplash(level, npc, blade, rainCenter, p, damage);
            }
            sparks(level, p, SHADOW_DUST, rain ? 16 : 9);
            level.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 9, 0.22, 0.25, 0.22, 0.12);
            if (rain && blade.tickCount % 3 == 0) {
                level.playSound(null, p.x, p.y, p.z, SoundEvents.AMETHYST_BLOCK_HIT,
                        net.minecraft.sounds.SoundSource.PLAYERS, 0.62F, 0.87F);
            }
            return true;
        });
    }

    private static void rainSplash(ServerLevel level, GdynNpc npc, Display.ItemDisplay source, Vec3 center, Vec3 impact,
                                  float damage) {
        double radius = 1.25;
        Vec3 from = impact.add(0, 0.1, 0);
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, new AABB(from, from).inflate(radius),
                e -> Fight.isEnemy(npc, e) && inRainArea(center, e) && e.distanceToSqr(from) <= radius * radius)) {
            Vec3 to = enemy.getBoundingBox().getCenter();
            if (level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source))
                    .getType() == HitResult.Type.MISS) {
                enemy.hurt(npc.damageSources().indirectMagic(source, npc), damage * 0.5F);
            }
        }
    }

    private static void orbitStrike(ServerLevel level, GdynNpc npc, int age) {
        if (!active(level, npc) || age >= ORBIT_TICKS) {
            return;
        }
        Vec3 p = npc.position();
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(ORBIT_RADIUS),
                e -> Fight.isEnemy(npc, e) && npc.distanceToSqr(e) <= ORBIT_RADIUS * ORBIT_RADIUS && npc.hasLineOfSight(e))) {
            if (enemy.hurt(npc.damageSources().mobAttack(npc), 6)) {
                Vec3 at = enemy.getBoundingBox().getCenter();
                level.sendParticles(ParticleTypes.SWEEP_ATTACK, at.x, at.y, at.z, 1, 0, 0, 0, 0);
                if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                    Vec3 away = forward(npc, enemy.position());
                    enemy.push(away.x * 0.38, 0.16, away.z * 0.38);
                }
            }
        }
        sparks(level, p.add(0, 0.9, 0), SHADOW_DUST, 10);
        Gdyn.later(level, 10, () -> orbitStrike(level, npc, age + 10));
    }

    private static boolean giantSword(ServerLevel level, GdynNpc npc, Vec3 at, boolean cleave) {
        Vec3 origin = npc.position();
        Vec3 forward = forward(npc, at);
        double reach = Math.max(2, at.subtract(origin).horizontalDistance());
        int length = 14;
        Motion motion = tick -> {
            double t = Math.min(1, tick / (double) (length - 1));
            if (cleave) {
                Vec3 blade = origin.add(forward.scale(reach * (0.55 + 0.45 * t))).add(0, 7.2 - 6.5 * t, 0);
                double arc = Math.toRadians(14 + 154 * t);
                return new Frame(blade, forward.scale(Math.sin(arc)).add(0, Math.cos(arc), 0));
            }
            Vec3 direction = forward.yRot((float) ((t - 0.5) * 2.7));
            return new Frame(origin.add(direction.scale(reach)).add(0, 1.15, 0), direction);
        };
        if (display(level, npc, Items.GOLDEN_SWORD, 6.8F, length + 2, motion)) {
            npc.playSound(SoundEvents.TRIDENT_THUNDER.value(), 1.15F, 1.3F);
            Gdyn.later(level, 2, () -> giantHits(level, npc, motion, new HashSet<>(), 2, length));
            return true;
        }
        return false;
    }

    private static void giantHits(ServerLevel level, GdynNpc npc, Motion motion, Set<UUID> struck, int tick, int length) {
        if (!active(level, npc)) {
            return;
        }
        Vec3 p = motion.at(tick).position();
        sparks(level, p, GOLD_DUST, 16);
        level.sendParticles(ParticleTypes.SWEEP_ATTACK, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        AABB box = new AABB(p, p).inflate(2.25, 2, 2.25);
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> Fight.isEnemy(npc, e) && npc.hasLineOfSight(e) && !struck.contains(e.getUUID()))) {
            if (struck.add(enemy.getUUID()) && enemy.hurt(npc.damageSources().mobAttack(npc), 22)
                    && enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                Vec3 away = forward(npc, enemy.position());
                enemy.push(away.x * 0.85, 0.42, away.z * 0.85);
            }
        }
        if (tick < length) {
            Gdyn.later(level, 2, () -> giantHits(level, npc, motion, struck, tick + 2, length));
        } else {
            Fx.at(level, p, STRIKE, GOLD);
            level.sendParticles(ParticleTypes.FIREWORK, p.x, p.y, p.z, 34, 0.85, 0.66, 0.85, 0.16);
        }
    }

    private record Frame(Vec3 position, Vec3 direction) {}

    @FunctionalInterface
    private interface Motion {
        Frame at(int tick);
    }

    @FunctionalInterface
    private interface Flight {
        boolean hit(Display.ItemDisplay blade, Vec3 from, Vec3 to);
    }

    private static boolean display(ServerLevel level, GdynNpc npc, Item item, float scale, int lifetime, Motion motion) {
        return display(level, npc, item, scale, lifetime, motion, null);
    }

    private static boolean display(ServerLevel level, GdynNpc npc, Item item, float scale, int lifetime,
                                   Motion motion, Flight flight) {
        // 原版物品展示实体支持固定朝向和插值，巨剑不会随镜头转。
        Display.ItemDisplay blade = new Display.ItemDisplay(EntityType.ITEM_DISPLAY, level) {
            @Override
            public void tick() {
                super.tick();
                if (tickCount >= lifetime || !active(level, npc)) {
                    discard();
                    return;
                }
                Frame frame = motion.at(tickCount);
                if (flight != null && flight.hit(this, position(), frame.position())) {
                    discard();
                    return;
                }
                moveFrame(this, frame);
            }

            @Override public boolean shouldBeSaved() { return false; }
        };
        var tag = new CompoundTag();
        var transform = new CompoundTag();
        // 原版剑图标剑尖在右上，ItemDisplay 渲染前绕 Y 轴转 180 度，故显示模型的剑尖指向左上。
        // 把这条斜轴转到本地 +Z。固定展品的偏航和俯仰随后把 +Z 对准实际运动方向。
        Quaternionf rotation = new Quaternionf().rotationTo(-1, 1, 0, 0, 0, 1);
        transform.put("scale", floats(scale, scale, scale));
        transform.put("left_rotation", floats(rotation.x, rotation.y, rotation.z, rotation.w));
        transform.put("right_rotation", floats(0, 0, 0, 1));
        transform.put("translation", floats(0, 0, 0));
        tag.put("transformation", transform);
        tag.putString("billboard", "fixed");
        tag.putFloat("view_range", 1.6F);
        tag.putFloat("width", scale);
        tag.putFloat("height", scale);
        tag.putInt("teleport_duration", flight == null ? 2 : 1);
        blade.load(tag);
        blade.getSlot(0).set(new ItemStack(item));
        moveFrame(blade, motion.at(0));
        return level.addFreshEntity(blade);
    }

    private static void moveFrame(Display.ItemDisplay blade, Frame frame) {
        Vec3 p = frame.position();
        Vec3 direction = frame.direction();
        float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance()));
        blade.moveTo(p.x, p.y, p.z, yaw, pitch);
    }

    private static ListTag floats(float... values) {
        ListTag list = new ListTag();
        for (float value : values) {
            list.add(FloatTag.valueOf(value));
        }
        return list;
    }

    private static Vec3 forward(GdynNpc npc, Vec3 point) {
        Vec3 f = point.subtract(npc.position()).multiply(1, 0, 1).normalize();
        return f.lengthSqr() < 0.01 ? Vec3.directionFromRotation(0, npc.getYRot()) : f;
    }

    private static boolean active(ServerLevel level, GdynNpc npc) {
        return npc.isAlive() && !npc.isRemoved() && npc.level() == level;
    }

    private static DustParticleOptions dust(int rgb, float size) {
        return new DustParticleOptions(new Vector3f((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F), size);
    }

    private static void sparks(ServerLevel level, Vec3 p, DustParticleOptions dust, int count) {
        level.sendParticles(dust, p.x, p.y, p.z, count, 0.22, 0.2, 0.22, 0);
    }

    private static int slotOf(GdynNpc npc, Item sword) {
        for (int i = 0; i < npc.backpack().getSlots(); i++) {
            if (npc.backpack().getStackInSlot(i).is(sword)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean hasAnySword(GdynNpc npc) {
        var backpack = npc.backpack();
        for (int i = 0; i < backpack.getSlots(); i++) {
            Item item = backpack.getStackInSlot(i).getItem();
            if (item == Items.DIAMOND_SWORD || item == Items.NETHERITE_SWORD
                    || item == Items.IRON_SWORD || item == Items.GOLDEN_SWORD
                    || item == Items.STONE_SWORD || item == Items.WOODEN_SWORD) {
                return true;
            }
        }
        return false;
    }

    private static void wearSword(ServerLevel level, GdynNpc npc, int slot, int amount) {
        if (slot < 0) {
            return;
        }
        ItemStack remaining = npc.backpack().getStackInSlot(slot).copy();
        remaining.hurtAndBreak(amount, level, npc, item -> npc.playSound(SoundEvents.ITEM_BREAK, 0.9F, 0.94F));
        npc.backpack().setStackInSlot(slot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
    }
}
