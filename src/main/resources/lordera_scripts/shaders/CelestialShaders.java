package core.shaders;

import com.gaodynasty.gdynworld.api.render.GpuResources;
import com.gaodynasty.gdynworld.api.render.ObjectLayers;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.gaodynasty.gdynworld.api.render.RenderViews;
import com.gaodynasty.gdynworld.api.render.SceneLights;
import com.gaodynasty.gdynworld.api.render.ShaderPacks;
import com.gaodynasty.gdynworld.api.render.SkyState;
import com.gaodynasty.gdynworld.api.render.SpatialData;
import com.gaodynasty.gdynworld.api.render.TerrainLayers;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AzaleaBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.KelpPlantBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MangrovePropaguleBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.SeagrassBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 内置光影「天穹」：默认关，在 Esc → 领主纪元设置 → 光影与视觉 里开。
 * <p>怎么画：地形和实体先只交底色、法线、光照等级（{@link TerrainLayers}、{@link ObjectLayers}），不透明的都画完后一次算光照和天空，
 * 水和玻璃接着按同一套光画，最后泛光、体积光、压进屏幕范围。三级阴影用 {@link RenderViews}，船身、弯了的甲板、箱子也在里面。
 * <p>三档只差采样次数、分辨率和开不开反射。画面跟不上时（开了自动画质）只减采样次数，不重装、不重建区块。
 */
@Script(defaultOn = true)
public final class CelestialShaders extends RuleScript {

    public static final class Client extends ClientScript {
        private static final String PACK = "core:celestial";
        private static final Set<String> TALL = Set.of("minecraft:tall_grass", "minecraft:large_fern", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush", "minecraft:peony");
        private static final float[] CASCADES = {16, 48, 128};
        /** 太阳轨道往南偏一点，朝南朝北的墙才有明暗。 */
        private static final double TILT = Math.toRadians(24);

        static final Param<Boolean> ENABLED = Param.bool("enabled", false).label("param.gdynworld.celestial.enabled");
        static final Param<Integer> QUALITY = Param.integer("quality", 1).range(0, 2).label("param.gdynworld.celestial.quality");
        static final Param<Boolean> SHADOWS = Param.bool("shadows", true).label("param.gdynworld.celestial.shadows");
        static final Param<Boolean> CLOUDS = Param.bool("clouds", true).label("param.gdynworld.celestial.clouds");
        static final Param<Boolean> WIND = Param.bool("wind", true).label("param.gdynworld.celestial.wind");
        static final Param<Boolean> TRACE = Param.bool("trace", true).label("param.gdynworld.celestial.trace");
        static final Param<Boolean> BLOOM = Param.bool("bloom", true).label("param.gdynworld.celestial.bloom");
        static final Param<Boolean> RAYS = Param.bool("rays", true).label("param.gdynworld.celestial.rays");
        static final Param<Boolean> AO = Param.bool("ao", true).label("param.gdynworld.celestial.ao");
        static final Param<Boolean> REFLECTIONS = Param.bool("reflections", true).label("param.gdynworld.celestial.reflections");

        private final List<RenderHooks.Binding> views = new ArrayList<>();
        private final List<Long> posts = new ArrayList<>();
        private long ao, trace, light, mirror, rays, tone;
        private Voxels voxels;
        private RenderHooks.Binding painter;
        private int frame;
        private boolean installed;
        private int built = -1;
        // 这一帧的环境，地形通道和后处理读同一份
        private float[] sunWay = {0, 1, 0}, lightDir = {0, 1, 0, 1}, sky = new float[4], cascade = new float[4], wind = new float[4];
        private double seconds;
        private long frameAt, lessSince;
        private int less, lessWant;
        private float traced, clock, thick, water, least, flat;

        @Override
        public void init() {
            ShaderPacks.enable(PACK, ENABLED.get(this));   // 先定开关再登记，关着时一刻都不装
            ShaderPacks.define(PACK).requires(RenderSupport.Feature.TERRAIN_LAYERS, RenderSupport.Feature.OBJECT_LAYERS).setup(this::install).register();
            tick();
        }

        @Override
        public void tick() {
            boolean want = ENABLED.get(this);
            if (want == (ShaderPacks.state(PACK) == ShaderPacks.State.DISABLED)) ShaderPacks.enable(PACK, want);
            if (!installed) return;
            int now = QUALITY.get(this) | (SHADOWS.get(this) ? 4 : 0) | (BLOOM.get(this) ? 8 : 0) | (RAYS.get(this) ? 16 : 0) | (AO.get(this) ? 32 : 0)
                    | (REFLECTIONS.get(this) ? 64 : 0) | (TRACE.get(this) ? 256 : 0) | (RenderViews.unavailable() == null ? 128 : 0);
            if (now != built) {
                built = now;
                passes();
            }
            if (voxels != null) voxels.nearest();
        }

        /** 换方块网格的东西只在开和关时装一次，换档、关某一项不重建区块。 */
        private void install(ShaderPacks.Context context) {
            context.onTeardown(this::drop);
            List<String> grass = new ArrayList<>(), leaves = new ArrayList<>(), weed = new ArrayList<>(), glow = new ArrayList<>(), crop = new ArrayList<>(), tall = new ArrayList<>();
            // 按方块的种类认，别的模组的也算；摆动的只挑整株在一格里的
            for (Block b : BuiltInRegistries.BLOCK) {
                String id = BuiltInRegistries.BLOCK.getKey(b).toString();
                BlockState s = b.defaultBlockState();
                if (b instanceof LiquidBlock) continue;
                if (b instanceof LeavesBlock) leaves.add(id);
                else if (b instanceof SeagrassBlock || b instanceof KelpBlock || b instanceof KelpPlantBlock) weed.add(id);
                else if (b instanceof CropBlock || b instanceof StemBlock || b instanceof NetherWartBlock) crop.add(id);
                else if (TALL.contains(id)) tall.add(id);
                else if (b instanceof BushBlock && !(b instanceof DoublePlantBlock || b instanceof WaterlilyBlock || b instanceof PinkPetalsBlock
                        || b instanceof AzaleaBlock || b instanceof MangrovePropaguleBlock)) grass.add(id);
                else if (!(b instanceof VineBlock) && brightest(b) >= 7 || b instanceof BaseFireBlock) glow.add(id);
            }
            TerrainLayers.material("core:grass", grass, List.of());
            TerrainLayers.material("core:leaves", leaves, List.of());
            TerrainLayers.material("core:weed", weed, List.of());
            TerrainLayers.material("core:crop", crop, List.of());
            // 两格高的草和花：下半截、上半截弯多少不一样，按贴图分
            TerrainLayers.material("core:stalk", tall, List.of());
            TerrainLayers.faceMaterial("core:stalk_top", tall, Set.of(), tall.stream().map(i -> i.replace(":", ":block/") + "_top").toList());
            TerrainLayers.material("core:glow", glow, List.of("minecraft:lava"));
            TerrainLayers.material("core:water", List.of(), List.of("minecraft:water"));
            TerrainLayers.waterlogged("core:water_in_block", List.of("minecraft:water"));
            for (var layer : List.of(TerrainLayers.Layer.SOLID, TerrainLayers.Layer.CUTOUT_MIPPED, TerrainLayers.Layer.CUTOUT)) {
                TerrainLayers.pass(layer).shader("gdynworld:celestial/terrain")
                        .output("celestial_normal", TerrainLayers.Format.RGBA16F)
                        .output("celestial_light", TerrainLayers.Format.RGBA8)
                        .uniform("Ids", () -> new float[]{id("grass"), id("leaves"), id("weed"), id("glow")})
                        .uniform("Tall", () -> new float[]{id("crop"), id("stalk"), id("stalk_top"), 0})
                        .uniform("CameraLocal", Client::local)
                        .uniform("Wind", () -> wind)
                        .uniform("Flat", () -> new float[]{flat})
                        .uniform("Soft", () -> new float[]{traced * 0.65F, Voxels.SIGHT})
                        .uniform("Cutoff", layer == TerrainLayers.Layer.SOLID ? 0 : layer == TerrainLayers.Layer.CUTOUT ? 0.1F : 0.5F)
                        .install();
            }
            TerrainLayers.far("celestial_normal", "celestial_light");
            TerrainLayers.pass(TerrainLayers.Layer.TRANSLUCENT).shader("gdynworld:celestial/water")
                    .output("celestial_water", TerrainLayers.Format.RGBA16F)
                    .uniform("WaterIds", () -> new float[]{id("water"), id("water_in_block"), 1 + sky[0] * 0.8F, 0})
                    .uniform("Flat", () -> new float[]{flat})
                    .uniform("SunWay", () -> sunWay).uniform("LightDir", () -> lightDir).uniform("SkyInfo", () -> sky)
                    .uniform("CascadeSize", () -> cascade).uniform("Clock", () -> new float[]{clock})
                    .uniform("ThickFog", () -> new float[]{thick}).uniform("UnderWater", () -> new float[]{water}).uniform("Least", () -> new float[]{least})
                    .uniform("CameraPos", Client::camera).uniform("CameraLocal", Client::local)
                    .install();
            ObjectLayers.pass().shader("gdynworld:celestial/object")
                    .output("celestial_albedo", TerrainLayers.Format.RGBA8)
                    .output("celestial_object", TerrainLayers.Format.RGBA8)
                    .maxDistance(96).budget(512)
                    .install();
            RenderHooks.CLOUDS.on((frame, draw) -> false);
            painter = SceneLights.paint();
            SceneLights.batch(Voxels.LAMPS).set(List.of());   // 灯的表一直在，没有灯也不会少绑一张
            installed = true;
            built = -1;
        }

        private static float id(String name) {
            return TerrainLayers.materialIndex("core:" + name);
        }

        private static int brightest(Block b) {
            int most = 0;
            for (BlockState s : b.getStateDefinition().getPossibleStates()) most = Math.max(most, s.getLightEmission(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            return most;
        }

        private void drop() {
            installed = false;
            stop();
            if (painter != null) painter.close();
            painter = null;
            SceneLights.batch(Voxels.LAMPS).close();
        }

        private void stop() {
            for (long h : posts) ClientShaders.stop(h);
            posts.clear();
            for (var v : views) v.close();
            views.clear();
            ao = trace = light = mirror = rays = tone = 0;
            if (voxels != null) voxels.free();
            voxels = null;
        }

        @Override
        public void close() {
            drop();
        }

        /** 阴影图和后处理：换档时重新装，不碰区块。 */
        private void passes() {
            stop();
            int q = QUALITY.get(this);
            if ((built & (4 | 128)) == (4 | 128)) {
                int size = q == 0 ? 768 : q == 1 ? 1024 : 1536;
                for (int i = 0; i < (q == 0 ? 2 : 3); i++) {
                    views.add(RenderViews.view(PACK + "_" + i).orthographic(this::towardLight, CASCADES[i] * (q == 0 ? 1.4F : 1))
                            .resolution(size).atlas("core:celestial_shadows", size * 2, (i & 1) * size, (i >> 1) * size)
                            .every(q == 0 ? i + 2 : 1 << i).terrainShader("gdynworld:celestial/terrain").publish("Cascade" + i).install());
                }
            }
            boolean corners = AO.get(this) && q > 0;
            if (corners) ao = post("ao", 10, 100, Shaders.screen().texture("@output", "celestial_ao").uniform("TargetSpec", 0.5F, 0.5F, 3)
                    .texture("@input:NormalSampler", "terrain:celestial_normal"));
            var look = surface();
            if (corners) look.texture("@input:AoSampler", "celestial_ao");
            if (TRACE.get(this) && q > 0) {
                voxels = new Voxels();
                trace = post("trace", 10, 101, surface().texture("@output", "celestial_gi").texture("@history:HistorySampler", "celestial_gi")
                        .uniform("TargetSpec", 0.5F, 0.5F, 2).uniform("TemporalInput", 1));
                for (int i = 0; i < 3; i++) post("smooth", 10, 102 + i, surface().texture("@output", "celestial_smooth" + i)
                        .texture("@input:GiSampler", i == 0 ? "celestial_gi" : "celestial_smooth" + (i - 1)).uniform("TargetSpec", 0.5F, 0.5F, 2).uniform("Effect", 1 << i, 0, 0, 0));
                look.texture("@input:GiSampler", "celestial_smooth2");
            }
            light = post("light", 10, 110, look);
            if (q == 2 && REFLECTIONS.get(this)) mirror = post("mirror", 5, 100, Shaders.screen().texture("@input:WaterSampler", "terrain:celestial_water"));
            boolean beams = RAYS.get(this) && q > 0 && !views.isEmpty();
            if (beams) rays = post("rays", 9, 90, Shaders.screen().texture("@output", "celestial_rays").uniform("TargetSpec", 0.5F, 0.5F, 2));
            look = Shaders.screen();
            if (beams) look.texture("@input:RaysSampler", "celestial_rays");
            if (BLOOM.get(this)) for (int i = 1; i <= 4; i++) {
                float scale = 1F / (1 << i);
                post("down", 9, 100 + i, source(i).texture("@output", "celestial_bloom" + i).uniform("TargetSpec", scale, scale, 2).uniform("Effect", i == 1 ? 1 : 0, 0, 0, 0));
                look.texture("@input:Bloom" + i + "Sampler", "celestial_bloom" + i);
            }
            tone = post("tone", 9, 300, look);
        }

        private static Shaders.Look surface() {
            return Shaders.screen().texture("@input:NormalSampler", "terrain:celestial_normal").texture("@input:LightSampler", "terrain:celestial_light")
                    .texture("@input:ObjectSampler", "object:celestial_object").texture("@input:ObjectAlbedoSampler", "object:celestial_albedo");
        }

        private static Shaders.Look source(int i) {
            return i == 1 ? Shaders.screen() : Shaders.screen().texture("@input:SourceSampler", "celestial_bloom" + (i - 1));
        }

        private long post(String shader, int stage, int order, Shaders.Look look) {
            long h = ClientShaders.screen("gdynworld:celestial/" + shader, look.loop().uniform("WorldPost", 1).uniform("PostStage", stage).uniform("PostOrder", order));
            posts.add(h);
            return h;
        }

        /** 每帧画地形之前：算这一帧的太阳、天气、风，交给每个通道。 */
        @Override
        public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
            if (stage != WorldDraw.Stage.SKY || !installed) return;
            var mc = Minecraft.getInstance();
            SkyState s = SkyState.current();
            if (s == null) return;
            int kind = s.effects() == SkyState.Effects.END ? 2 : s.effects() == SkyState.Effects.OVERWORLD ? 0 : 1;
            // 自己的钟：游戏刻每秒被服务端纠正一次，会一顿一顿的；从 0 开始数，单精度也够细
            long now = System.nanoTime();
            if (!mc.isPaused()) seconds = (seconds + Math.min(0.25, (now - frameAt) / 1e9)) % 32768;
            frameAt = now;
            clock = (float) seconds;
            double x = s.sun().x, y = s.sun().y;
            sunWay = new float[]{(float) x, (float) (y * Math.cos(TILT)), (float) (y * Math.sin(TILT))};
            boolean day = sunWay[1] > 0;
            float side = day ? 1 : -1, up = Math.abs(sunWay[1]);
            lightDir = new float[]{sunWay[0] * side, sunWay[1] * side, sunWay[2] * side, kind == 0 ? Mth.clamp((up - 0.02F) * 9, 0, 1) : 0};
            sky = new float[]{s.rain(), s.thunder(), mc.level.dimensionType().moonPhase(mc.level.getDayTime()) == 4 ? 0.12F : 0.2F + 0.8F * mc.level.getMoonBrightness(), kind};
            var p = mc.player;
            boolean blind = p != null && (p.hasEffect(MobEffects.BLINDNESS) || p.hasEffect(MobEffects.DARKNESS));
            water = s.mediumCode() == 1 ? 1 : 0;
            thick = blind || s.mediumCode() != 0 || s.effects() == SkyState.Effects.NETHER || mc.gui.getBossOverlay().shouldCreateWorldFog() ? 1 : 0;
            flat = kind == 1 && !mc.level.effects().constantAmbientLight() ? 0 : kind == 1 ? 1 : 0;
            least = 0.010F + 0.045F * mc.options.gamma().get().floatValue() + (kind == 2 ? 0.20F : kind == 1 ? 0.13F : 0) + mc.level.dimensionType().ambientLight() * 0.5F;
            if (p != null && p.hasEffect(MobEffects.NIGHT_VISION)) least = Math.max(least, 0.55F);
            if (mc.level.getSkyFlashTime() > 0) least += 0.25F;
            boolean blow = WIND.get(this);
            wind = new float[]{(float) (seconds % 256), blow ? 1 : 0, blow ? 1 : 0, 1 + s.rain() * 0.7F + s.thunder() * 0.8F};

            int q = QUALITY.get(this), less = steady(Math.min(2, RenderMetrics.pressureLevel()), now);
            int taps = views.isEmpty() ? 0 : Math.max(2, (q == 0 ? 4 : q == 1 ? 6 : 12) >> less);
            float wide = q == 0 ? 1.4F : 1;
            cascade = new float[]{CASCADES[0] * wide, CASCADES[1] * wide, CASCADES[2] * wide, taps};
            for (long h : posts) {
                ClientShaders.set(h, "SunWay", sunWay);
                ClientShaders.set(h, "LightDir", lightDir);
                ClientShaders.set(h, "SkyInfo", sky);
                ClientShaders.set(h, "CascadeSize", cascade);
                ClientShaders.set(h, "Clock", clock);
            }
            ClientShaders.set(light, "ThickFog", thick);
            ClientShaders.set(light, "UnderWater", water);
            ClientShaders.set(light, "Least", least);
            ClientShaders.set(light, "Traced", traced = voxels == null ? 0 : voxels.ready(now), Voxels.SIGHT, voxels != null ? voxels.reach : 0, 0);
            if (trace != 0) {
                voxels.fill();
                float[][] box = voxels.box();
                ClientShaders.set(trace, "CameraLocal", local());
                ClientShaders.set(trace, "VoxelMin", box[0]);
                ClientShaders.set(trace, "VoxelMax", box[1]);
                ClientShaders.set(trace, "Effect", voxels.ready() ? 1 : 0, Math.max(16, (q == 2 ? 40 : 28) - less * 6), Voxels.SIGHT, frame = (frame + 1) % 4096);
            }
            ClientShaders.set(light, "Effect", !CLOUDS.get(this) ? 0 : Math.max(2, q + 3 - less), ao != 0 ? 0.85F : 0, 1, 0);
            if (ao != 0) ClientShaders.set(ao, "Effect", 1, Math.max(4, (q == 2 ? 12 : 7) >> less), 0.9F, 0);
            if (rays != 0) ClientShaders.set(rays, "Effect", 1, Math.max(4, (q == 2 ? 16 : 9) >> less), 96, 0);
            ClientShaders.set(tone, "Effect", BLOOM.get(this) ? 0.16F : 0, rays != 0 && thick == 0 && kind == 0 ? 1 : 0, 1.02F, 1.06F);
        }

        /** 减采样看得出来，不能来回跳：要减先等 4 秒，要加回来等 30 秒。 */
        private int steady(int want, long now) {
            if (want == less) lessSince = now;
            else if (want != lessWant && Integer.signum(want - less) != Integer.signum(lessWant - less)) lessSince = now;
            else if (now - lessSince > (want > less ? 4_000_000_000L : 30_000_000_000L)) less = want;
            lessWant = want;
            return less;
        }

        private Vector3f towardLight() {
            return new Vector3f(lightDir[0], Math.max(lightDir[1], 0.08F), lightDir[2]).normalize();
        }

        private static float[] camera() {
            var c = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return new float[]{(float) c.x, (float) c.y, (float) c.z};
        }

        private static float[] local() {
            var c = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            return new float[]{wrap(c.x), wrap(c.y), wrap(c.z)};
        }

        private static float wrap(double v) {
            return (float) (v - Math.floor(v / 256) * 256);
        }

        /**
         * 镜头周围 112 格的方块装进一张三维图，光线在里面走。图是首尾相接的：镜头走动时只补新进来的那排区段，方块变了只重装那一段。
         * 顺便列出附近的灯，交给着色器打影子。
         */
        private static final class Voxels {
            static final String LAMPS = "core:celestial_lamps";
            static final float SIGHT = 56;
            private static final int SIDE = 128, REACH = 3, MOST = 64;
            private final GpuResources.Volume tones = GpuResources.volume("CelVoxel", GpuResources.Format.RGBA8, SIDE, SIDE, SIDE, false);
            private final GpuResources.Volume levels = GpuResources.volume("CelVoxelLight", GpuResources.Format.RGBA8, SIDE, SIDE, SIDE, false);
            private final SpatialData.Subscription changes = SpatialData.subscribe(() -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), REACH, REACH, REACH);
            /** 每个区段位置上的灯。 */
            private final Map<Long, List<SceneLights.Light>> lamps = new HashMap<>();
            private final int[] packed = new int[4096], none = new int[4096];
            private Vec3 sorted;
            float reach = SIGHT + 20;

            private long full;

            /** 每帧补几毫秒，不看帧率。第一次没补满之前不用光追的结果，不然没数据的地方会黑一阵。 */
            void fill() {
                long start = System.nanoTime(), budget = full == 0 ? 6_000_000 : 2_000_000;
                int n = 0;
                while ((n < 3 || System.nanoTime() - start < budget) && changes.poll(this::section, 1) > 0) n++;
                if (n > 0) sorted = null;
                if (full == 0 && changes.pending() == 0) full = start;
            }

            boolean ready() { return full != 0; }

            /** 光追的结果用几成：补满以后先攒一会儿颗粒再淡入。 */
            float ready(long now) { return full == 0 ? 0 : Mth.clamp((now - full) / 1e9F * 1.4F - 0.4F, 0, 1); }

            private void section(long key) {
                var s = SpatialData.section(key);
                int x = s.sectionX() * 16 & SIDE - 1, y = s.sectionY() * 16 & SIDE - 1, z = s.sectionZ() * 16 & SIDE - 1;
                int[] t = SpatialData.tones(key);
                // 数据按 y、z、x 排，三维图要 z、y、x
                for (int i = 0; i < 4096; i++) packed[(i >> 4 & 15) << 8 | (i >> 8) << 4 | i & 15] = t == null ? 0 : t[i];
                tones.pack(x, y, z, 16, 16, 16, t == null ? none : packed);
                int open = 0;
                if (s.skyLight() == null && s.state() != SpatialData.State.UNLOADED) {
                    var level = Minecraft.getInstance().level;
                    open = level.getBrightness(LightLayer.SKY, new BlockPos(s.sectionX() * 16 + 8, s.sectionY() * 16 + 8, s.sectionZ() * 16 + 8));
                }
                for (int i = 0; i < 4096; i++) {
                    int block = s.blockLight() == null ? 0 : s.blockLight()[i >> 1] >> ((i & 1) << 2) & 15, sky = s.skyLight() == null ? open : s.skyLight()[i >> 1] >> ((i & 1) << 2) & 15;
                    packed[(i >> 4 & 15) << 8 | (i >> 8) << 4 | i & 15] = block * 17 | sky * 17 << 8;
                }
                levels.pack(x, y, z, 16, 16, 16, packed);
                lights(s, t);
            }

            /** 挨着的几格合成一盏；埋在里面、六面都堵着的不算。 */
            private void lights(SpatialData.Section s, int[] t) {
                if (s.emitters().length == 0 || t == null) {
                    lamps.remove(s.key());
                    return;
                }
                Map<Integer, double[]> groups = new HashMap<>();
                int shift = s.emitters().length > 24 ? 2 : 1;
                for (int e : s.emitters()) {
                    int i = e & 4095, x = i & 15, z = i >> 4 & 15, y = i >> 8, glow = e >> 12;
                    if (glow < 4 || !seen(s, x, y, z)) continue;
                    double[] g = groups.computeIfAbsent((y >> shift) << 8 | (z >> shift) << 4 | x >> shift, k -> new double[9]);
                    int c = t[i];
                    g[0] += x + 0.5;
                    g[1] += y + 0.5;
                    g[2] += z + 0.5;
                    g[3]++;
                    g[4] = Math.max(g[4], glow);
                    g[5] += c & 255;
                    g[6] += c >> 8 & 255;
                    g[7] += c >> 16 & 255;
                    g[8] = Math.max(g[8], (c >>> 28) >= 9 ? 0.9 : 0.35);   // 整块的灯光从面上出来，影子光线要提前停
                }
                List<SceneLights.Light> out = new ArrayList<>();
                for (double[] g : groups.values()) {
                    double n = g[3], power = Math.pow(g[4] / 15, 2) * Math.min(2, Math.sqrt(n));
                    int rgb = (int) (g[5] / n) << 16 | (int) (g[6] / n) << 8 | (int) (g[7] / n);
                    out.add(SceneLights.Light.point(new Vec3(s.sectionX() * 16 + g[0] / n, s.sectionY() * 16 + g[1] / n, s.sectionZ() * 16 + g[2] / n), rgb, (float) power, (float) g[4])
                            .withParams((float) (g[8] + (n > 1 ? (1 << shift) * 0.6 : 0)), 0, 0, 0));
                }
                lamps.put(s.key(), out);
            }

            private static boolean seen(SpatialData.Section s, int x, int y, int z) {
                return x == 0 || y == 0 || z == 0 || x == 15 || y == 15 || z == 15 || !(blocked(s, x - 1, y, z) && blocked(s, x + 1, y, z)
                        && blocked(s, x, y - 1, z) && blocked(s, x, y + 1, z) && blocked(s, x, y, z - 1) && blocked(s, x, y, z + 1));
            }

            private static boolean blocked(SpatialData.Section s, int x, int y, int z) {
                return s.solid(x, y, z) || s.fluid(x, y, z);
            }

            /** 最近的几十盏。 */
            void nearest() {
                Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                if (sorted != null && sorted.distanceToSqr(eye) < 4) return;
                sorted = eye;
                lamps.keySet().removeIf(k -> Math.abs(SectionPos.x(k) - SectionPos.posToSectionCoord(eye.x)) > REACH || Math.abs(SectionPos.y(k) - SectionPos.posToSectionCoord(eye.y)) > REACH
                        || Math.abs(SectionPos.z(k) - SectionPos.posToSectionCoord(eye.z)) > REACH);
                List<SceneLights.Light> all = new ArrayList<>();
                lamps.values().forEach(all::addAll);
                all.sort(Comparator.comparingDouble(l -> l.pos().distanceToSqr(eye)));
                reach = all.size() > MOST ? (float) Math.sqrt(all.get(MOST).pos().distanceToSqr(eye)) : SIGHT + 20;
                SceneLights.batch(LAMPS).set(all.subList(0, Math.min(MOST, all.size())));
            }

            /** 图里有数据的范围，相对镜头。 */
            float[][] box() {
                Vec3 e = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                float[] a = new float[3], b = new float[3];
                double[] at = {e.x, e.y, e.z};
                for (int i = 0; i < 3; i++) {
                    int c = SectionPos.posToSectionCoord(at[i]);
                    a[i] = (float) ((c - REACH) * 16 - at[i]);
                    b[i] = (float) ((c + REACH + 1) * 16 - at[i]);
                }
                return new float[][]{a, b};
            }

            void free() {
                changes.close();
                tones.close();
                levels.close();
                SceneLights.batch(LAMPS).set(List.of());
            }
        }
    }
}
