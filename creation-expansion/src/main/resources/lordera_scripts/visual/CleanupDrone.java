package creation.visual;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ServerLoad;
import com.gaodynasty.gdynworld.api.script.Update;
import core.AutoCleanup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 创造附属视觉演出：响应主模组 {@link AutoCleanup} 的清扫钩子，在玩家视野内派发轻量清洁无人机飞来吸附清理。
 * 单开主模组纯享优化时不加载，清扫完全静默执行。
 */
@Script(defaultOn = true)
public final class CleanupDrone extends RuleScript {
    private static final class Drone {
        final RigidBody body;
        final ServerLevel level;
        final Vec3 target;
        int life;

        Drone(RigidBody body, ServerLevel level, Vec3 target) {
            this.body = body;
            this.level = level;
            this.target = target;
        }
    }

    private final List<Drone> drones = new ArrayList<>();

    @Override
    public void onAttach(MinecraftServer server) {
        AutoCleanup.droneSpawner = this::spawn;
    }

    @Override
    public void onDetach(MinecraftServer server) {
        AutoCleanup.droneSpawner = null;
        for (Drone d : drones) {
            if (d.body.active()) d.body.close();
        }
        drones.clear();
    }

    private void spawn(ServerLevel level, Vec3 target) {
        AutoCleanup bot = AutoCleanup.active;
        int max = bot != null ? bot.maxDrones() : 3;
        if (drones.size() >= max) return;
        Vec3 start = target.add(0, 7.5, 0);
        RigidBody body = Bodies.create(this, level, Colliders.box(0.55, 0.35, 0.55))
                .at(start).mass(1.0).gravityScale(0).keep(AutoCleanup.DRONE_TAG)
                .look(Blocks.SEA_LANTERN.defaultBlockState()).spawn();
        drones.add(new Drone(body, level, target));
        level.playSound(null, target.x, target.y, target.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.6F, 1.3F);
    }

    @Update(interval = 2)
    public void tickDrones(MinecraftServer server) {
        if (drones.isEmpty()) return;
        boolean overloaded = ServerLoad.atLeast(ServerLoad.Level.OVERLOADED);
        Iterator<Drone> it = drones.iterator();
        while (it.hasNext()) {
            Drone d = it.next();
            d.life += 2;
            if (overloaded || !d.body.active() || d.life > 70) {
                if (d.body.active()) d.body.close();
                it.remove();
                continue;
            }
            Vec3 pos = d.body.position();
            if (d.life < 45) {
                Vec3 to = d.target.add(0, 1.4, 0).subtract(pos);
                double dist = to.length();
                Vec3 vel = dist > 0.4 ? to.scale(Math.min(10.0, dist * 3.5) / dist) : Vec3.ZERO;
                d.body.velocity(vel, new Vec3(0, 3.5, 0));
                if (d.life % 4 == 0) {
                    d.level.sendParticles(ParticleTypes.END_ROD, d.target.x, d.target.y + 0.3, d.target.z, 3, 0.6, 0.3, 0.6, 0.04);
                }
            } else {
                d.body.velocity(new Vec3(0, 7.0, 0), new Vec3(0, 6.0, 0));
                if (d.life == 46) {
                    d.level.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y, pos.z, 6, 0.3, 0.2, 0.3, 0.05);
                }
            }
        }
    }
}
