package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.UUID;

/** 召唤出来的单位独立战斗，绝对到期时间随实体存档。 */
public class ShadowPhantom extends NpcScript {
    private static final String SCRIPT = "server:combat/ShadowPhantom";
    private static final String SOURCE = "gdynworld:shadow_source";
    private static final String EXPIRES = "gdynworld:shadow_expires";
    private static final String POWERFUL = "gdynworld:shadow_powerful";
    private static final String CRIMSON = "gdynworld:shadow_crimson";
    private static final String APPEARANCE = "server:shadow_god_material";
    private static final String CRIMSON_APPEARANCE = "server:shadow_god_crimson";
    private static final String DISSOLVE = "server:shadow_phantom_dissolve";
    private static final String POOL = "server:shadow_god_pool";
    private static final ResourceLocation NO_BACKPACK = ResourceLocation.fromNamespaceAndPath("gdynworld", "shadow_no_backpack");
    private static final int LIFE = 240;
    private static final int CRIMSON_LIFE = 600;
    static final int POWERFUL_LIFE = 2400;
    private static final int DEATH = 14;
    private static final int HUNT_PRIORITY = 13;
    private static final double HUNT_RANGE = 48;
    private static final double POWERFUL_HUNT_RANGE = 64;
    private static final DustParticleOptions SMOKE = new DustParticleOptions(new Vector3f(0.045F, 0.019F, 0.034F), 1.45F);
    private static final DustParticleOptions EMBERS = new DustParticleOptions(new Vector3f(0.68F, 0.045F, 0.14F), 1.0F);

    private long appearance;
    private boolean dissolving;

    static boolean spawn(ServerLevel level, GdynNpc caster, Vec3 feet) {
        return spawn(level, caster, feet, false) != null;
    }

    static GdynNpc spawn(ServerLevel level, GdynNpc caster, Vec3 feet, boolean powerful) {
        return spawn(level, caster, feet, powerful, null);
    }

    static void raiseCrimson(ServerLevel level, GdynNpc caster, GdynNpc fallen) {
        spawn(level, caster, fallen.position(), false, fallen);
    }

    private static GdynNpc spawn(ServerLevel level, GdynNpc caster, Vec3 feet, boolean powerful, GdynNpc fallen) {
        boolean crimson = fallen != null;
        var type = crimson ? fallen.getType() : caster.getType();
        if (!(type.create(level) instanceof GdynNpc phantom)) return null;
        var health = phantom.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) return null;
        if (crimson) {
            copyAttributes(fallen, phantom);
            phantom.refreshDimensions();
        }
        else {
            health.setBaseValue(powerful ? 36 : 1);
            phantom.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(powerful ? Items.IRON_SWORD : Items.STONE_SWORD));
            phantom.setDropChance(EquipmentSlot.MAINHAND, 0);
        }
        Vec3 at = spawnPoint(level, phantom, feet, crimson);
        if (at == null) return null;
        phantom.moveTo(at.x, at.y, at.z, caster.getYRot(), 0);
        if (!crimson && !level.getEntitiesOfClass(GdynNpc.class, phantom.getBoundingBox(), GdynNpc::isAlive).isEmpty()) return null;
        phantom.setOwner(caster.owner());
        phantom.setFactionOverride(caster.faction());
        String name = crimson ? "npc.gdynworld.crimson_shadow" : powerful ? "npc.gdynworld.powerful_shadow" : "npc.gdynworld.shadow_phantom";
        phantom.setCustomName(Component.translatable(name));
        phantom.setHealth(phantom.getMaxHealth());
        disableBackpack(phantom);
        phantom.getPersistentData().putUUID(SOURCE, caster.getUUID());
        phantom.getPersistentData().putBoolean(POWERFUL, powerful);
        phantom.getPersistentData().putBoolean(CRIMSON, crimson);
        int lifetime = crimson ? CRIMSON_LIFE : powerful ? POWERFUL_LIFE : LIFE;
        phantom.getPersistentData().putLong(EXPIRES, level.getGameTime() + lifetime);
        phantom.attachments().add(level.getServer(), SCRIPT, false).on = true;
        if (!level.addFreshEntity(phantom)) return null;
        if (!powerful && !crimson) ShadowGod.phantomReady(level, phantom);
        Shaders.at(level, at, POOL, Shaders.ground(powerful || crimson ? 2.55 : 1.4).y(0.055).ticks(powerful || crimson ? 30 : 20));
        scatter(level, at, powerful || crimson ? 25 : 11, crimson ? 23 : powerful ? 10 : 5);
        return phantom;
    }

    private static void copyAttributes(GdynNpc fallen, GdynNpc phantom) {
        for (var type : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            if (!fallen.getAttributes().hasAttribute(type)) continue;
            var attribute = phantom.getAttribute(type);
            if (attribute != null) attribute.setBaseValue(fallen.getAttributeValue(type));
        }
    }

    static void disableBackpack(GdynNpc npc) {
        // 击杀战利品绕过拾取回调，背包保持零格时，原版掉落会留在地上。
        var capacity = npc.getAttribute(GdynAttributes.BACKPACK_SLOTS);
        if (capacity != null && capacity.getModifier(NO_BACKPACK) == null) {
            capacity.addPermanentModifier(new AttributeModifier(NO_BACKPACK, -1,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (npc.backpack().getSlots() != 0) npc.backpack().resize(0);
    }

    private static Vec3 spawnPoint(ServerLevel level, GdynNpc phantom, Vec3 feet, boolean crimson) {
        // 苏生优先使用阵亡坐标，原位置被封住时才在脚边找净空。
        int tries = crimson ? 9 : 1;
        for (int i = 0; i < tries; i++) {
            double angle = (i - 1) * Math.TAU / 8;
            Vec3 at = i == 0 ? feet : feet.add(0.65 * Math.cos(angle), 0.10, 0.65 * Math.sin(angle));
            BlockPos block = BlockPos.containing(at);
            if (!level.hasChunkAt(block) || !level.getWorldBorder().isWithinBounds(block)) continue;
            phantom.moveTo(at.x, at.y, at.z, 0, 0);
            if (level.noCollision(phantom, phantom.getBoundingBox())) return at;
        }
        return null;
    }

    static UUID source(GdynNpc npc) {
        var data = npc.getPersistentData();
        return data.hasUUID(SOURCE) ? data.getUUID(SOURCE) : null;
    }

    static boolean alive(ServerLevel level, GdynNpc phantom) {
        return phantom.isAlive() && !phantom.isRemoved() && source(phantom) != null
                && level.getGameTime() < phantom.getPersistentData().getLong(EXPIRES);
    }

    private static boolean powerful(GdynNpc phantom) {
        return phantom.getPersistentData().getBoolean(POWERFUL);
    }

    private static boolean crimson(GdynNpc phantom) { return phantom.getPersistentData().getBoolean(CRIMSON); }

    static GdynNpc nearestCrimson(ServerLevel level, GdynNpc boss, double range) {
        GdynNpc closest = null;
        double distance = range * range;
        for (GdynNpc candidate : level.getEntitiesOfClass(GdynNpc.class, boss.getBoundingBox().inflate(range),
                npc -> crimson(npc) && boss.getUUID().equals(source(npc)) && alive(level, npc))) {
            double current = boss.distanceToSqr(candidate);
            if (current > distance) continue;
            distance = current;
            closest = candidate;
        }
        return closest;
    }

    static void consumeCrimson(ServerLevel level, GdynNpc phantom) {
        Vec3 at = phantom.position();
        phantom.remove(Entity.RemovalReason.KILLED);
        Shaders.at(level, at, POOL, Shaders.ground(2.0).y(0.06).ticks(17));
        scatter(level, at, 16, 20);
    }

    static void finishPowerful(GdynNpc phantom) {
        if (!powerful(phantom) || !phantom.isAlive()) return;
        phantom.setHealth(0);
        phantom.die(phantom.damageSources().generic());
    }

    @Override
    public void onAttach(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || source(npc) == null) return;
        disableBackpack(npc);
        if (!alive(level, npc)) {
            if (npc.isAlive()) Gdyn.later(level, 1, () -> expire(level, npc));
            return;
        }
        if (!crimson(npc)) {
            var followRange = npc.getAttribute(Attributes.FOLLOW_RANGE);
            double range = powerful(npc) ? POWERFUL_HUNT_RANGE : HUNT_RANGE;
            if (followRange != null && followRange.getBaseValue() < range) followRange.setBaseValue(range);
            if (!powerful(npc)) ShadowGod.phantomReady(level, npc);
        }
        appearance = ModelFx.apply(npc, crimson(npc) ? CRIMSON_APPEARANCE : APPEARANCE,
                ModelFx.Mode.OVERLAY, 0, 0xFFC82F4F, 0);
        beginHunt(npc);
    }

    @Override
    public void onDetach(GdynNpc npc) {
        clearAppearance(npc);
    }

    @Override
    public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) {
        return source(npc) == null;
    }

    @Update(interval = 4)
    public void update(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || source(npc) == null || dissolving || !npc.isAlive()) return;
        if (!alive(level, npc)) {
            expire(level, npc);
            return;
        }
        beginHunt(npc);
    }

    private void beginHunt(GdynNpc npc) {
        if (Autonomy.beats(HUNT_PRIORITY, Autonomy.busy(npc)) && !Autonomy.obeying(npc)) {
            Autonomy.propose(npc, HUNT_PRIORITY, new Hunt());
        }
    }

    private void expire(ServerLevel level, GdynNpc npc) {
        if (dissolving || npc.isRemoved() || npc.level() != level || alive(level, npc)) return;
        if (npc.isAlive()) {
            npc.setHealth(0);
            npc.die(npc.damageSources().generic());
        } else {
            dissolve(level, npc);
        }
    }

    @Before("canPickUpLoot")
    public void blockPickup(GdynNpc npc, Args args) {
        if (source(npc) != null) args.cancel(false);
    }

    @Before(value = "hurt", params = {DamageSource.class, float.class})
    public void reduceCrimsonDamage(GdynNpc npc, Args args) {
        if (source(npc) != null && crimson(npc)) {
            float amount = args.get(1);
            args.set(1, amount * 0.75F);
        }
    }

    @Before(value = "pickUpItem", params = ItemEntity.class)
    public void blockItemPickup(GdynNpc npc, Args args) {
        if (source(npc) != null) args.cancel(null);
    }

    @Before(value = "dropAllDeathLoot", params = {ServerLevel.class, DamageSource.class})
    public void blockDrops(GdynNpc npc, Args args) {
        if (source(npc) != null) args.cancel(null);
    }

    @After(value = "die", params = DamageSource.class)
    public void killed(GdynNpc npc, Args args) {
        if (npc.level() instanceof ServerLevel level && source(npc) != null && npc.isDeadOrDying()) dissolve(level, npc);
    }

    private void dissolve(ServerLevel level, GdynNpc npc) {
        if (dissolving) return;
        dissolving = true;
        if (powerful(npc)) ShadowExile.phantomGone(level, npc);
        else if (!crimson(npc)) ShadowGod.phantomGone(level, npc);
        if (npc.isAlive()) {
            npc.setNoAi(true);
            npc.setInvulnerable(true);
            npc.getNavigation().stop();
            npc.setDeltaMovement(Vec3.ZERO);
        }
        clearAppearance(npc);
        ModelFx.apply(npc, DISSOLVE, ModelFx.Mode.REPLACE, DEATH / 20.0, 0xFFE31D49, 0);
        Vec3 feet = npc.position();
        scatter(level, feet, 17, 8);
        Gdyn.later(level, DEATH, () -> {
            if (!npc.isRemoved()) npc.remove(Entity.RemovalReason.KILLED);
        });
    }

    private void clearAppearance(GdynNpc npc) {
        if (appearance == 0) return;
        ModelFx.remove(npc, appearance);
        appearance = 0;
    }

    private static void scatter(ServerLevel level, Vec3 feet, int smoke, int embers) {
        level.sendParticles(SMOKE, feet.x, feet.y + 0.67, feet.z, smoke, 0.26, 0.51, 0.26, 0.028);
        level.sendParticles(EMBERS, feet.x, feet.y + 0.65, feet.z, embers, 0.31, 0.44, 0.31, 0.026);
    }

    private static final class Hunt implements NpcTask {
        private GdynNpc target;
        private NpcTask attack;
        private int retry;

        @Override
        public boolean tick(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel level) || !alive(level, npc)) return true;
            double range = Fight.noticeRange(npc);
            if (attack != null) {
                double pursuit = range * 1.5;
                if (target.level() == level && Fight.isEnemy(npc, target) && npc.distanceToSqr(target) <= pursuit * pursuit
                        && !attack.tick(npc)) return false;
                stop(npc);
            }
            if (range <= 0 || --retry > 0) return false;
            retry = 8 + Math.floorMod(npc.getId(), 3);
            double nearest = Double.POSITIVE_INFINITY;
            for (var candidate : ChunkCensus.around(level, npc.position(), range,
                    other -> other instanceof GdynNpc && Fight.isEnemy(npc, other) && !other.isSpectator())) {
                if (!(candidate instanceof GdynNpc enemy)) continue;
                double distance = npc.distanceToSqr(enemy);
                if (distance >= nearest) continue;
                nearest = distance;
                target = enemy;
            }
            if (target != null) {
                attack = Tasks.attack(target);
                attack.start(npc);
            }
            return false;
        }

        @Override
        public void stop(GdynNpc npc) {
            if (attack != null) attack.stop(npc);
            attack = null;
            target = null;
        }

        @Override public NpcActivity activity() { return attack == null ? NpcActivity.IDLE : attack.activity(); }
        @Override public BlockPos displayTarget() { return attack == null ? null : attack.displayTarget(); }
        @Override public String phase() { return attack == null ? "" : attack.phase(); }
        @Override public boolean automatic() { return true; }
        @Override public boolean endless() { return true; }
    }
}
