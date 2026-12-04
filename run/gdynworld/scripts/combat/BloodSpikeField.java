package combat;

import com.gaodynasty.gdynworld.api.script.AnimationDefs;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.api.script.Footing;
import com.gaodynasty.gdynworld.api.script.Gdyn;
import com.gaodynasty.gdynworld.api.script.KeyframeAnim;
import com.gaodynasty.gdynworld.api.script.NpcAnimation;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.Fight;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 血刺和服务器命中都跟随同一组落点和生长时序。 */
final class BloodSpikeField {
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath("gdynworld", "npc/blood_god_spikes");
    private static final String CRYSTAL = "server:blood_god_spike";
    private static final String SIGIL = "server:blood_god_sigil";
    private static final int WINDUP = 12;
    private static final int LIFE = 59;
    private static final int GROW = 6;
    private static final int SCAN = 2;
    private static final DustParticleOptions SPLASH = new DustParticleOptions(new Vector3f(0.92F, 0.047F, 0.11F), 1.17F);
    private final ServerLevel level;
    private final GdynNpc caster;
    private final List<Spike> spikes;
    private final Map<UUID, Integer> lastHit = new HashMap<>();
    private final AABB bounds;

    static void defineAnimation() {
        AnimationDefs.define(ANIMATION, KeyframeAnim.of(20, false, 39)
                .rotation("right_arm", 0, 0, 0, 0).rotation("right_arm", 7, -142, -5, 18)
                .rotation("right_arm", WINDUP, -37, 9, 6).rotation("right_arm", 20, 0, 0, 0)
                .rotation("left_arm", 0, 0, 0, 0).rotation("left_arm", 7, -124, 5, -19)
                .rotation("left_arm", WINDUP, -36, -9, -6).rotation("left_arm", 20, 0, 0, 0));
    }

    static final class Cast implements NpcTask {
        private final Vec3 at;
        private ServerLevel level;
        private Vec3 center;
        private int animation;
        private int age;
        private long mark;
        private boolean raised;

        Cast(Vec3 at) { this.at = at; }

        @Override
        public void start(GdynNpc npc) {
            if (!(npc.level() instanceof ServerLevel server)) return;
            center = surface(server, at);
            if (center == null) return;
            level = server;
            animation = NpcAnimation.play(npc, ANIMATION, 20);
            mark = Shaders.at(level, center, SIGIL, Shaders.ground(4.3).y(0.04).ticks(WINDUP + 3));
            npc.playSound(SoundEvents.EVOKER_PREPARE_ATTACK, 0.85F, 0.65F);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (level == null || npc.level() != level || !BloodGod.isActive(npc)) return true;
            if (++age < WINDUP) return false;
            List<Spike> placements = layout(level, center);
            if (placements.isEmpty()) return true;
            new BloodSpikeField(level, npc, placements).start();
            raised = true;
            return true;
        }

        @Override public long body() { return BodyParts.HANDS.bit(); }
        @Override public NpcActivity activity() { return NpcActivity.ATTACKING; }
        @Override public boolean succeeded() { return raised; }
        @Override public String failReason() { return "fail.gdynworld.blood_god.spike_ground"; }

        @Override
        public void stop(GdynNpc npc) {
            if (raised || level == null) return;
            NpcAnimation.stop(npc, animation);
            Shaders.stop(level, mark);
        }
    }

    private record Spike(Vec3 feet, double height, double radius, int delay) {
        AABB bounds() {
            return new AABB(feet.x - radius, feet.y, feet.z - radius,
                    feet.x + radius, feet.y + height, feet.z + radius);
        }

        boolean touches(AABB entity, int age) {
            double growth = Math.clamp((age - delay) / (double) GROW, 0.0, 1.0);
            double grownHeight = height * (1.0 - (1.0 - growth) * (1.0 - growth));
            if (grownHeight <= 0 || entity.maxY <= feet.y || entity.minY >= feet.y + grownHeight) return false;
            double crossSection = radius * (1.0 - 0.88 * Math.max(0.0, entity.minY - feet.y) / grownHeight);
            double dx = feet.x - Math.clamp(feet.x, entity.minX, entity.maxX);
            double dz = feet.z - Math.clamp(feet.z, entity.minZ, entity.maxZ);
            return dx * dx + dz * dz <= crossSection * crossSection;
        }
    }

    private static Vec3 surface(ServerLevel level, Vec3 near) {
        BlockPos block = BlockPos.containing(near);
        if (!level.hasChunkAt(block) || !level.getWorldBorder().isWithinBounds(block)) return null;
        Vec3 feet = Footing.snap(level, near);
        return feet != null && level.getFluidState(BlockPos.containing(feet.add(0, 0.07, 0))).isEmpty() ? feet : null;
    }

    private static List<Spike> layout(ServerLevel level, Vec3 center) {
        List<Spike> result = new ArrayList<>(14);
        addSpike(level, result, center, 2.55, 0.63, 0);
        double phase = level.random.nextDouble() * Math.TAU;
        for (int ring = 1; ring <= 2; ring++) {
            int count = ring == 1 ? 5 : 8;
            for (int i = 0; i < count; i++) {
                double angle = phase + ring * 0.47 + i * Math.TAU / count;
                double distance = ring * 1.72 + level.random.nextDouble() * 0.38;
                Vec3 at = center.add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
                addSpike(level, result, at, 1.3 + level.random.nextDouble() * 1.03,
                        0.41 + level.random.nextDouble() * 0.18, ring * 3 + level.random.nextInt(3));
            }
        }
        return result;
    }

    private static void addSpike(ServerLevel level, List<Spike> result, Vec3 at, double height, double width, int delay) {
        Vec3 feet = surface(level, at);
        if (feet == null) return;
        Spike spike = new Spike(feet, height, width, delay);
        if (level.getBlockCollisions(null, spike.bounds()).iterator().hasNext()) {
            spike = new Spike(feet, 1.1, width, delay);
            if (level.getBlockCollisions(null, spike.bounds()).iterator().hasNext()) return;
        }
        result.add(spike);
    }

    private BloodSpikeField(ServerLevel level, GdynNpc caster, List<Spike> spikes) {
        this.level = level;
        this.caster = caster;
        this.spikes = spikes;
        AABB area = spikes.getFirst().bounds();
        for (Spike spike : spikes) area = area.minmax(spike.bounds());
        bounds = area;
    }

    private void start() {
        for (Spike spike : spikes) {
            Shaders.beam(level, spike.feet, spike.feet.add(0, spike.height, 0), CRYSTAL,
                    Shaders.beam(spike.radius).ticks(LIFE).param(0, spike.delay).param(1, level.random.nextDouble()));
        }
        Vec3 at = bounds.getCenter();
        level.playSound(null, at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.HOSTILE, 1.2F, 0.52F);
        Gdyn.later(level, SCAN, () -> scan(SCAN));
    }

    private void scan(int age) {
        if (age >= 53 || caster.level() != level || !BloodGod.isActive(caster)) return;
        for (GdynNpc npc : level.getEntitiesOfClass(GdynNpc.class, bounds, enemy -> Fight.isEnemy(caster, enemy))) {
            UUID id = npc.getUUID();
            if (age - lastHit.getOrDefault(id, -100) < 12) continue;
            for (Spike spike : spikes) {
                if (!spike.touches(npc.getBoundingBox(), age)) continue;
                lastHit.put(id, age);
                if (npc.hurt(caster.damageSources().source(DamageTypes.MAGIC, caster), 7)) {
                    Vec3 hit = npc.getBoundingBox().getCenter();
                    level.sendParticles(SPLASH, hit.x, hit.y, hit.z, 10, 0.24, 0.31, 0.24, 0.034);
                }
                break;
            }
        }
        Gdyn.later(level, SCAN, () -> scan(age + SCAN));
    }
}
