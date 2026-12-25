package core;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.Physics;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.render.GpuStream;
import com.gaodynasty.gdynworld.api.render.SceneLights;
import com.gaodynasty.gdynworld.api.script.Explosions;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.Update;
import com.gaodynasty.gdynworld.api.script.client.ClientCamera;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientSound;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 爆炸和战损的样子。原版的 TNT、苦力怕和 {@link Explosions} 都算。
 * <ul>
 *   <li>闪一下：正对着、没挡住才晃眼。冲击波按音速过来，到了才震屏。</li>
 *   <li>船身被打碎、炸烂的地方接着冒烟起火（要开 {@link PhysicsRule#SCARS}）。</li>
 *   <li>热浪：弹坑、着火的地方，火堆和岩浆上面（最后这个默认关）。</li>
 * </ul>
 * 只有画面，不改伤害。
 */
@Script(defaultOn = true)
public final class BasicBlasts extends RuleScript {
    static final String BLAST = "lordera:blast", SCAR = "lordera:scar";
    /** 一个物体、一个世界最多几处在冒烟。 */
    private static final int PER_BODY = 4, PER_LEVEL = 24;

    /** 哪个物体身上哪一格，在冒烟。 */
    private record Scar(int id, RigidBody body, BlockPiece piece, BlockPos cell, boolean fire, int until) {}

    private final List<Scar> scars = new ArrayList<>();
    private int next = 1;

    @Override
    public void onAttach(MinecraftServer server) {
        own(Explosions.BLAST.on(b -> ScriptEvents.of(BLAST).vec("pos", b.center()).num("radius", b.radius()).vec("wind", Physics.wind(b.level(), b.center().add(0, b.radius(), 0))).near(b.level(), b.center(), 260)));
        own(Damages.WORN.on(this::hurt));
    }

    private void hurt(Damages.Worn w) {
        if (w.after() < 1 || !PhysicsRule.SCARS.on() || scars.size() >= PER_LEVEL || w.level().random.nextInt(3) != 0) return;
        BlockPiece piece = BlockPiece.of(w.level(), w.pos());
        if (piece == null) return;
        RigidBody body = piece.body();
        if (scars.stream().filter(s -> s.body == body).count() >= PER_BODY) return;
        // 碎掉的那格已经没了，烟从旁边还在的那格冒
        BlockPos hole = piece.cell(w.pos());
        for (Direction d : Direction.values()) {
            BlockPos c = hole.relative(d);
            BlockState s = piece.get(c);
            if (s.isAir()) continue;
            var random = w.level().random;
            boolean fire = w.state().ignitedByLava() || s.ignitedByLava();
            Scar scar = new Scar(next++, body, piece, c.immutable(), fire, w.level().getServer().getTickCount() + 300 + random.nextInt(300));
            scars.add(scar);
            tell(scar);
            return;
        }
    }

    private static void tell(Scar s) {
        Vec3 at = s.piece.world(s.cell);
        ScriptEvents.of(SCAR).integer("id", s.id).integer("body", s.body.syncId()).vec("at", s.body.pose().local(at)).bool("fire", s.fire).near(s.body.level(), at, 96);
    }

    /** 走近的人、重载过脚本的人也要看见，所以隔两秒说一遍；没再说的客户端自己灭掉。 */
    @Update(interval = 40)
    public void smoulder(MinecraftServer server) {
        int now = server.getTickCount();
        scars.removeIf(s -> now > s.until || !s.body.active() || s.piece.get(s.cell).isAir() || !s.body.level().getFluidState(BlockPos.containing(s.piece.world(s.cell))).isEmpty());
        scars.forEach(BasicBlasts::tell);
    }

    public static final class Client extends ClientScript {
        static final Param<Double> FLASH = Param.decimal("flash", 1).range(0, 1).step(0.1).label("param.gdynworld.blasts.flash");
        static final Param<Double> SHAKE = Param.decimal("shake", 1).range(0, 2).step(0.1).label("param.gdynworld.blasts.shake");
        static final Param<Double> SMOKE = Param.decimal("smoke", 1).range(0, 2).step(0.25).label("param.gdynworld.blasts.smoke");
        static final Param<Double> EARS = Param.decimal("ears", 1).range(0, 1).step(0.1).label("param.gdynworld.blasts.ears");
        static final Param<Boolean> HAZE = Param.bool("haze", true).label("param.gdynworld.blasts.haze");
        static final Param<Boolean> FIRES = Param.bool("fires", false).label("param.gdynworld.blasts.fires");
        static final Param<Double> PLUME = Param.decimal("plume", 1).range(0, 2).step(0.25).label("param.gdynworld.blasts.plume");
        /** 冲击波跑多快，格/秒。 */
        private static final double SOUND = 340;

        private record Wave(double due, double degrees, double seconds) {}
        private record Glare(Vec3 at, double from, float power, float range) {}
        /** 一团烟，位置和速度都在显卡上算。 */
        private record Plume(GpuStream stream, Vec3 at, double from, double seconds, Vector4f control) {}
        private static final class Smoke {
            int body, seen;
            Vec3 at, was;
            boolean fire;
            long haze;
        }

        private final List<Wave> waves = new ArrayList<>();
        private final List<Glare> glares = new ArrayList<>();
        private final List<Plume> plumes = new ArrayList<>();
        private final Map<Integer, Smoke> smokes = new LinkedHashMap<>();
        private final Map<BlockPos, long[]> hot = new LinkedHashMap<>();
        private float flash;
        private double flashed;
        private int tick;

        private static double now() {
            return System.nanoTime() / 1e9;
        }

        @Override public void init() {
            ClientEvents.on(BLAST, e -> {
                blast(e.vec("pos"), e.num("radius"));
                if (PLUME.get(this) > 0) plume(e.vec("pos"), (float) e.num("radius"), e.vec("wind"));
            });
            ClientEvents.on(SCAR, e -> {
                Smoke s = smokes.computeIfAbsent(e.integer("id"), i -> new Smoke());
                s.body = e.integer("body");
                s.at = e.vec("at");
                s.fire = e.bool("fire");
                s.seen = tick;
            });
        }

        @Override public void close() {
            smokes.values().forEach(Client::cool);
            hot.values().forEach(h -> ClientShaders.stop(h[0]));
            clearPlumes();
        }

        private void clearPlumes() {
            plumes.forEach(p -> p.stream.close());
            plumes.clear();
        }

        /** 一次爆炸的烟：先冲开，再往上翻，慢下来以后跟着风走。最多三团，再炸就换掉最老的。 */
        private void plume(Vec3 at, float radius, Vec3 wind) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || radius < 1.5F || mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(at) > 160 * 160) return;
            if (plumes.size() >= 3) plumes.remove(0).stream.close();
            BlockPos above = BlockPos.containing(at.add(0, 1, 0));
            float sky = mc.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, above) / 15F * mc.level.getSkyDarken(1);
            float light = Math.max(0.08F, Math.max(sky, mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, above) / 15F * 0.6F));
            int count = (int) Math.clamp(60 * radius * PLUME.get(this), 40, 700);
            var stream = GpuStream.mesh(count, new Mesh().quad(new Vec3(-1, -1, 0), new Vec3(1, -1, 0), new Vec3(1, 1, 0), new Vec3(-1, 1, 0), -1), false, SMOKE_UPDATE, SMOKE_VERTEX, SMOKE_SHADE);
            stream.inputs(new float[]{Math.min(radius, 16), mc.level.random.nextFloat() * 100, light, 0}, 1);
            plumes.add(new Plume(stream, at, now(), 5 + Math.min(6, radius * 0.6), new Vector4f((float) wind.x, (float) wind.y, (float) wind.z, light)));
        }

        private static final String SMOKE_UPDATE = """
                #moj_import <gdynworld:stream_environment.glsl>
                float rnd(float v) { return fract(sin(v * 37.23 + StreamData[0].y) * 1345.17); }
                void update(inout vec4 a, inout vec4 b) {
                    float i = float(gl_VertexID) + 1.0, r = StreamData[0].x;
                    if (b.w == 0.0) {
                        float y = rnd(i) * 1.5 - 0.5, w = 6.2831853 * rnd(i + 0.31), h = sqrt(max(0.0, 1.0 - y * y));
                        vec3 n = vec3(h * cos(w), y, h * sin(w));
                        a = vec4(n * r * 0.12, 0.0);
                        a.y = max(a.y, 0.05);
                        b = vec4(n * r * (1.2 + 3.2 * rnd(i + 0.77)), 3.0 + r * 0.35 + 2.0 * rnd(i + 0.13));
                        b.y += r * 0.5;
                    }
                    if (a.w >= b.w) return;
                    a.w += Dt;
                    float t = a.w;
                    // 热的时候往上顶，凉了就跟着风
                    vec3 air = Control.xyz + vec3(sin(a.y * 0.9 + i) * 0.35, 1.9 * exp(-t * 0.45) + 0.15, cos(a.y * 0.8 + i * 1.7) * 0.35);
                    b.xyz += (air - b.xyz) * (1.0 - exp(-Dt * mix(4.5, 1.6, clamp(t, 0.0, 1.0))));
                    for (int k = 0; k < 3; k++) {
                        vec3 next = a.xyz;
                        next[k] += b[k] * Dt;
                        if (worldCell(next).solid) b[k] *= -0.2;
                        else a[k] = next[k];
                    }
                }
                """;
        private static final String SMOKE_VERTEX = """
                out vec4 Puff;
                float rnd(float v) { return fract(sin(v * 91.7) * 2745.31); }
                void vertex(vec4 a, vec4 b, vec3 position, vec2 uv, vec4 color) {
                    float i = float(gl_InstanceID), age = clamp(a.w / max(b.w, 0.01), 0.0, 1.0);
                    float size = (0.35 + 0.65 * rnd(i)) * (0.6 + 2.6 * sqrt(age)) * clamp(b.w * 0.22, 0.6, 2.2);
                    float turn = rnd(i + 5.0) * 6.28 + a.w * (rnd(i + 9.0) - 0.5) * 0.8;
                    gl_Position = ViewProjection * vec4(Origin + a.xyz, 1.0);
                    vec2 scale = vec2(length(vec3(ViewProjection[0][0], ViewProjection[1][0], ViewProjection[2][0])), length(vec3(ViewProjection[0][1], ViewProjection[1][1], ViewProjection[2][1])));
                    gl_Position.xy += mat2(cos(turn), sin(turn), -sin(turn), cos(turn)) * position.xy * size * scale;
                    // 刚炸开的时候里面还是火
                    float fire = exp(-a.w * (2.2 + 2.0 * rnd(i + 3.0)));
                    vec3 soot = vec3(mix(0.16, 0.42, age)) * (0.7 + 0.5 * rnd(i + 2.0)) * Control.w;
                    Tint = vec4(soot, b.w <= 0.0 || a.w >= b.w ? 0.0 : 0.55 * smoothstep(0.0, 0.03, age) * pow(1.0 - age, 1.4));
                    Puff = vec4(position.xy, rnd(i + 7.0), fire);
                }
                """;
        private static final String SMOKE_SHADE = """
                #moj_import <gdynworld:stream_depth.glsl>
                in vec4 Puff;
                float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
                float noise(vec2 p) {
                    vec2 i = floor(p), f = fract(p);
                    f = f * f * (3.0 - 2.0 * f);
                    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
                }
                vec4 shade(vec4 tint, vec2 uv) {
                    vec2 p = Puff.xy;
                    float n = noise(p * 2.2 + Puff.z * 50.0) * 0.6 + noise(p * 5.0 + Puff.z * 90.0) * 0.4;
                    float body = smoothstep(1.0, 0.25, length(p) + (n - 0.5) * 0.7) * tint.a * clamp(streamGap() * 1.2, 0.0, 1.0);
                    if (body < 0.004) discard;
                    vec3 c = tint.rgb * (0.75 + 0.5 * n);
                    c = mix(c, mix(vec3(0.75, 0.16, 0.03), vec3(1.6, 1.05, 0.5), Puff.w) , clamp(Puff.w * 1.3 * n, 0.0, 1.0));
                    return vec4(c, body);
                }
                """;

        private static void cool(Smoke s) {
            if (s.haze != 0) ClientShaders.stop(s.haze);
            s.haze = 0;
        }

        private void blast(Vec3 at, double radius) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) return;
            var camera = mc.gameRenderer.getMainCamera();
            Vec3 eye = camera.getPosition(), way = at.subtract(eye);
            double far = Math.max(0.5, way.length());
            ClientSound.at("gdynworld:blast", at, Map.of("radius", (float) radius));
            double ears = Math.clamp((radius * 1.5 - far) / radius, 0, 1) * EARS.get(this);
            if (ears > 0.1 && radius >= 2.5) {
                ClientSound.play("gdynworld:ear_ring", ears, 1);
                ClientSound.hold("lordera:ears", "world", 1 - 0.6 * ears, 1 - 0.8 * ears, 1.2 + ears * 1.5);
            }
            glares.add(new Glare(at.add(0, 0.5, 0), now(), (float) Math.min(4, 1 + radius * 0.4), (float) Math.min(48, radius * 6)));
            ClientShaders.at(at.add(0, radius * 0.25, 0), "gdynworld:blast_core", Shaders.billboard(radius * 0.9).seconds(0.35 + radius * 0.02));
            waves.add(new Wave(now() + far / SOUND, Math.min(6, radius * radius / far * 0.8), Math.min(1.2, 0.25 + radius * 0.08)));
            if (HAZE.get(this) && far < 96) {
                ClientShaders.at(at.add(0, radius * 0.3, 0), "gdynworld:shock_distort", Shaders.billboard(radius * 2.2).seconds(0.45).param(0, 24));
                ClientShaders.at(at.add(0, radius * 0.4, 0), "gdynworld:heat_haze", Shaders.billboard(radius * 0.9).seconds(5).param(0, 5));
            }
            double look = far < radius ? 1 : new Vec3(camera.getLookVector()).dot(way.scale(1 / far));
            boolean open = far < radius || mc.level.clip(new ClipContext(eye, at.add(0, 0.5, 0), ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
            double seen = Math.clamp((look - 0.2) / 0.8, 0, 1) * (open ? 1 : 0.1);
            float strong = (float) (Math.clamp(radius * 1.6 / far, 0, 0.85) * seen * FLASH.get(this) * (mc.options.hideLightningFlash().get() ? 0.15 : 1));
            if (strong > glow() && strong > 0.03) {
                flash = strong;
                flashed = now();
            }
        }

        /** 还剩多亮。先亮一瞬，再很快退下去。 */
        private float glow() {
            double t = now() - flashed;
            return t > 1 ? 0 : (float) (flash * Math.exp(-Math.max(0, t - 0.05) * 7));
        }

        @Override public void renderHud(GuiGraphics g, float partial) {
            float a = glow();
            if (a > 0.01F) g.fill(0, 0, g.guiWidth(), g.guiHeight(), (int) (a * 255) << 24 | 0xFFF4E0);
            // 晃过之后眼睛要缓一下，稍微暗一点
            double t = now() - flashed;
            float dim = t < 0.35 || t > 1.6 ? 0 : (float) (flash * 0.35 * Math.sin((t - 0.35) / 1.25 * Math.PI));
            if (dim > 0.01F) g.fill(0, 0, g.guiWidth(), g.guiHeight(), (int) (dim * 255) << 24);
        }

        @Override public void tick() {
            tick++;
            var mc = Minecraft.getInstance();
            if (mc.level == null) {
                clearPlumes();
                waves.clear();
                glares.clear();
                smokes.clear();
                hot.clear();
                return;
            }
            double now = now();
            waves.removeIf(w -> {
                if (now < w.due) return false;
                if (w.degrees * SHAKE.get(this) > 0.05) ClientCamera.shake(w.degrees * SHAKE.get(this), w.seconds);
                return true;
            });
            glares.removeIf(l -> now - l.from > 0.6);
            smoulder(mc);
            if (tick % 4 == 0) fires(mc);
        }

        private void smoulder(Minecraft mc) {
            double much = SMOKE.get(this);
            var random = mc.level.random;
            for (Iterator<Smoke> it = smokes.values().iterator(); it.hasNext(); ) {
                Smoke s = it.next();
                Colliders.Pose pose = ClientPhysics.pose(s.body, 1);
                if (pose == null || tick - s.seen > 60) {
                    cool(s);
                    it.remove();
                    continue;
                }
                Vec3 at = pose.world(s.at), v = s.was == null ? Vec3.ZERO : at.subtract(s.was);
                s.was = at;
                if (v.lengthSqr() > 16) v = Vec3.ZERO;
                // 跑得快的时候一刻走好几格，烟沿路补上才连得起来
                int n = (int) Math.min(6, 1 + v.length() * 1.5);
                for (int i = 0; i < n; i++) if (random.nextFloat() < much * 0.6) {
                    Vec3 p = at.subtract(v.scale((i + random.nextDouble()) / n)).add(random.nextGaussian() * 0.2, 0.4, random.nextGaussian() * 0.2);
                    mc.level.addParticle(ParticleTypes.LARGE_SMOKE, true, p.x, p.y, p.z, v.x * 0.15, 0.05, v.z * 0.15);
                    if (i == 0 && random.nextInt(3) == 0) mc.level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, p.x, p.y, p.z, v.x * 0.1, 0.06, v.z * 0.1);
                }
                if (s.fire && random.nextFloat() < much) {
                    mc.level.addParticle(ParticleTypes.FLAME, true, at.x + random.nextGaussian() * 0.25, at.y + 0.5, at.z + random.nextGaussian() * 0.25, v.x * 0.6, 0.03, v.z * 0.6);
                    if (random.nextInt(6) == 0) mc.level.addParticle(ParticleTypes.LAVA, at.x, at.y + 0.5, at.z, 0, 0, 0);
                }
            }
        }

        /** 附近的火堆、岩浆。和原版冒粒子一样随便抽几格看，抽中的留几秒。 */
        private void fires(Minecraft mc) {
            hot.entrySet().removeIf(e -> {
                boolean over = tick > e.getValue()[1] || !FIRES.get(this);
                if (over) ClientShaders.stop(e.getValue()[0]);
                return over;
            });
            if (!FIRES.get(this) || mc.player == null) return;
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            var random = mc.level.random;
            for (int i = 0; i < 400; i++) {
                p.set(mc.player.getX() + random.nextInt(25) - 12, mc.player.getY() + random.nextInt(13) - 6, mc.player.getZ() + random.nextInt(25) - 12);
                BlockState s = mc.level.getBlockState(p);
                boolean burns = s.is(BlockTags.FIRE) || s.is(Blocks.LAVA) || s.is(BlockTags.CAMPFIRES) && s.getValue(net.minecraft.world.level.block.CampfireBlock.LIT) || s.is(Blocks.MAGMA_BLOCK);
                if (!burns || !mc.level.getBlockState(p.above()).isAir()) continue;
                BlockPos key = new BlockPos(p.getX() >> 1, p.getY(), p.getZ() >> 1);   // 一片岩浆不用每格都来一个
                long[] h = hot.get(key);
                if (h != null) h[1] = tick + 100;
                else if (hot.size() < 12) hot.put(key, new long[]{ClientShaders.at(Vec3.atCenterOf(p).add(0, 0.9, 0), "gdynworld:heat_haze", Shaders.billboard(1).loop().param(0, 3)), tick + 100});
            }
        }

        @Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
            double now = now();
            if (stage == WorldDraw.Stage.WEATHER) {   // 原版的云画完以后，不然云会盖在烟上
                plumes.removeIf(p -> {
                    if (now - p.from < p.seconds) return false;
                    p.stream.close();
                    return true;
                });
                Vec3 eye = draw.camera();
                plumes.stream().sorted(java.util.Comparator.comparingDouble((Plume p) -> -p.at.distanceToSqr(eye)))
                        .forEach(p -> p.stream.draw(draw, p.at, now - p.from, p.control));
            }
            if (stage != WorldDraw.Stage.ENTITIES) return;
            for (int i = 0; i < glares.size(); i++) {
                Glare l = glares.get(i);
                float left = (float) Math.max(0, 1 - (now - l.from) / 0.6);
                SceneLights.glow(3L << 61 | i, l.at, 0xFFC070, l.power * left * left, l.range);
            }
            int i = 0;
            for (Smoke s : smokes.values()) {
                if (!s.fire) continue;
                Colliders.Pose pose = ClientPhysics.pose(s.body, draw.partialTick());
                if (pose != null) SceneLights.glow(3L << 61 | 1000 + i++, pose.world(s.at).add(0, 0.6, 0), 0xFF9040, (float) (0.6 + 0.1 * Math.sin(now * 13 + i)), 7);
            }
        }
    }
}
