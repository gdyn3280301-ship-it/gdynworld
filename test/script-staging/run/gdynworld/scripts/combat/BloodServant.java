package combat;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Args;
import com.gaodynasty.gdynworld.api.script.Autonomy;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.ChunkCensus;
import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.ModelFx;
import com.gaodynasty.gdynworld.api.script.Modifiers;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.Res;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Targets;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import com.gaodynasty.gdynworld.internal.registry.GdynAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 鲜血之神召出的临时单位，按召唤类型吸血或绕身护卫。 */
public class BloodServant extends NpcScript {
    private static final String SCRIPT = "server:combat/BloodServant";
    private static final String OWNER = "gdynworld:blood_servant_owner";
    private static final String EXPIRES = "gdynworld:blood_servant_expires";
    private static final String CLONE = "gdynworld:blood_servant_clone";
    private static final String PHASE = "gdynworld:blood_servant_phase";
    private static final String SIGIL = "server:blood_god_sigil";
    private static final String TETHER = "server:blood_god_tether";
    private static final ResourceLocation NO_BACKPACK = ResourceLocation.fromNamespaceAndPath("gdynworld", "blood_servant_no_backpack");
    private static final int PRIORITY = 13;
    private static final int SERVANT_LIFE = 360;
    private static final int CLONE_LIFE = 400;
    private static final double ORBIT_RADIUS = 2.8;
    private long tint;
    private long tether;

    static boolean summon(ServerLevel level, GdynNpc caster, boolean copies) {
        int count = copies ? 3 : 10;
        List<GdynNpc> made = new ArrayList<>(count);
        Vec3 origin = caster.position();
        for (int i = 0; i < count; i++) {
            double phase = Math.TAU * i / count;
            if (!(caster.getType().create(level) instanceof GdynNpc servant)) break;
            if (!place(level, servant, origin, phase, copies ? ORBIT_RADIUS : 3.3)
                    && (copies || !placeOfferingServant(level, servant, origin, phase))) break;
            servant.setOwner(caster.owner());
            servant.setFactionOverride(caster.faction());
            servant.setCustomName(Component.translatable(copies ? "npc.gdynworld.blood_clone" : "npc.gdynworld.blood_servant"));
            var health = servant.getAttribute(Attributes.MAX_HEALTH);
            if (health != null) {
                health.setBaseValue(copies ? 16 : 9);
                servant.setHealth(servant.getMaxHealth());
            }
            setEmptyBackpack(servant);
            var data = servant.getPersistentData();
            data.putUUID(OWNER, caster.getUUID());
            data.putLong(EXPIRES, level.getGameTime() + (copies ? CLONE_LIFE : SERVANT_LIFE));
            data.putBoolean(CLONE, copies);
            data.putDouble(PHASE, phase);
            servant.attachments().add(level.getServer(), SCRIPT, false).on = true;
            if (!level.addFreshEntity(servant)) break;
            made.add(servant);
        }
        if (made.size() != count) {
            made.forEach(servant -> servant.remove(Entity.RemovalReason.KILLED));
            return false;
        }
        for (GdynNpc servant : made) {
            Shaders.at(level, servant.position(), SIGIL, Shaders.ground(1.18).y(0.065).ticks(19));
        }
        return true;
    }

    static boolean place(ServerLevel level, GdynNpc servant, Vec3 origin, double phase, double radius) {
        for (int i = 0; i < 8; i++) {
            double offset = phase + (i % 2 == 0 ? i : -i) * 0.14;
            double distance = radius + i * 0.67;
            Vec3 guess = origin.add(Math.cos(offset) * distance, 0, Math.sin(offset) * distance);
            if (tryPlacement(level, servant, guess)) return true;
        }
        return false;
    }

    private static boolean placeOfferingServant(ServerLevel level, GdynNpc servant, Vec3 origin, double phase) {
        for (double radius : new double[]{2, 4, 6, 8}) {
            int slots = (int) (Math.TAU * radius);
            for (int i = 0; i < slots; i++) {
                double angle = phase + Math.TAU * i / slots;
                Vec3 guess = origin.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                if (tryPlacement(level, servant, guess)) return true;
            }
        }
        return false;
    }

    private static boolean tryPlacement(ServerLevel level, GdynNpc servant, Vec3 guess) {
        BlockPos column = BlockPos.containing(guess);
        if (!level.hasChunkAt(column) || !level.getWorldBorder().isWithinBounds(column)) return false;
        Vec3 feet = Footing.snap(level, guess);
        if (feet == null || !level.getFluidState(BlockPos.containing(feet.add(0, 0.06, 0))).isEmpty()) return false;
        servant.moveTo(feet.x, feet.y, feet.z, 0, 0);
        return level.noCollision(servant, servant.getBoundingBox())
                && level.getEntitiesOfClass(GdynNpc.class, servant.getBoundingBox(), GdynNpc::isAlive).isEmpty();
    }

    static void setEmptyBackpack(GdynNpc npc) {
        var slots = npc.getAttribute(GdynAttributes.BACKPACK_SLOTS);
        if (slots != null && slots.getModifier(NO_BACKPACK) == null) {
            slots.addPermanentModifier(new AttributeModifier(NO_BACKPACK, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (npc.backpack().getSlots() != 0) npc.backpack().resize(0);
    }

    private static UUID source(GdynNpc npc) {
        var data = npc.getPersistentData();
        return data.hasUUID(OWNER) ? data.getUUID(OWNER) : null;
    }

    private static boolean copy(GdynNpc npc) { return npc.getPersistentData().getBoolean(CLONE); }

    private static boolean active(ServerLevel level, GdynNpc npc) {
        return npc.isAlive() && !npc.isRemoved() && level.getGameTime() < npc.getPersistentData().getLong(EXPIRES);
    }

    static boolean protects(ServerLevel level, GdynNpc boss, GdynNpc candidate) {
        return copy(candidate) && boss.getUUID().equals(source(candidate)) && active(level, candidate)
                && candidate.distanceToSqr(boss) <= 6 * 6;
    }

    @Override
    public void onAttach(GdynNpc npc) {
        if (!(npc.level() instanceof ServerLevel level) || source(npc) == null || !active(level, npc)) return;
        setEmptyBackpack(npc);
        tint = ModelFx.tint(npc, 0, copy(npc) ? 0xD13342 : 0xA9273D, copy(npc) ? 0.81 : 0.60);
        if (copy(npc)) Modifiers.disobey(npc, SCRIPT,
                (int) (npc.getPersistentData().getLong(EXPIRES) - level.getGameTime()));
    }

    @Override
    public void onDetach(GdynNpc npc) {
        if (copy(npc)) Modifiers.remove(npc, SCRIPT);
        if (npc.level() instanceof ServerLevel level) clear(level, npc);
    }

    @After(value = "die", params = DamageSource.class)
    public void onDeath(GdynNpc npc, Args args) {
        if (!npc.isAlive() && npc.level() instanceof ServerLevel level) clear(level, npc);
    }

    private void clear(ServerLevel level, GdynNpc npc) {
        if (tether != 0) {
            Shaders.stop(level, tether);
            tether = 0;
        }
        if (tint != 0) {
            ModelFx.remove(npc, tint);
            tint = 0;
        }
    }

    @Override
    public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) { return source(npc) == null; }

    @Before("canPickUpLoot")
    public void ignorePickup(GdynNpc npc, Args args) {
        if (source(npc) != null) args.cancel(false);
    }

    @Before(value = "doHurtTarget", params = Entity.class)
    public void blockCloneMelee(GdynNpc npc, Args args) {
        if (copy(npc)) args.cancel(false);
    }

    @Before(value = "dropAllDeathLoot", params = {ServerLevel.class, DamageSource.class})
    public void ignoreDrops(GdynNpc npc, Args args) {
        if (source(npc) != null) args.cancel(null);
    }

    @Update(interval = 4)
    public void drive(GdynNpc npc) {
        UUID owner = source(npc);
        if (owner == null || !npc.isAlive() || !(npc.level() instanceof ServerLevel level)) return;
        if (!active(level, npc) || !(level.getEntity(owner) instanceof GdynNpc boss) || !boss.isAlive()) {
            npc.remove(Entity.RemovalReason.KILLED);
            return;
        }
        if (!BloodGod.isActive(boss)) return;
        if (copy(npc) && tether == 0) {
            tether = Shaders.beam(boss, npc, TETHER, Shaders.beam(0.17).y(0.84).loop());
        }
        if (Autonomy.beats(PRIORITY, Autonomy.busy(npc))) {
            Autonomy.propose(npc, PRIORITY, copy(npc) ? new Orbit(level, boss) : new Hunt(level, boss));
        }
    }

    private record Orbit(ServerLevel level, GdynNpc boss) implements NpcTask {
        @Override
        public boolean tick(GdynNpc npc) {
            if (!active(level, npc) || !BloodGod.isActive(boss) || boss.level() != level) return true;
            if ((level.getGameTime() + npc.getId()) % 6 != 0) return false;
            var data = npc.getPersistentData();
            long age = level.getGameTime() + CLONE_LIFE - data.getLong(EXPIRES);
            double phase = data.getDouble(PHASE) + age * 0.060;
            Vec3 guess = boss.position().add(Math.cos(phase) * ORBIT_RADIUS, 0, Math.sin(phase) * ORBIT_RADIUS);
            if (level.hasChunkAt(BlockPos.containing(guess))) {
                Vec3 feet = Footing.snap(level, guess);
                if (feet != null) npc.getNavigation().moveTo(feet.x, feet.y, feet.z, 1.22);
            }
            return false;
        }

        @Override public void stop(GdynNpc npc) { npc.getNavigation().stop(); }
        @Override public NpcActivity activity() { return NpcActivity.MOVING; }
        @Override public boolean automatic() { return true; }
    }

    private static final class Hunt implements NpcTask {
        private static final double RANGE = 22;
        private static final double BITE_RANGE = 2.65;
        private static final float DAMAGE = 2;
        private final ServerLevel level;
        private final GdynNpc boss;
        private GdynNpc target;
        private long nextBite;
        private long nextScan;

        Hunt(ServerLevel level, GdynNpc boss) {
            this.level = level;
            this.boss = boss;
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (!active(level, npc) || !BloodGod.isActive(boss) || boss.level() != level) return true;
            long now = level.getGameTime();
            if (target != null && (target.level() != level || !Fight.isEnemy(npc, target)
                    || target.distanceToSqr(boss) > 32 * 32)) {
                target = null;
                Targets.lock(npc, null);
            }
            if (target == null && now >= nextScan) {
                nextScan = now + 10 + Math.floorMod(npc.getId(), 4);
                target = pickEnemy(npc);
                if (target != null) Targets.lock(npc, target);
            }
            if (target == null) {
                if ((now + npc.getId()) % 10 == 0) {
                    if (npc.distanceToSqr(boss) > 4 * 4) npc.getNavigation().moveTo(boss, 1.05);
                    else npc.getNavigation().stop();
                }
                return false;
            }
            npc.getLookControl().setLookAt(target, 36, 31);
            if (npc.distanceToSqr(target) > BITE_RANGE * BITE_RANGE || !npc.hasLineOfSight(target)) {
                if ((now + npc.getId()) % 8 == 0) npc.getNavigation().moveTo(target, 1.15);
                return false;
            }
            npc.getNavigation().stop();
            if (now >= nextBite) {
                nextBite = now + 20;
                Vec3 at = target.getBoundingBox().getCenter();
                DamageSource source = npc.damageSources().source(DamageTypes.STARVE, npc);
                BloodGod.sendBlood(level, boss, at, Vampire.drainHealth(target, source, DAMAGE));
            }
            return false;
        }

        private GdynNpc pickEnemy(GdynNpc npc) {
            GdynNpc closest = null;
            double best = RANGE * RANGE;
            for (var candidate : ChunkCensus.around(level, npc.position(), RANGE,
                    enemy -> enemy instanceof GdynNpc && Fight.isEnemy(npc, enemy) && !enemy.isSpectator())) {
                if (!(candidate instanceof GdynNpc enemy) || enemy.distanceToSqr(boss) > 32 * 32) continue;
                double distance = npc.distanceToSqr(enemy);
                if (distance > best) continue;
                best = distance;
                closest = enemy;
            }
            return closest;
        }

        @Override public void stop(GdynNpc npc) {
            Targets.lock(npc, null);
            npc.getNavigation().stop();
        }
        @Override public NpcActivity activity() { return target == null ? NpcActivity.MOVING : NpcActivity.ATTACKING; }
        @Override public boolean automatic() { return true; }
    }
}
