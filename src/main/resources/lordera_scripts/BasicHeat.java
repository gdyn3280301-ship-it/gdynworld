package core;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Heat;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Explosions;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 热、燃烧和密封舱的样子，要在服务端设置里打开对应的开关。
 * <ul>
 *   <li>热的方块发红发亮，烧着的冒烟变黑，烧完剩一层灰；泼上水冒汽。踩在烫的方块上会受伤。</li>
 *   <li>锅炉撑破了炸开，闷着火的房间突然开门会爆燃，高空的船舱破了口往外吸人。</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class BasicHeat extends RuleScript {
    static final ScriptBlock ASH = ScriptBlock.define("lordera:ash").model("gdynworld:block/ash")
            .shape(0, 0, 0, 16, 1, 16).hardness(0.1F).tool("shovel").sound("sand").drops(s -> List.of());

    /** 一个正在往外吸的口子，位置跟着船走。 */
    private record Vent(RigidBody body, Vec3 at, Vec3 out, double radius, double pull, int until) {}

    private final List<Vent> vents = new ArrayList<>();

    @Override public void onAttach(MinecraftServer server) {
        own(Heat.QUENCHED.on(BasicHeat::steam));
        own(Heat.BURNT.on(BasicHeat::ash));
        own(Bodies.ROOM_BURST.on(BasicHeat::burst));
        own(Bodies.ROOM_OPENED.on(this::opened));
    }

    private static void steam(Heat.Quenched q) {
        ServerLevel level = (ServerLevel) BlockPiece.realLevel(q.level());
        Vec3 p = BlockPiece.real(q.level(), q.pos());
        if (level.random.nextInt(3) == 0) level.playSound(null, p.x, p.y, p.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 1.4F + level.random.nextFloat() * 0.6F);
        level.sendParticles(ParticleTypes.CLOUD, p.x, p.y + 0.6, p.z, 3, 0.3, 0.2, 0.3, 0.02);
        if (q.cracked() > 0.3) level.playSound(null, p.x, p.y, p.z, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.7F, 0.6F);
    }

    /** 灰落到下面第一处接得住的地方。 */
    private static void ash(Heat.Burnt b) {
        ServerLevel real = (ServerLevel) BlockPiece.realLevel(b.level());
        Vec3 at = BlockPiece.real(b.level(), b.pos());
        real.sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 6, 0.3, 0.3, 0.3, 0.01);
        real.sendParticles(ParticleTypes.WHITE_ASH, at.x, at.y, at.z, 12, 0.4, 0.4, 0.4, 0.02);
        BlockPos.MutableBlockPos p = b.pos().mutable();
        for (int i = 0; i < 6 && b.level().isLoaded(p); i++, p.move(Direction.DOWN)) {
            if (!b.level().getBlockState(p).isAir()) return;
            BlockState under = b.level().getBlockState(p.below());
            if (under.isAir()) continue;
            if (under.isFaceSturdy(b.level(), p.below(), Direction.UP)) b.level().setBlockAndUpdate(p, ASH.block().defaultBlockState());
            return;
        }
    }

    private static void burst(Bodies.Burst b) {
        float power = (float) Math.clamp(Math.cbrt(b.over() * b.volume()) * 1.3, 1, 7);
        Explosions.at(b.body().level(), b.at()).sphere(power * 1.6F).power(power).damage(power * 5).breaksBlocks(false).detonate();
        b.body().level().sendParticles(ParticleTypes.CLOUD, b.at().x, b.at().y, b.at().z, 60, 0.5, 0.5, 0.5, 0.35);
    }

    private void opened(Bodies.Leak l) {
        ServerLevel level = l.body().level();
        double wide = Math.cbrt(l.volume());
        if (l.fuel() > 0.12 && l.temperature() > 150) {   // 缺氧闷着的烟见了新鲜空气
            float r = (float) Math.clamp(wide * (0.8 + l.fuel()), 2, 9);
            Explosions.at(level, l.at()).sphere(r).power(1.5F).damage(4 + 10 * (float) l.fuel()).knockback(1).breaksBlocks(false).fire(true).detonate();
            level.sendParticles(ParticleTypes.FLAME, l.at().x, l.at().y, l.at().z, 80, 0.6, 0.6, 0.6, 0.25);
        }
        if (!PhysicsRule.SUCTION.on() || l.over() < 0.1) return;
        Vec3 out = l.at().subtract(l.body().center());
        out = out.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : out.normalize();
        var pose = l.body().pose();
        vents.add(new Vent(l.body(), pose.local(l.at()), pose.local(pose.position().add(out)), wide + 3, Math.sqrt(Math.min(1, l.over())) * 110, level.getServer().getTickCount() + (int) Math.clamp(wide * 6, 10, 60)));
        level.playSound(null, l.at().x, l.at().y, l.at().z, SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.BLOCKS, 2, 0.5F);
    }

    @Update(interval = 1)
    public void suck(MinecraftServer server) {
        int now = server.getTickCount();
        vents.removeIf(v -> now > v.until || !v.body.active());
        for (Vent v : vents) {
            Vec3 at = v.body.pose().world(v.at), out = v.body.pose().rotate(v.out);
            ServerLevel level = v.body.level();
            level.sendParticles(ParticleTypes.CLOUD, at.x, at.y, at.z, 2, 0.3, 0.3, 0.3, 0.1);
            for (Entity e : level.getEntities((Entity) null, AABB.ofSize(at, v.radius * 2, v.radius * 2, v.radius * 2), e -> !e.isSpectator() && !e.isPassenger())) {
                Vec3 d = at.subtract(e.getBoundingBox().getCenter());
                double far = d.length();
                if (far > v.radius) continue;
                Vec3 way = far < 1.2 || d.dot(out) < 0 ? out : d.scale(1 / far);
                Physics.kick(e, way.scale(v.pull * 0.05 * (1 - 0.6 * far / v.radius)));
            }
        }
    }

    @Update(interval = 10)
    public void soles(MinecraftServer server) {
        if (!PhysicsRule.HEAT.on()) return;
        for (ServerLevel level : server.getAllLevels()) {
            AABB hot = Heat.hot(level);
            if (hot == null) continue;
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, hot.inflate(0.5), e -> e.onGround() && !e.isSteppingCarefully())) {
                double t = Heat.get(level, e.getOnPos());
                if (t > 110) e.hurt(level.damageSources().hotFloor(), t > 400 ? 3 : 1);
            }
        }
    }

    public static final class Client extends ClientScript {
        static final Param<Boolean> GLOW = Param.bool("glow", true).label("param.gdynworld.heat.glow");
        static final Param<Boolean> SMOKE = Param.bool("smoke", true).label("param.gdynworld.heat.smoke");
        /** 离得远的、太多的不画。 */
        private static final double FAR = 64;
        private static final int MOST = 1500;

        /** 多少度以上看得出发红；着色器里透明度这一位按它换算。 */
        private static final float SHOWN = 430, HOTTEST = 1400;

        private record Cell(BlockPos pos, float t, float charred, double off) {}

        /**
         * 一格的每一面切成四块，角上的温度取旁边几格的平均，所以热是一片慢慢化开的，不是一格一格的色块。
         * 发光、烧黑、裂缝里的余烬由着色器 {@code gdynworld:heat} 按温度画，加在原来的贴图上，不盖住它。
         */
        @Override public void renderWorld(WorldDraw draw) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || !GLOW.get(this)) return;
            var cells = new Long2ObjectOpenHashMap<Cell>();
            ClientPhysics.heat((pos, t, charred) -> {
                if (t < 260 && charred <= 0 || cells.size() > MOST || mc.level.getBlockState(pos).isAir()) return;
                double far = ClientPhysics.place(pos, Vec3.atCenterOf(pos)).distanceToSqr(draw.camera());
                // 远了离开一点，不和方块抢深度
                if (far < FAR * FAR) cells.put(pos.asLong(), new Cell(pos, t, charred, 0.003 + far * 4e-6));
            });
            if (cells.isEmpty()) return;
            Mesh mesh = new Mesh();
            Vec3 origin = draw.camera();
            for (Cell c : cells.values()) for (Direction d : Direction.values()) {
                BlockPos next = c.pos.relative(d);
                if (!mc.level.getBlockState(next).isSolidRender(mc.level, next)) face(mesh, origin, cells, c, d);
            }
            if (mesh.vertices() > 0) draw.shaderMesh("gdynworld:heat", mesh, origin, Shaders.sphere(1));
        }

        private static void face(Mesh mesh, Vec3 origin, Long2ObjectOpenHashMap<Cell> cells, Cell c, Direction d) {
            boolean flat = d.getAxis() == Direction.Axis.Y;
            Direction u = flat ? Direction.EAST : Direction.UP, v = flat ? Direction.SOUTH : d.getClockWise();
            Vec3 m = Vec3.atCenterOf(c.pos).add(Vec3.atLowerCornerOf(d.getNormal()).scale(0.5 + c.off));
            Vec3[] at = new Vec3[9];
            int[] color = new int[9];
            boolean any = false;
            for (int i = 0; i < 9; i++) {
                int a = i % 3 - 1, b = i / 3 - 1;
                at[i] = ClientPhysics.place(c.pos, m.add(Vec3.atLowerCornerOf(u.getNormal()).scale(a * 0.5)).add(Vec3.atLowerCornerOf(v.getNormal()).scale(b * 0.5))).subtract(origin);
                float t = c.t, k = c.charred;
                int n = 1;
                for (int j = 1; j < 4; j++) {
                    int x = (j & 1) * a, y = (j >> 1) * b;
                    if ((j & 1) != 0 && a == 0 || (j >> 1) != 0 && b == 0) continue;
                    Cell o = cells.get(c.pos.relative(u, x).relative(v, y).asLong());
                    t += o == null ? c.t * 0.55F : o.t;   // 旁边没热的那头暗下去
                    k += o == null ? c.charred : o.charred;
                    n++;
                }
                t /= n;
                k /= n;
                any |= t > SHOWN || k > 0.02;
                color[i] = Math.clamp((int) (t / HOTTEST * 255), 1, 255) << 24 | (int) (Math.min(1, k) * 255) << 16 | 0xFF;
            }
            if (!any) return;
            // 花纹跟着方块走：每一格从不同的地方取
            int seed = (int) (c.pos.asLong() * 31 + d.ordinal() * 7 & 63);
            for (int q = 0; q < 4; q++) {
                int i = q % 2 + q / 2 * 3;
                for (int k : new int[]{0, 1, 4, 0, 4, 3}) mesh.vertex(at[i + k].x, at[i + k].y, at[i + k].z, seed + (i + k) % 3 * 0.5, seed * 3 % 64 + (i + k) / 3 * 0.5, color[i + k]);
            }
        }

        @Override public void tick() {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null || !SMOKE.get(this)) return;
            var random = mc.level.random;
            ClientPhysics.heat((pos, t, charred) -> {
                boolean burns = charred > 0;
                if (!burns && t < 200 || random.nextInt(burns ? 5 : 40) != 0) return;
                Vec3 p = ClientPhysics.place(pos, new Vec3(pos.getX() + random.nextDouble(), pos.getY() + 1.05, pos.getZ() + random.nextDouble()));
                if (p.distanceToSqr(mc.player.position()) > FAR * FAR) return;
                mc.level.addParticle(burns && t > 300 && random.nextInt(3) != 0 ? ParticleTypes.FLAME : burns ? ParticleTypes.LARGE_SMOKE : ParticleTypes.SMOKE, p.x, p.y, p.z, 0, 0.03, 0);
            });
        }
    }
}
