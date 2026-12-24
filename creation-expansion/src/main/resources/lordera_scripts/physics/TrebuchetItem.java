package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 物理配重投石机（纯刚体与真实重力驱动，无假动画）：
 * <ul>
 *   <li>右键地面：在前方放下整座配重投石机并自动压臂装填炽热岩浆石弹；</li>
 *   <li>右键投石机：蓄力态立刻松开铰链锁发射，发射态自动摇回蓄力并重装石弹；</li>
 *   <li>潜行右键投石机：2 秒倒计时延迟发射（可跳上抛射托盘把自己当人肉炮弹甩上天）；</li>
 *   <li>对着底座空手/潜行连点或重载脚本：自动清理，不留残留刚体。</li>
 * </ul>
 */
public final class TrebuchetItem extends KitItem {
    private static final String GROUP_FRAME = "lordera_creation:treb_frame";
    private static final double COCK_ANGLE = -40.0;

    private static final class Machine {
        final ServerLevel level;
        final RigidBody base;
        final RigidBody arm;
        final RigidBody weight;
        final Joints.Hinge mainHinge;
        final Joints.Hinge weightHinge;
        final Vec3 forward;
        final Vec3 pivotWorld;
        RigidBody boulder;
        boolean cocked = true;
        boolean countdown = false;

        Machine(ServerLevel level, RigidBody base, RigidBody arm, RigidBody weight,
                Joints.Hinge mainHinge, Joints.Hinge weightHinge, Vec3 forward, Vec3 pivotWorld) {
            this.level = level;
            this.base = base;
            this.arm = arm;
            this.weight = weight;
            this.mainHinge = mainHinge;
            this.weightHinge = weightHinge;
            this.forward = forward;
            this.pivotWorld = pivotWorld;
        }

        boolean alive() {
            return base.active() && arm.active() && weight.active();
        }

        boolean owns(RigidBody b) {
            return b == base || b == arm || b == weight || b == boulder;
        }

        void close() {
            if (boulder != null && boulder.active()) boulder.close();
            if (weightHinge != null) weightHinge.close();
            if (mainHinge != null) mainHinge.close();
            if (weight.active()) weight.close();
            if (arm.active()) arm.close();
            if (base.active()) base.close();
        }
    }

    private static final class Delayed {
        int ticksLeft;
        final Runnable action;
        Delayed(int ticks, Runnable action) { this.ticksLeft = ticks; this.action = action; }
    }

    private final List<Machine> machines = new ArrayList<>();
    private final List<Delayed> queue = new ArrayList<>();

    private void after(int ticks, Runnable action) {
        queue.add(new Delayed(ticks, action));
    }

    @Update(interval = 1)
    public void tickQueue(MinecraftServer server) {
        if (queue.isEmpty()) return;
        List<Runnable> runNow = null;
        Iterator<Delayed> it = queue.iterator();
        while (it.hasNext()) {
            Delayed d = it.next();
            if (--d.ticksLeft <= 0) {
                it.remove();
                if (runNow == null) runNow = new ArrayList<>(2);
                runNow.add(d.action);
            }
        }
        if (runNow != null) {
            for (Runnable r : runNow) r.run();
        }
    }

    @Override public String id() {
        return NS + "trebuchet";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/trebuchet").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        pruneDead();
        Spot hit = look(p, 24);
        if (hit == null) {
            msg(p, "trebuchet.no_ground");
            return;
        }
        // If aiming at an existing trebuchet: fire / reload / countdown!
        if (hit.body() != null) {
            Machine m = findMachine(hit.body());
            if (m != null) {
                if (sneak) {
                    if (m.cocked) {
                        scheduleDelayedFire(p, m);
                    } else {
                        m.close();
                        machines.remove(m);
                        msg(p, "trebuchet.removed");
                    }
                } else {
                    if (m.cocked) fire(p, m);
                    else reload(p, m);
                }
                return;
            }
        }
        // Otherwise place a brand-new physics trebuchet on the ground facing the player's horizontal look!
        spawnTrebuchet(p, hit.world());
    }

    private void spawnTrebuchet(ServerPlayer p, Vec3 groundPos) {
        ServerLevel level = p.serverLevel();
        double yawRad = Math.toRadians(-p.getYRot());
        // Local +Z = forward (launch direction), +X = right, +Y = up
        Quaterniond rot = new Quaterniond().rotateY(yawRad);
        Vec3 forward = new Vec3(Math.sin(yawRad), 0, Math.cos(yawRad)).normalize();
        Vec3 right = new Vec3(Math.cos(yawRad), 0, -Math.sin(yawRad)).normalize();

        // 1. Sturdy A-frame base built from real blocks, nailed to the world
        Map<BlockPos, BlockState> frame = new LinkedHashMap<>();
        for (int z = -2; z <= 2; z++) {
            frame.put(new BlockPos(-2, 0, z), Blocks.STONE_BRICKS.defaultBlockState());
            frame.put(new BlockPos(2, 0, z), Blocks.STONE_BRICKS.defaultBlockState());
        }
        for (int x = -1; x <= 1; x++) {
            frame.put(new BlockPos(x, 0, -2), Blocks.OAK_PLANKS.defaultBlockState());
            frame.put(new BlockPos(x, 0, 2), Blocks.OAK_PLANKS.defaultBlockState());
        }
        for (int y = 1; y <= 3; y++) {
            frame.put(new BlockPos(-2, y, 0), Blocks.OAK_LOG.defaultBlockState());
            frame.put(new BlockPos(2, y, 0), Blocks.OAK_LOG.defaultBlockState());
        }
        frame.put(new BlockPos(-2, 4, 0), Blocks.IRON_BLOCK.defaultBlockState());
        frame.put(new BlockPos(2, 4, 0), Blocks.IRON_BLOCK.defaultBlockState());

        Vec3 baseOrigin = groundPos.add(0, 0.05, 0);
        RigidBody base = Bodies.create(this, level)
                .blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5), new Quaterniond()), frame)
                .at(baseOrigin)
                .rotation(rot)
                .group(GROUP_FRAME)
                .spawn();
        Joints.fix(this, base, null);

        // 2. Long timber throwing arm (7.2 blocks long: short end +1.8 forward, long end -5.4 back)
        Vec3 pivotWorld = baseOrigin.add(0, 4.1, 0);
        Vec3 armCenter = pivotWorld.add(forward.scale(-1.8));
        RigidBody arm = Bodies.create(this, level, Colliders.box(0.55, 0.45, 7.2))
                .at(armCenter)
                .rotation(rot)
                .mass(3.2)
                .material(0.5, 0.1)
                .look(Blocks.SPRUCE_PLANKS.defaultBlockState())
                .ignore(GROUP_FRAME)
                .spawn();

        Joints.Hinge mainHinge = Joints.hinge(this, arm, base, pivotWorld, right)
                .limits(-52.0, 52.0)
                .servo(COCK_ANGLE, 500.0, 90.0, 1800.0);

        // 3. Heavy iron counterweight (mass = 32) hanging from the short (+Z) end of the arm
        Vec3 cwPivot = pivotWorld.add(forward.scale(1.6));
        Vec3 cwCenter = cwPivot.add(0, -1.15, 0);
        RigidBody weight = Bodies.create(this, level, Colliders.box(1.35, 1.35, 1.35))
                .at(cwCenter)
                .rotation(rot)
                .mass(32.0)
                .material(0.4, 0.05)
                .look(Blocks.IRON_BLOCK.defaultBlockState())
                .ignore(GROUP_FRAME)
                .spawn();

        Joints.Hinge weightHinge = Joints.hinge(this, weight, arm, cwPivot, right);

        Machine m = new Machine(level, base, arm, weight, mainHinge, weightHinge, forward, pivotWorld);
        machines.add(m);
        level.playSound(null, baseOrigin.x, baseOrigin.y, baseOrigin.z, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.9f, 0.85f);

        // Wait 0.6s for servo to pull the arm down to cocked position, then load magma boulder!
        after(12, () -> {
            if (m.alive() && m.cocked) loadBoulder(m);
        });
        msg(p, "trebuchet.placed");
    }

    private void loadBoulder(Machine m) {
        if (m.boulder != null && m.boulder.active()) m.boulder.close();
        // Place magma boulder right above the long (-Z) tip of the arm
        Vec3 tip = m.arm.pose().world(new Vec3(0, 0.72, -3.15));
        RigidBody boulder = Bodies.create(this, m.level, Colliders.box(0.82, 0.82, 0.82))
                .at(tip)
                .mass(1.35)
                .material(0.65, 0.25)
                .look(Blocks.MAGMA_BLOCK.defaultBlockState())
                .ignore(GROUP_FRAME)
                .spawn();

        boolean[] exploded = {false};
        boulder.onHit(this, 6.5, hit -> {
            if (exploded[0] || !boulder.active()) return;
            if (hit.other() != null && m.owns(hit.other())) return;
            exploded[0] = true;
            Vec3 pt = hit.point();
            m.level.playSound(null, pt.x, pt.y, pt.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.3f, 0.95f);
            m.level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pt.x, pt.y + 0.3, pt.z, 1, 0, 0, 0, 0);
            m.level.sendParticles(ParticleTypes.LAVA, pt.x, pt.y + 0.4, pt.z, 18, 0.6, 0.4, 0.6, 0.12);
            Bodies.blast(m.level, pt, 4.5, 22.0);
        });
        m.boulder = boulder;
        m.level.playSound(null, tip.x, tip.y, tip.z, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.8f, 0.8f);
    }

    private void fire(ServerPlayer p, Machine m) {
        if (!m.alive()) return;
        m.cocked = false;
        m.countdown = false;
        m.mainHinge.release();
        // Wake up counterweight so real gravity immediately slams it down!
        m.weight.push(new Vec3(0, -1.5, 0));
        m.level.playSound(null, m.pivotWorld.x, m.pivotWorld.y, m.pivotWorld.z,
                SoundEvents.CROSSBOW_SHOOT, SoundSource.BLOCKS, 1.1f, 0.65f);
        m.level.sendParticles(ParticleTypes.CLOUD, m.pivotWorld.x, m.pivotWorld.y, m.pivotWorld.z, 10, 0.4, 0.2, 0.4, 0.05);
        msg(p, "trebuchet.fired");
    }

    private void scheduleDelayedFire(ServerPlayer p, Machine m) {
        if (m.countdown) return;
        m.countdown = true;
        msg(p, "trebuchet.countdown");
        m.level.playSound(null, m.pivotWorld.x, m.pivotWorld.y, m.pivotWorld.z,
                SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.0f, 1.0f);
        after(20, () -> {
            if (m.alive() && m.cocked && m.countdown) {
                m.level.playSound(null, m.pivotWorld.x, m.pivotWorld.y, m.pivotWorld.z,
                        SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.0f, 1.35f);
            }
        });
        after(40, () -> {
            if (m.alive() && m.cocked && m.countdown) fire(p, m);
        });
    }

    private void reload(ServerPlayer p, Machine m) {
        if (!m.alive()) return;
        m.cocked = true;
        m.countdown = false;
        m.mainHinge.servo(COCK_ANGLE, 500.0, 90.0, 1800.0);
        m.level.playSound(null, m.pivotWorld.x, m.pivotWorld.y, m.pivotWorld.z,
                SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.9f, 0.8f);
        msg(p, "trebuchet.reloading");
        after(24, () -> {
            if (m.alive() && m.cocked) loadBoulder(m);
        });
    }

    private Machine findMachine(RigidBody b) {
        for (Machine m : machines) if (m.owns(b)) return m;
        return null;
    }

    private void pruneDead() {
        Iterator<Machine> it = machines.iterator();
        while (it.hasNext()) {
            if (!it.next().alive()) it.remove();
        }
    }

    private static void msg(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable("message.lordera_creation." + key), true);
    }
}
