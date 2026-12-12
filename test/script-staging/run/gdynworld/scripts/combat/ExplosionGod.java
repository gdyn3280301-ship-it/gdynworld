package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Cost;
import com.gaodynasty.gdynworld.api.script.CustomProj;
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
import com.gaodynasty.gdynworld.api.script.SelectedArgs;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.api.script.Urgency;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import com.gaodynasty.gdynworld.internal.npc.ai.UtilitySelector;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

public class ExplosionGod extends NpcScript {
    private static final String SCRIPT_ID = "server:combat/ExplosionGod";
    private static final int ORANGE = 0xFFFF642C;
    private static final int GOLD = 0xFFFFC45C;
    private static final double RUSH_RANGE = 19;
    private static final double STICKY_RANGE = 22;
    private static final double LINE_RANGE = 24;
    private static final double HOP_RANGE = 18;
    private static final double WHEEL_RADIUS = 7;
    private static final double LIFT_RANGE = 18;
    private static final double WALL_RANGE = 18;
    private static final int MAZE_SIZE = 8;
    private static final double HEALTH_BONUS = 300;
    private static final double SIGHT_BONUS = 64;
    private static final ResourceLocation EAT_TNT = id("eat_tnt");
    private static final long BOTH = BodyParts.HANDS.bit() | BodyParts.LEGS.bit();
    private static final ResourceLocation HEALTH = id("boss_health");
    private static final ResourceLocation SIGHT = id("boss_sight");
    private static final ResourceLocation RUSH_RESISTANCE = id("rush_resistance");
    private static final ResourceLocation WINDUP = id("fuse");
    private static final ResourceLocation CHARGE = id("charge");
    private static final ResourceLocation SPIN = id("spin");
    private static final ResourceLocation THROW = id("throw");
    private static final ResourceLocation FALL = id("fall");
    private static final ResourceLocation IMPACT = id("impact");
    private static final String FLASH = "ExplosionGod:flash";
    private static final String DOOM = "ExplosionGod:doom";
    private static final String WARNING = "ExplosionGod:warning";
    private static final DustParticleOptions EMBERS = new DustParticleOptions(new Vector3f(1.0F, 0.24F, 0.04F), 1.3F);
    private static final DustParticleOptions RED_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.025F, 0.05F), 1.65F);
    private static final DustParticleOptions GOLD_EDGE = new DustParticleOptions(new Vector3f(1.0F, 0.78F, 0.12F), 1.35F);
    private static final Set<GdynNpc> RUSHING = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private ServerBossEvent bar;
    private boolean detonated;
    private long nextBombardment;

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/explosion_god_" + name);
    }

    @Override
    public void onAttach(GdynNpc npc) {
        var follow = npc.getAttribute(Attributes.FOLLOW_RANGE);
        if (follow != null) {
            follow.addOrUpdateTransientModifier(new AttributeModifier(SIGHT, SIGHT_BONUS, AttributeModifier.Operation.ADD_VALUE));
        }
        var hp = npc.getAttribute(Attributes.MAX_HEALTH);
        if (hp != null) {
            AttributeModifier old = hp.getModifier(HEALTH);
            if (old == null || old.amount() != HEALTH_BONUS) {
                float before = npc.getMaxHealth();
                if (old != null) {
                    hp.removeModifier(HEALTH);
                }
                hp.addPermanentModifier(new AttributeModifier(HEALTH, HEALTH_BONUS, AttributeModifier.Operation.ADD_VALUE));
                npc.heal(Math.max(0, npc.getMaxHealth() - before));
            }
        }
        bar = new ServerBossEvent(Component.translatableWithFallback("boss.gdynworld.explosion_god", "爆炸之神"),
                BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_12);
        AnimationDefs.define(WINDUP, pose(12, false, -150, -155, 19, -29));
        AnimationDefs.define(CHARGE, pose(8, true, 66, -37, 35, 26));
        AnimationDefs.define(SPIN, pose(12, true, -68, -68, -75, 75));
        AnimationDefs.define(THROW, pose(13, false, -165, -108, 40, -16));
        AnimationDefs.define(FALL, pose(8, true, -117, -117, -37, 37));
        AnimationDefs.define(IMPACT, pose(9, false, -65, -65, -34, 34));
        AnimationDefs.define(EAT_TNT, KeyframeAnim.of(28, false, 36)
                .rotation("head", 0, 0, 0, 0).rotation("head", 7, 21, 0, 0)
                .rotation("head", 15, 8, 0, 0).rotation("head", 24, 23, 0, 0).rotation("head", 28, 0, 0, 0)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 6, -106, 22, 13)
                .rotation("right_arm", 24, -103, 22, 13).rotation("right_arm", 28, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 6, -106, -22, -13)
                .rotation("left_arm", 24, -101, -21, -13).rotation("left_arm", 28, 0, 0, 0));
        Fx.define(FLASH, Fx.create()
                .ring().size(0.4F, 7).alpha(1, 0).time(0, 390).thickness(0.23F)
                .ring().size(0.6F, 9).alpha(0.84F, 0).time(60, 560).color(GOLD).thickness(0.11F)
                .diamond().size(0.4F, 5).alpha(0.9F, 0).time(0, 410).spin(220));
        Fx.define(DOOM, Fx.create()
                .ring().size(2, 14).alpha(0.96F, 0).time(0, 900).thickness(0.36F)
                .diamond().size(2, 12.5F).alpha(0.9F, 0).time(0, 810).spin(-165).color(GOLD)
                .ring().size(2, 18).alpha(0.85F, 0).time(140, 890).thickness(0.22F));
        Fx.define(WARNING, Fx.create()
                .ring().size(2.35F, 2.35F).alpha(0.95F, 0.45F).time(0, 1150).thickness(0.11F)
                .ring().size(0.4F, 2.35F).alpha(0.7F, 0).time(0, 1100).thickness(0.09F));
        nextBombardment = npc.level().getGameTime() + 80;
    }

    @Override
    public void onDetach(GdynNpc npc) {
        finishRush(npc);
        var follow = npc.getAttribute(Attributes.FOLLOW_RANGE);
        if (follow != null) {
            follow.removeModifier(SIGHT);
        }
        var maze = skill(BlastMaze.class);
        if (maze != null) {
            maze.clear();
        }
        if (bar != null) {
            bar.removeAllPlayers();
        }
        var mount = npc.attachments().find(SCRIPT_ID);
        if (mount == null || !mount.on) {
            var hp = npc.getAttribute(Attributes.MAX_HEALTH);
            if (hp != null) {
                hp.removeModifier(HEALTH);
                npc.setHealth(Math.min(npc.getHealth(), npc.getMaxHealth()));
            }
        }
    }

    @Before("hurt")
    public void bossResistances(GdynNpc npc, Args args) {
        DamageSource source = args.get(0);
        float damage = args.get(1);
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            args.set(1, damage * 0.14F);
        } else if (source.is(DamageTypeTags.IS_FALL)) {
            args.set(1, damage * 0.10F);
        }
    }

    @Before("knockback")
    public void lockRush(GdynNpc npc, Args args) {
        if (RUSHING.contains(npc)) {
            args.cancel(null);
        }
    }

    @After("tick")
    public void updateBar(GdynNpc npc, Args args) {
        if (bar == null || !(npc.level() instanceof ServerLevel level) || !npc.isAlive()) {
            return;
        }
        bar.setProgress(npc.getHealth() / npc.getMaxHealth());
        if (npc.activity() == NpcActivity.ATTACKING && level.getGameTime() >= nextBombardment) {
            nextBombardment = level.getGameTime() + 100;
            bombard(level, npc);
        }
        if (npc.tickCount % 20 == 0) {
            for (ServerPlayer player : Set.copyOf(bar.getPlayers())) {
                if (player.isRemoved() || player.level() != level || player.distanceToSqr(npc) > 48 * 48) {
                    bar.removePlayer(player);
                }
            }
            for (ServerPlayer player : level.players()) {
                if (player.distanceToSqr(npc) <= 48 * 48) {
                    bar.addPlayer(player);
                }
            }
        }
    }

    @Before("die")
    public void finalExplosion(GdynNpc npc, Args args) {
        if (detonated || !(npc.level() instanceof ServerLevel level)) {
            return;
        }
        detonated = true;
        if (bar != null) {
            bar.removeAllPlayers();
        }
        Vec3 at = npc.position();
        Fx.at(level, at.add(0, 0.12, 0), DOOM, ORANGE);
        level.sendParticles(ParticleTypes.LAVA, at.x, at.y + 0.4, at.z, 80, 0.8, 1.0, 0.8, 0.4);
        npc.playSound(SoundEvents.TNT_PRIMED, 2.5F, 0.55F);
        Gdyn.later(level, 12, () -> {
            blast(level, npc, at.add(0, 0.55, 0), 14, true);
            for (int i = 0; i < 10; i++) {
                double angle = i * Math.PI / 5;
                Vec3 bloom = at.add(Math.cos(angle) * 5, 0.42, Math.sin(angle) * 5);
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, bloom.x, bloom.y, bloom.z, 1, 0, 0, 0, 0);
            }
        });
    }

    @Around("tree:lordera:combat/utility")
    public Node addExplosions(GdynNpc npc, Orig<Node> orig) {
        Node original = orig.call();
        var selector = UtilitySelector.as(original, LivingEntity.class);
        if (selector == null) {
            return original;
        }
        return selector
                .withTask(8, (actor, enemy) -> {
                    var eat = skill(EatTnt.class);
                    return eat != null && eat.isReady() && needsTnt(actor) && hasTnt(actor)
                            ? Effects.task(actor, "ExplosionGod.EatTnt", SkillTarget.none(actor.position()), true) : null;
                })
                .withTask(6.5, (actor, enemy) -> ready(actor, enemy, skill(FuseRush.class), "FuseRush", 3, RUSH_RANGE, TargetType.UNIT))
                .withTask(6.2, (actor, enemy) -> ready(actor, enemy, skill(FlameWheel.class), "FlameWheel", 0, WHEEL_RADIUS, TargetType.NONE))
                .withTask(6, (actor, enemy) -> ready(actor, enemy, skill(SpinBurst.class), "SpinBurst", 0, 9, TargetType.NONE))
                .withTask(5.6, (actor, enemy) -> ready(actor, enemy, skill(ThreeHops.class), "ThreeHops", 5, HOP_RANGE, TargetType.POINT))
                .withTask(5.45, (actor, enemy) -> ready(actor, enemy, skill(Skychain.class), "Skychain", 2.5, LIFT_RANGE, TargetType.UNIT))
                .withTask(5.25, (actor, enemy) -> ready(actor, enemy, skill(ChainLine.class), "ChainLine", 7, LINE_RANGE, TargetType.POINT))
                .withTask(5.0, this::mazeTask)
                .withTask(4.8, (actor, enemy) -> ready(actor, enemy, skill(StickyVolley.class), "StickyVolley", 1.5, STICKY_RANGE, TargetType.NONE));
    }

    private NpcTask mazeTask(GdynNpc npc, LivingEntity enemy) {
        var maze = skill(BlastMaze.class);
        if (maze == null || !maze.isReady() || !npc.hasLineOfSight(enemy) || npc.distanceToSqr(enemy) > 15 * 15) {
            return null;
        }
        Vec3 center = enemy.position().add(horizontal(npc, enemy.position()).scale(1.8));
        Vec3 along = horizontal(npc, enemy.position()).yRot(npc.getRandom().nextBoolean() ? 1.57F : 0.65F).scale(3.2);
        Vec3 from = center.subtract(along);
        Vec3 to = center.add(along);
        var args = new SelectedArgs(Map.of("from", List.of(from), "to", List.of(to)));
        return Effects.task(npc, "ExplosionGod.BlastMaze",
                new SkillTarget(TargetType.POINT, from, null, null, null).withArgs(args), true);
    }

    private static NpcTask ready(GdynNpc npc, LivingEntity enemy, Skill<GdynNpc> skill, String key,
                                 double min, double max, TargetType type) {
        double d2 = npc.distanceToSqr(enemy);
        if (skill == null || !skill.isReady() || d2 < min * min || d2 > max * max || !npc.hasLineOfSight(enemy)
                || skill instanceof ThreeHops && !npc.onGround()) {
            return null;
        }
        SkillTarget target = type == TargetType.NONE ? SkillTarget.none(npc.position())
                : new SkillTarget(type, enemy.position(), enemy, null, null);
        return Effects.task(npc, "ExplosionGod." + key, target, true);
    }

    @Effect(target = TargetType.UNIT, range = RUSH_RANGE, walkTo = false, cooldown = 135,
            tags = "attack", color = ORANGE, castFx = "")
    public static final class FuseRush extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits("enemy").alive()); }
        @Override public NpcTask task(SkillTarget target) { return new Rush(target.entity()); }
    }

    @Effect(cooldown = 220, tags = "attack", color = GOLD, castFx = "")
    public static final class SpinBurst extends Skill<GdynNpc> {
        @Override public NpcTask task(SkillTarget target) { return new Spin(); }
    }

    @Effect(cooldown = 155, tags = "attack", color = ORANGE, body = "lordera:hands", castFx = "")
    public static final class StickyVolley extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(!enemies(npc, STICKY_RANGE).isEmpty(), "fail.gdynworld.explosion_god.no_targets"));
        }

        @Override public NpcTask task(SkillTarget target) { return new Volley(); }
    }

    @Effect(target = TargetType.POINT, range = HOP_RANGE, walkTo = false, cooldown = 205,
            tags = "attack", color = GOLD, castFx = "")
    public static final class ThreeHops extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(npc.onGround(), "fail.gdynworld.explosion_god.need_ground")).point("at");
        }

        @Override public NpcTask task(SkillTarget target) { return new Hops(target.currentPos()); }
    }

    @Effect(target = TargetType.POINT, range = LINE_RANGE, walkTo = false, cooldown = 160,
            tags = "attack", body = "lordera:hands", color = ORANGE, castFx = "")
    public static final class ChainLine extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().point("at"); }
        @Override public NpcTask task(SkillTarget target) { return new Line(target.currentPos()); }
    }

    @Effect(cooldown = 190, tags = "attack", color = ORANGE, body = "lordera:hands", castFx = "")
    public static final class FlameWheel extends Skill<GdynNpc> {
        @Override public NpcTask task(SkillTarget target) { return new Wheel(); }
    }

    @Effect(target = TargetType.UNIT, range = LIFT_RANGE, walkTo = false, cooldown = 140,
            tags = "attack", color = GOLD, body = "lordera:hands", castFx = "")
    public static final class Skychain extends Skill<GdynNpc> {
        @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits("enemy").alive()); }
        @Override public NpcTask task(SkillTarget target) { return new LiftCast(target.entity()); }
    }

    @Effect(target = TargetType.POINT, range = WALL_RANGE, walkTo = false, cooldown = 70,
            tags = "attack", color = ORANGE, body = "lordera:hands", castFx = "")
    public static final class BlastMaze extends Skill<GdynNpc> {
        private final ArrayDeque<MazeField> mazes = new ArrayDeque<>();

        @Override public SelectionSpec selection() { return SelectionSpec.root().points("from", "to"); }

        @Override
        public NpcTask task(SkillTarget target) {
            return new WallCast(this, target.args().point("from"), target.args().point("to"));
        }

        private void place(ServerLevel level, GdynNpc npc, Vec3 from, Vec3 to) {
            mazes.removeIf(maze -> !maze.active);
            if (mazes.size() >= 3) {
                mazes.removeFirst().active = false;
            }
            var maze = new MazeField(from, to, npc.getRandom());
            mazes.addLast(maze);
            maze.update(level, npc, 0);
        }

        private void clear() {
            mazes.forEach(maze -> maze.active = false);
            mazes.clear();
        }
    }

    @Effect(auto = true, urgency = Urgency.HIGH, cooldown = 1200, costs = @Cost(item = "minecraft:tnt", amount = 1),
            tags = "heal", color = GOLD, body = "lordera:hands", castFx = "")
    public static final class EatTnt extends Skill<GdynNpc> {
        @Override
        public SelectionSpec selection() {
            return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                    Usable.when(npc.getHealth() < npc.getMaxHealth(), "fail.gdynworld.explosion_god.full_health"));
        }
        @Override public double utility(GdynNpc npc) { return needsTnt(npc) ? 8 : 0; }
        @Override public NpcTask task(SkillTarget target) { return new EatingTnt(); }
    }

    private abstract static class Action implements NpcTask {
        protected int animation;
        protected boolean done;
        private boolean continuous;
        protected final void play(GdynNpc npc, ResourceLocation id, int duration) {
            if (animation != 0) {
                NpcAnimation.stop(npc, animation);
            }
            animation = NpcAnimation.play(npc, id, duration);
            continuous = duration <= 0;
        }
        @Override public void stop(GdynNpc npc) {
            if (animation != 0 && (!done || continuous)) {
                NpcAnimation.stop(npc, animation);
            }
        }
        @Override public boolean succeeded() { return done; }
        @Override public long body() { return BOTH; }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
    }

    private static final class EatingTnt extends Action {
        private static final ItemParticleOption CRUMBS = new ItemParticleOption(ParticleTypes.ITEM, Items.TNT.getDefaultInstance());
        private int ticks;
        private Display.ItemDisplay snack;

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !hasTnt(npc)) {
                return;
            }
            play(npc, EAT_TNT, 28);
            var item = new Display.ItemDisplay(EntityType.ITEM_DISPLAY, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override public void tick() {
                    super.tick();
                    if (tickCount > 32 || !alive(level, npc)) {
                        discard();
                    }
                }
            };
            var tag = new CompoundTag();
            tag.putInt("teleport_duration", 1);
            tag.putString("item_display", "ground");
            item.load(tag);
            item.getSlot(0).set(Items.TNT.getDefaultInstance());
            Vec3 p = mouth(npc);
            item.setPos(p.x, p.y, p.z);
            if (level.addFreshEntity(item)) {
                snack = item;
            }
        }

        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (animation == 0 || !hasTnt(npc) || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            Vec3 p = mouth(npc);
            if (snack != null) {
                snack.setPos(p.x, p.y, p.z);
            }
            if (++ticks % 5 == 0) {
                npc.playSound(SoundEvents.GENERIC_EAT, 0.9F, 0.72F);
                level.sendParticles(CRUMBS, p.x, p.y, p.z, 13, 0.14, 0.15, 0.14, 0.1);
                sparks(level, p, 9);
            }
            if (ticks < 26) {
                return false;
            }
            npc.heal(70);
            npc.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 300, 1));
            npc.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 300, 0));
            npc.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 300, 0));
            Fx.at(level, npc.position().add(0, 0.12, 0), FLASH, GOLD);
            level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 38, 0.37, 0.35, 0.37, 0.16);
            npc.playSound(SoundEvents.PLAYER_BURP, 1.1F, 0.56F);
            done = true;
            return true;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (snack != null) {
                snack.discard();
            }
            super.stop(npc);
        }

        private static Vec3 mouth(GdynNpc npc) {
            return npc.getEyePosition().add(npc.getLookAngle().scale(0.55)).add(0, -0.28, 0);
        }
    }

    private static final class Wheel extends Action {
        private final Map<UUID, Integer> nextHit = new HashMap<>();
        private int ticks;
        @Override public void start(GdynNpc npc) { play(npc, SPIN, 0); }
        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || ++ticks > 54) {
                return true;
            }
            Vec3 center = npc.position().add(0, 0.44, 0);
            if (ticks <= 6) {
                sparks(level, center, 25);
                return false;
            }
            done = true;
            double angle = (ticks - 6) * 0.23;
            Vec3 along = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            Vec3 side = new Vec3(-along.z, 0, along.x);
            if (ticks % 2 == 0) {
                drawWheel(level, center, along, side);
            }
            for (LivingEntity victim : level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(center, center).inflate(WHEEL_RADIUS + 0.6, 1.45, WHEEL_RADIUS + 0.6),
                    enemy -> Fight.isEnemy(npc, enemy))) {
                if (nextHit.getOrDefault(victim.getUUID(), 0) > ticks) {
                    continue;
                }
                Vec3 offset = victim.position().subtract(center);
                double u = Math.abs(offset.dot(along));
                double v = Math.abs(offset.dot(side));
                double width = 0.32 + victim.getBbWidth() * 0.5;
                if (u <= WHEEL_RADIUS && v <= width || v <= WHEEL_RADIUS && u <= width) {
                    nextHit.put(victim.getUUID(), ticks + 10);
                    smallBlast(level, npc, victim.position().add(0, 0.32, 0), 1.2F);
                }
            }
            return false;
        }
    }

    private static void drawWheel(ServerLevel level, Vec3 center, Vec3 along, Vec3 side) {
        for (int i = -9; i <= 9; i++) {
            double length = i * WHEEL_RADIUS / 9;
            red(level, center.add(along.scale(length)), 2);
            if (i != 0) {
                red(level, center.add(side.scale(length)), 2);
            }
        }
    }

    private static final class LiftCast extends Action {
        private final LivingEntity enemy;
        private int ticks;
        LiftCast(LivingEntity enemy) { this.enemy = enemy; }
        @Override public void start(GdynNpc npc) { play(npc, THROW, 13); }
        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || enemy == null || !Fight.isEnemy(npc, enemy)) {
                return true;
            }
            npc.getLookControl().setLookAt(enemy, 47, 47);
            if (++ticks < 7) {
                return false;
            }
            if (enemy.level() == level && npc.distanceToSqr(enemy) <= LIFT_RANGE * LIFT_RANGE && npc.hasLineOfSight(enemy)) {
                liftBurst(level, npc, enemy, 7);
                done = true;
            }
            return true;
        }
    }

    private static void liftBurst(ServerLevel level, GdynNpc npc, LivingEntity enemy, int remaining) {
        if (!alive(level, npc) || enemy.level() != level || !Fight.isEnemy(npc, enemy) || enemy.isRemoved()) {
            return;
        }
        Vec3 p = enemy.position();
        smallBlast(level, npc, p.add(0, -0.15, 0), 0.72F);
        if (!enemy.isAlive()) {
            return;
        }
        if (enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
            Vec3 v = enemy.getDeltaMovement();
            enemy.setDeltaMovement(v.x * 0.40, Math.max(v.y, 0.72), v.z * 0.40);
            enemy.hasImpulse = true;
            enemy.hurtMarked = true;
        }
        red(level, p.add(0, 0.22, 0), 15);
        if (remaining > 1) {
            Gdyn.later(level, 5, () -> liftBurst(level, npc, enemy, remaining - 1));
        }
    }

    private static final class WallCast extends Action {
        private final BlastMaze skill;
        private final Vec3 from;
        private final Vec3 to;
        private int ticks;

        WallCast(BlastMaze skill, Vec3 from, Vec3 to) {
            this.skill = skill;
            this.from = from;
            this.to = to;
        }

        @Override public void start(GdynNpc npc) { play(npc, THROW, 13); }
        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (++ticks < 8) {
                return false;
            }
            if (npc.level() instanceof ServerLevel level && from != null && to != null
                    && npc.distanceToSqr(from) <= WALL_RANGE * WALL_RANGE && npc.distanceToSqr(to) <= WALL_RANGE * WALL_RANGE) {
                Vec3 horizontal = to.subtract(from).multiply(1, 0, 1);
                if (horizontal.lengthSqr() >= 1) {
                    skill.place(level, npc, from, to);
                    npc.playSound(SoundEvents.TNT_PRIMED, 1.15F, 0.69F);
                    done = true;
                }
            }
            return true;
        }
    }

    private static final class BlastWall {
        private final Vec3 from;
        private final Vec3 to;
        private final Vec3 tangent;
        private final Vec3 normal;
        private final double length;

        BlastWall(Vec3 from, Vec3 to) {
            this.from = from;
            this.to = to;
            Vec3 line = to.subtract(from);
            length = line.length();
            tangent = line.scale(1 / length);
            normal = new Vec3(-tangent.z, 0, tangent.x);
        }

        void draw(ServerLevel level) {
            for (int i = 0; i <= 3; i++) {
                Vec3 point = from.lerp(to, i / 3.0);
                goldEdge(level, point.add(0, 0.16, 0));
                red(level, point.add(0, 1.0 + (i % 2) * 0.36, 0), 3);
                goldEdge(level, point.add(0, 2.22, 0));
            }
            for (Vec3 end : List.of(from, to)) {
                goldEdge(level, end.add(0, 0.76, 0));
                goldEdge(level, end.add(0, 1.52, 0));
            }
        }

        boolean touches(LivingEntity enemy) {
            Vec3 delta = enemy.position().subtract(from);
            double along = delta.dot(tangent);
            double margin = enemy.getBbWidth() * 0.5 + 0.13;
            return along >= -margin && along <= length + margin && Math.abs(delta.dot(normal)) <= margin;
        }

        void repel(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
            double signed = enemy.position().subtract(from).dot(normal);
            double direction = Math.abs(signed) < 0.001 ? -enemy.getDeltaMovement().dot(normal) : signed;
            smallBlast(level, npc, enemy.position().add(0, 0.44, 0), 1.35F);
            if (enemy.isAlive() && enemy.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) < 1) {
                enemy.setDeltaMovement(normal.scale(Math.copySign(1.95, direction)).add(0, 0.64, 0));
                enemy.hasImpulse = true;
                enemy.hurtMarked = true;
            }
        }
    }

    private static final class MazeField {
        private static final int[] DX = {1, 0, -1, 0};
        private static final int[] DZ = {0, 1, 0, -1};
        private final List<BlastWall> walls = new ArrayList<>(MAZE_SIZE * (MAZE_SIZE + 2) - 1);
        private final BlastWall[][][] wallsByCell = new BlastWall[MAZE_SIZE][MAZE_SIZE][4];
        private final Map<UUID, Integer> nextHit = new HashMap<>();
        private final AABB bounds;
        private final Vec3 origin;
        private final Vec3 axis;
        private final Vec3 cross;
        private final double cellSize;
        private boolean active = true;

        MazeField(Vec3 from, Vec3 to, net.minecraft.util.RandomSource random) {
            Vec3 direction = to.subtract(from).multiply(1, 0, 1);
            double size = Math.clamp(direction.length(), 7.2, 10) * 3;
            cellSize = size / MAZE_SIZE;
            axis = direction.normalize();
            cross = new Vec3(-axis.z, 0, axis.x);
            Vec3 center = from.lerp(to, 0.5);
            origin = center.subtract(axis.add(cross).scale(size / 2.0));
            bounds = new AABB(center, center).inflate(size / Math.sqrt(2) + 1.0, 0, size / Math.sqrt(2) + 1.0)
                    .expandTowards(0, 2.5, 0).expandTowards(0, -0.25, 0);

            // 每条内部网格边只考虑一次，按剩余数量抽样，不建立通路图。
            int remainingEdges = 2 * MAZE_SIZE * (MAZE_SIZE - 1);
            int remainingWalls = (MAZE_SIZE - 1) * (MAZE_SIZE - 1);
            Vec3 edgeX = axis.scale(cellSize);
            Vec3 edgeZ = cross.scale(cellSize);
            for (int x = 0; x < MAZE_SIZE; x++) {
                for (int z = 0; z < MAZE_SIZE; z++) {
                    Vec3 corner = origin.add(edgeX.scale(x)).add(edgeZ.scale(z));
                    if (x == 0) {
                        addWall(x, z, 2, corner, corner.add(edgeZ));
                    }
                    if (z == 0 && x != 0) {
                        addWall(x, z, 3, corner, corner.add(edgeX));
                    }
                    if (x == MAZE_SIZE - 1) {
                        addWall(x, z, 0, corner.add(edgeX), corner.add(edgeX).add(edgeZ));
                    } else if (random.nextInt(remainingEdges--) < remainingWalls) {
                        addWall(x, z, 0, corner.add(edgeX), corner.add(edgeX).add(edgeZ));
                        remainingWalls--;
                    }
                    if (z == MAZE_SIZE - 1) {
                        if (x != MAZE_SIZE - 1) {
                            addWall(x, z, 1, corner.add(edgeZ), corner.add(edgeX).add(edgeZ));
                        }
                    } else if (random.nextInt(remainingEdges--) < remainingWalls) {
                        addWall(x, z, 1, corner.add(edgeZ), corner.add(edgeX).add(edgeZ));
                        remainingWalls--;
                    }
                }
            }
        }

        private void addWall(int x, int z, int dir, Vec3 from, Vec3 to) {
            var wall = new BlastWall(from, to);
            walls.add(wall);
            wallsByCell[x][z][dir] = wall;
            int nx = x + DX[dir];
            int nz = z + DZ[dir];
            if (nx >= 0 && nz >= 0 && nx < MAZE_SIZE && nz < MAZE_SIZE) {
                wallsByCell[nx][nz][(dir + 2) % 4] = wall;
            }
        }

        private BlastWall contact(LivingEntity enemy) {
            Vec3 delta = enemy.position().subtract(origin);
            double x = delta.dot(axis);
            double z = delta.dot(cross);
            double margin = enemy.getBbWidth() * 0.5 + 0.13;
            for (int cx = cellAt(x - margin); cx <= cellAt(x + margin); cx++) {
                for (int cz = cellAt(z - margin); cz <= cellAt(z + margin); cz++) {
                    for (BlastWall wall : wallsByCell[cx][cz]) {
                        if (wall != null && wall.touches(enemy)) {
                            return wall;
                        }
                    }
                }
            }
            return null;
        }

        private int cellAt(double offset) {
            return Math.clamp((int) Math.floor(offset / cellSize), 0, MAZE_SIZE - 1);
        }

        void update(ServerLevel level, GdynNpc npc, int age) {
            if (!active || !alive(level, npc) || age >= 210) {
                active = false;
                return;
            }
            for (int i = age % 18; i < walls.size(); i += 18) {
                walls.get(i).draw(level);
            }
            for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class, bounds,
                    e -> Fight.isEnemy(npc, e) && nextHit.getOrDefault(e.getUUID(), 0) <= age)) {
                BlastWall wall = contact(enemy);
                if (wall != null) {
                    nextHit.put(enemy.getUUID(), age + 20);
                    wall.repel(level, npc, enemy);
                }
            }
            Gdyn.later(level, 1, () -> update(level, npc, age + 1));
        }
    }

    private static final class Rush extends Action {
        private final LivingEntity enemy;
        private int ticks;
        private int recoil;
        private Vec3 direction;

        Rush(LivingEntity enemy) {
            this.enemy = enemy;
        }

        @Override
        public void start(GdynNpc npc) {
            if (enemy != null && Fight.isEnemy(npc, enemy)) {
                npc.getNavigation().stop();
                direction = horizontal(npc, enemy.position());
                play(npc, WINDUP, 10);
                npc.setRemainingFireTicks(Math.max(npc.getRemainingFireTicks(), 30));
                npc.playSound(SoundEvents.TNT_PRIMED, 1.3F, 0.74F);
            }
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (direction == null || !(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            Vec3 p = npc.position();
            if (done) {
                npc.fallDistance = 0;
                if (++recoil < 7 && !npc.horizontalCollision) {
                    Vec3 v = npc.getDeltaMovement();
                    velocity(npc, direction.scale(-1.45 + recoil * 0.07).add(0, v.y, 0));
                }
                sparks(level, p.add(0, 0.7, 0), 18);
                return recoil >= 18 || recoil >= 6 && npc.onGround();
            }
            fireTrail(level, npc, 18);
            if (++ticks < 7) {
                return false;
            }
            if (ticks == 7) {
                play(npc, CHARGE, 0);
                beginRush(npc);
            }
            if (enemy.isAlive() && enemy.level() == level) {
                direction = horizontal(npc, enemy.position());
                npc.getLookControl().setLookAt(enemy, 50, 50);
            }
            if (ticks >= 23 || ticks > 7 && npc.horizontalCollision || npc.distanceToSqr(enemy) < 2.4 * 2.4) {
                finishRush(npc);
                blast(level, npc, p.add(0, 0.6, 0), 4.7F, false);
                velocity(npc, direction.scale(-1.95).add(0, 0.92, 0));
                play(npc, FALL, 0);
                done = true;
                return false;
            }
            velocity(npc, direction.scale(1.67).add(0, npc.onGround() ? 0.18 : npc.getDeltaMovement().y, 0));
            return false;
        }

        @Override
        public void stop(GdynNpc npc) {
            finishRush(npc);
            super.stop(npc);
        }
    }

    private static final class Spin extends Action {
        private int ticks;
        private float yaw;

        @Override
        public void start(GdynNpc npc) {
            yaw = npc.getYRot();
            npc.getNavigation().stop();
            play(npc, SPIN, 0);
            npc.playSound(SoundEvents.BREEZE_INHALE, 1.4F, 0.62F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level)) {
                return true;
            }
            if (++ticks > 48) {
                return true;
            }
            yaw = (yaw + Math.min(146, 8 + ticks * ticks * 0.067F)) % 360;
            npc.setYRot(yaw);
            npc.setYBodyRot(yaw);
            npc.setYHeadRot(yaw);
            Vec3 front = Vec3.directionFromRotation(0, yaw);
            Vec3 p = npc.position();
            if (ticks >= 30) {
                npc.fallDistance = 0;
                velocity(npc, front.scale(0.08).add(0, Math.min(0.74, 0.18 + (ticks - 30) * 0.035), 0));
            }
            if (ticks >= 8 && (ticks - 8) % 4 == 0) {
                Vec3 muzzle = p.add(front.scale(0.85)).add(0, 1.25, 0);
                throwBomb(level, npc, muzzle, front.scale(0.82 + ticks * 0.012).add(0, 0.35, 0), false);
                npc.playSound(SoundEvents.TNT_PRIMED, 0.75F, 0.95F + ticks * 0.015F);
                done = true;
            }
            fireTrail(level, npc, ticks >= 30 ? 40 : 24);
            if (ticks % 2 == 0) {
                for (int i = 0; i < 4; i++) {
                    Vec3 branch = front.yRot(i * (float) Math.PI / 2).scale(1.0 + ticks * 0.045);
                    sparks(level, p.add(branch).add(0, 0.6 + i * 0.26, 0), 10);
                }
            }
            return false;
        }
    }

    private static final class Volley extends Action {
        private int ticks;
        @Override public void start(GdynNpc npc) { play(npc, THROW, 13); }
        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (++ticks < 7) {
                return false;
            }
            if (npc.level() instanceof ServerLevel level) {
                Vec3 eyes = npc.getEyePosition();
                var targets = enemies(npc, STICKY_RANGE).stream().sorted(Comparator.comparingDouble(npc::distanceToSqr)).limit(6).toList();
                for (LivingEntity enemy : targets) {
                    Vec3 aim = enemy.getEyePosition().subtract(eyes);
                    Vec3 heading = aim.add(0, aim.horizontalDistance() * 0.055, 0).normalize();
                    done |= throwBomb(level, npc, eyes.add(heading.scale(0.65)), heading.scale(1.28), true);
                    sparks(level, eyes.add(heading.scale(0.8)), 13);
                }
                if (done) {
                    npc.playSound(SoundEvents.TRIDENT_THROW.value(), 1.35F, 0.73F);
                }
            }
            return true;
        }
    }

    private static final class Hops extends Action {
        private final Vec3 at;
        private Vec3 direction;
        private double takeoff;
        private int steps;
        private int airTicks;
        private int pause = 1;
        private boolean wasAirborne;

        Hops(Vec3 at) { this.at = at; }

        @Override
        public void start(GdynNpc npc) {
            npc.getNavigation().stop();
            direction = horizontal(npc, at);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || npc.isInWater() || npc.isInLava()) {
                return true;
            }
            if (pause > 0) {
                if (--pause > 0) {
                    return false;
                }
                if (!npc.onGround() || !level.noCollision(npc, npc.getBoundingBox().expandTowards(0, 0.8, 0))) {
                    return true;
                }
                takeoff = npc.getY();
                airTicks = 0;
                wasAirborne = false;
                play(npc, FALL, 0);
                velocity(npc, direction.scale(0.46).add(0, 1.06, 0));
                fireTrail(level, npc, 34);
                npc.playSound(SoundEvents.BREEZE_JUMP, 1.45F, 0.72F);
                return false;
            }
            if (++airTicks >= 50) {
                return true;
            }
            wasAirborne |= npc.getY() - takeoff > 0.48;
            if (npc.onGround()) {
                if (!wasAirborne) {
                    return true;
                }
                blast(level, npc, npc.position().add(0, 0.35, 0), 3.6F + steps * 0.35F, false);
                velocity(npc, Vec3.ZERO);
                play(npc, IMPACT, 8);
                steps++;
                done = true;
                pause = 6;
                return steps == 3;
            }
            npc.fallDistance = 0;
            double vy = npc.getDeltaMovement().y;
            velocity(npc, direction.scale(npc.horizontalCollision ? 0 : 0.43).add(0, vy, 0));
            fireTrail(level, npc, 23);
            return false;
        }
    }

    private static final class Line extends Action {
        private final Vec3 end;
        private int ticks;
        Line(Vec3 end) { this.end = end; }
        @Override public void start(GdynNpc npc) { play(npc, THROW, 13); }
        @Override public long body() { return BodyParts.HANDS.bit(); }

        @Override
        public boolean tick(GdynNpc npc) {
            if (++ticks < 7) {
                npc.getLookControl().setLookAt(end.x, end.y, end.z, 48, 48);
                return false;
            }
            if (npc.level() instanceof ServerLevel level) {
                Vec3 start = npc.position().add(0, 0.28, 0);
                Vec3 last = end.add(0, 0.28, 0);
                for (int i = 1; i <= 8; i++) {
                    Vec3 warning = start.lerp(last, i / 8.0);
                    sparks(level, warning, 15);
                }
                Gdyn.later(level, 3, () -> detonateLine(level, npc, start, last, 1));
                done = true;
            }
            return true;
        }
    }

    private static void detonateLine(ServerLevel level, GdynNpc npc, Vec3 start, Vec3 end, int step) {
        Vec3 p = start.lerp(end, step / 8.0);
        blast(level, npc, p, step == 8 ? 4.4F : 3, false);
        if (step < 8) {
            Gdyn.later(level, 3, () -> detonateLine(level, npc, start, end, step + 1));
        }
    }

    private static void bombard(ServerLevel level, GdynNpc npc) {
        var targets = enemies(npc, 25).stream().sorted(Comparator.comparingDouble(npc::distanceToSqr)).limit(3).toList();
        if (targets.isEmpty()) {
            return;
        }
        for (int i = 0; i < 3; i++) {
            LivingEntity enemy = targets.get(i % targets.size());
            Vec3 p = enemy.position();
            if (i >= targets.size()) {
                double angle = npc.getRandom().nextDouble() * Math.PI * 2;
                p = p.add(Math.cos(angle) * 2.5, 0, Math.sin(angle) * 2.5);
            }
            Vec3 marker = p.add(0, 0.10, 0);
            Fx.at(level, marker, WARNING, 0xFFFF1C29);
            warningRing(level, marker);
            Gdyn.later(level, 10, () -> {
                if (alive(level, npc)) {
                    warningRing(level, marker);
                }
            });
            Gdyn.later(level, 22, () -> {
                Vec3 origin = marker.add(0, 12, 0);
                if (alive(level, npc) && level.hasChunkAt(BlockPos.containing(origin))) {
                    warningRing(level, marker);
                    throwBomb(level, npc, origin, new Vec3(0, -1.4, 0), false);
                }
            });
        }
        npc.playSound(SoundEvents.TNT_PRIMED, 1.35F, 0.47F);
    }

    private static void warningRing(ServerLevel level, Vec3 center) {
        for (int i = 0; i < 16; i++) {
            double angle = i * Math.PI / 8;
            red(level, center.add(Math.cos(angle) * 2.35, 0, Math.sin(angle) * 2.35), 3);
        }
    }

    private static boolean throwBomb(ServerLevel level, GdynNpc npc, Vec3 origin, Vec3 velocity, boolean sticky) {
        return new Bomb(sticky).launch(level, npc, origin, velocity, Items.TNT.getDefaultInstance(), sticky ? 1.32F : 1.08F) != null;
    }

    private static final class Bomb extends CustomProj {
        private final boolean sticky;
        Bomb(boolean sticky) { this.sticky = sticky; }

        @Override
        public void onTick(ServerLevel level, ThrowableItemProjectile projectile) {
            if (projectile.tickCount >= 42) {
                blast(level, projectile.getOwner() instanceof GdynNpc npc ? npc : null, projectile.position(), 2.5F, false);
                projectile.discard();
            } else if (projectile.tickCount % 3 == 0) {
                Vec3 p = projectile.position();
                sparks(level, p, 6);
                level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 6, 0.1, 0.1, 0.1, 0.04);
            }
        }

        @Override
        public void onHit(ServerLevel level, ThrowableItemProjectile projectile, HitResult hit) {
            GdynNpc npc = projectile.getOwner() instanceof GdynNpc owner ? owner : null;
            if (sticky && npc != null && hit instanceof EntityHitResult contact
                    && contact.getEntity() instanceof LivingEntity enemy && Fight.isEnemy(npc, enemy)) {
                attachBomb(level, npc, enemy);
            } else {
                blast(level, npc, hit.getLocation(), sticky ? 2.7F : 3.2F, false);
            }
            projectile.discard();
        }
    }

    private static void attachBomb(ServerLevel level, GdynNpc npc, LivingEntity enemy) {
        var headBomb = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, level) {
            @Override
            public void tick() {
                super.tick();
                if (!enemy.isAlive() || enemy.isRemoved() || enemy.level() != level || tickCount >= 26) {
                    blast(level, npc, position().add(0.5, 0.5, 0.5), 4.2F, false);
                    discard();
                    return;
                }
                placeOnHead(this, enemy);
                if (tickCount % 3 == 0) {
                    Vec3 p = position().add(0.5, 0.9, 0.5);
                    level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 6, 0.11, 0.16, 0.11, 0.07);
                    sparks(level, p, 9);
                }
            }
            @Override public boolean shouldBeSaved() { return false; }
        };
        var data = new CompoundTag();
        var state = new CompoundTag();
        state.putString("Name", "minecraft:tnt");
        data.put("block_state", state);
        data.putInt("teleport_duration", 1);
        data.putFloat("width", 1.6F);
        data.putFloat("height", 2);
        headBomb.load(data);
        placeOnHead(headBomb, enemy);
        if (level.addFreshEntity(headBomb)) {
            enemy.playSound(SoundEvents.TNT_PRIMED, 1.2F, 1.15F);
        }
    }

    private static void placeOnHead(Display.BlockDisplay display, LivingEntity enemy) {
        display.setPos(enemy.getX() - 0.5, enemy.getBoundingBox().maxY + 0.08, enemy.getZ() - 0.5);
    }

    private static void blast(ServerLevel level, GdynNpc owner, Vec3 p, float power, boolean finalBlast) {
        if (!level.hasChunkAt(BlockPos.containing(p))) {
            return;
        }
        float effective = finalBlast ? power : power * 1.33F;
        level.explode(owner, p.x, p.y, p.z, effective,
                finalBlast ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
        Fx.at(level, p, finalBlast ? DOOM : FLASH, finalBlast ? GOLD : ORANGE);
        int density = finalBlast ? 160 : 34 + (int) (power * 7);
        double spread = power * 0.38;
        level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, density, spread, spread * 0.6, spread, 0.23);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, p.x, p.y, p.z, density / 2, spread, 0.38, spread, 0.13);
        level.sendParticles(ParticleTypes.FIREWORK, p.x, p.y, p.z, density / 2, spread * 0.7, 0.46, spread * 0.7, 0.24);
        level.sendParticles(ParticleTypes.LAVA, p.x, p.y, p.z, density / 3, spread, 0.31, spread, 0.16);
    }

    private static void smallBlast(ServerLevel level, GdynNpc owner, Vec3 p, float power) {
        level.explode(owner, p.x, p.y, p.z, power, Level.ExplosionInteraction.NONE);
        level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 13, 0.25, 0.34, 0.25, 0.12);
        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, 10, 0.21, 0.23, 0.21, 0.07);
    }

    private static boolean alive(ServerLevel level, GdynNpc npc) {
        return npc.level() == level && npc.isAlive() && !npc.isRemoved();
    }

    private static boolean needsTnt(GdynNpc npc) {
        return npc.getHealth() <= npc.getMaxHealth() * 0.65F;
    }

    private static boolean hasTnt(GdynNpc npc) {
        return Gdyn.Items.count(npc.backpack(), Items.TNT) > 0;
    }

    private static void red(ServerLevel level, Vec3 p, int count) {
        level.sendParticles(RED_DUST, p.x, p.y, p.z, count, 0.065, 0.065, 0.065, 0);
    }

    private static void goldEdge(ServerLevel level, Vec3 p) {
        level.sendParticles(GOLD_EDGE, p.x, p.y, p.z, 2, 0.035, 0.035, 0.035, 0);
    }

    private static KeyframeAnim pose(int duration, boolean loop, float right, float left, float rightRoll, float leftRoll) {
        return KeyframeAnim.of(duration, loop, 33)
                .rotation("body", 0, 8, -8, 0).rotation("body", duration / 2, -15, 11, 0).rotation("body", duration, 8, -8, 0)
                .rotation("right_arm", 0, right * 0.65F, 0, rightRoll)
                .rotation("right_arm", duration / 2, right, -18, rightRoll)
                .rotation("right_arm", duration, loop ? right * 0.65F : 0, 0, loop ? rightRoll : 0)
                .rotation("left_arm", 0, left * 0.65F, 0, leftRoll)
                .rotation("left_arm", duration / 2, left, 18, leftRoll)
                .rotation("left_arm", duration, loop ? left * 0.65F : 0, 0, loop ? leftRoll : 0)
                .rotation("right_leg", 0, 20, 0, -12).rotation("right_leg", duration / 2, -34, 0, -20)
                .rotation("right_leg", duration, loop ? 20 : 0, 0, loop ? -12 : 0)
                .rotation("left_leg", 0, -24, 0, 12).rotation("left_leg", duration / 2, 27, 0, 20)
                .rotation("left_leg", duration, loop ? -24 : 0, 0, loop ? 12 : 0);
    }

    private static java.util.List<LivingEntity> enemies(GdynNpc npc, double radius) {
        return npc.level().getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(radius),
                e -> Fight.isEnemy(npc, e) && npc.distanceToSqr(e) <= radius * radius && npc.hasLineOfSight(e));
    }

    private static Vec3 horizontal(GdynNpc npc, Vec3 target) {
        Vec3 direction = target.subtract(npc.position()).multiply(1, 0, 1).normalize();
        return direction.lengthSqr() < 0.01 ? Vec3.directionFromRotation(0, npc.getYRot()) : direction;
    }

    private static void beginRush(GdynNpc npc) {
        RUSHING.add(npc);
        resist(npc, Attributes.KNOCKBACK_RESISTANCE);
        resist(npc, Attributes.EXPLOSION_KNOCKBACK_RESISTANCE);
    }

    private static void resist(GdynNpc npc, net.minecraft.core.Holder<Attribute> type) {
        var attribute = npc.getAttribute(type);
        if (attribute != null) {
            attribute.addOrUpdateTransientModifier(new AttributeModifier(RUSH_RESISTANCE, 1, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private static void finishRush(GdynNpc npc) {
        if (!RUSHING.remove(npc)) {
            return;
        }
        var melee = npc.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        var explosion = npc.getAttribute(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE);
        if (melee != null) {
            melee.removeModifier(RUSH_RESISTANCE);
        }
        if (explosion != null) {
            explosion.removeModifier(RUSH_RESISTANCE);
        }
    }

    private static void velocity(GdynNpc npc, Vec3 v) {
        npc.setDeltaMovement(v);
        npc.hasImpulse = true;
    }

    private static void fireTrail(ServerLevel level, GdynNpc npc, int count) {
        Vec3 p = npc.getBoundingBox().getCenter();
        level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, count, 0.48, 0.58, 0.48, 0.16);
        level.sendParticles(ParticleTypes.SMOKE, p.x, p.y, p.z, count / 2, 0.5, 0.6, 0.5, 0.07);
    }

    private static void sparks(ServerLevel level, Vec3 p, int count) {
        level.sendParticles(EMBERS, p.x, p.y, p.z, count, 0.25, 0.24, 0.25, 0);
    }
}
