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
import java.util.concurrent.CompletableFuture;

/**
 * 内置光影「天穹」：默认关，在 Esc → 领主纪元设置 → 光影 里开。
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
        private static final float[] ULTRA_CASCADES = {24, 72, 192};
        /** 太阳轨道往南偏一点，朝南朝北的墙才有明暗。 */
        private static final double TILT = Math.toRadians(24);

        static final Param<Boolean> ENABLED = Param.bool("enabled", false).label("param.gdynworld.celestial.enabled");
        static final Param<Integer> QUALITY = Param.integer("quality", 1).range(0, 3).label("param.gdynworld.celestial.quality");
        static final Param<Boolean> SHADOWS = Param.bool("shadows", true).label("param.gdynworld.celestial.shadows");
        static final Param<Boolean> CLOUDS = Param.bool("clouds", true).label("param.gdynworld.celestial.clouds");
        static final Param<Boolean> WIND = Param.bool("wind", true).label("param.gdynworld.celestial.wind");
        static final Param<Boolean> TRACE = Param.bool("trace", true).label("param.gdynworld.celestial.trace");
        static final Param<Boolean> BLOOM = Param.bool("bloom", true).label("param.gdynworld.celestial.bloom");
        static final Param<Boolean> RAYS = Param.bool("rays", true).label("param.gdynworld.celestial.rays");
        static final Param<Boolean> AO = Param.bool("ao", true).label("param.gdynworld.celestial.ao");
        static final Param<Boolean> SMOOTH = Param.bool("smooth", true).label("param.gdynworld.celestial.smooth");
        static final Param<Boolean> ADAPT = Param.bool("adapt", true).label("param.gdynworld.celestial.adapt");
        static final Param<Boolean> REFLECTIONS = Param.bool("reflections", true).label("param.gdynworld.celestial.reflections");
        static final Param<Boolean> MOTION_BLUR = Param.bool("motion_blur", false).label("param.gdynworld.celestial.motion_blur");

        private final List<RenderHooks.Binding> views = new ArrayList<>();
        private final List<Long> posts = new ArrayList<>();
        private long ao, trace, light, mirror, rays, tone, taa;
        private long cloud;
        private static CompletableFuture<Air> airMade;
        private static CompletableFuture<int[]> noiseMade;
        private CompletableFuture<float[]> airNext;
        private double airSun = 9;
        private GpuResources.Volume airMap, noiseMap;
        private float[] layer = new float[4], drift = new float[4];
        private Object loaded;
        private boolean pbr;
        private long glass;
        private boolean steady;
        private RenderHooks.Binding shake;
        private Voxels voxels;
        private RenderHooks.Binding painter;
        private int frame;
        private boolean installed;
        private int built = -1;
        // 这一帧的环境，地形通道和后处理读同一份
        private float[] sunWay = {0, 1, 0}, lightDir = {0, 1, 0, 1}, sky = new float[4], cascade = new float[4], wind = new float[4], windDir = {0.87F, 0.49F};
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
            if (installed && loaded != Minecraft.getInstance().getModelManager().getMissingModel()) {   // 换了资源包
                ShaderPacks.enable(PACK, false);
                ShaderPacks.enable(PACK, true);
            }
            if (!installed) return;
            int now = QUALITY.get(this) | (SHADOWS.get(this) ? 4 : 0) | (BLOOM.get(this) ? 8 : 0) | (RAYS.get(this) ? 16 : 0) | (AO.get(this) ? 32 : 0)
                    | (REFLECTIONS.get(this) ? 64 : 0) | (TRACE.get(this) ? 256 : 0) | (SMOOTH.get(this) ? 512 : 0) | (ADAPT.get(this) ? 1024 : 0) | (CLOUDS.get(this) ? 2048 : 0)
                    | (MOTION_BLUR.get(this) ? 4096 : 0) | (RenderViews.unavailable() == null ? 128 : 0);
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
            // 资源包带了 LabPBR 的法线、高光图才读，没带的一点开销没有
            loaded = Minecraft.getInstance().getModelManager().getMissingModel();
            pbr = !Minecraft.getInstance().getResourceManager().listResources("textures/block", p -> p.getPath().endsWith("_n.png")).isEmpty();
            for (var layer : List.of(TerrainLayers.Layer.SOLID, TerrainLayers.Layer.CUTOUT_MIPPED, TerrainLayers.Layer.CUTOUT)) {
                var pass = TerrainLayers.pass(layer).shader("gdynworld:celestial/terrain")
                        .output("celestial_normal", TerrainLayers.Format.RGBA16F)
                        .output("celestial_light", TerrainLayers.Format.RGBA8)
                        .uniform("Ids", () -> new float[]{id("grass"), id("leaves"), id("weed"), id("glow")})
                        .uniform("Tall", () -> new float[]{id("crop"), id("stalk"), id("stalk_top"), 0})
                        .uniform("CameraLocal", Client::local)
                        .uniform("Wind", () -> wind)
                        .uniform("WindDir", () -> windDir)
                        .uniform("Flat", () -> new float[]{flat})
                        .uniform("Soft", () -> new float[]{traced * 0.65F, QUALITY.get(this) >= 3 ? 72F : Voxels.SIGHT})
                        .uniform("Cutoff", layer == TerrainLayers.Layer.SOLID ? 0 : layer == TerrainLayers.Layer.CUTOUT ? 0.1F : 0.5F)
                        .uniform("Pbr", pbr ? 1 : 0);
                if (pbr) pass.output("celestial_material", TerrainLayers.Format.RGBA8).atlasData("AtlasNormal", "_n", 0x8080FFFF).atlasData("AtlasGloss", "_s", 0x000000FF);
                pass.install();
            }
            TerrainLayers.far("celestial_normal", "celestial_light");
            TerrainLayers.pass(TerrainLayers.Layer.TRANSLUCENT).shader("gdynworld:celestial/water")
                    .output("celestial_water", TerrainLayers.Format.RGBA16F)
                    .uniform("WaterIds", () -> new float[]{id("water"), id("water_in_block"), 1 + sky[0] * 0.8F, 0})
                    .uniform("Flat", () -> new float[]{flat})
                    .uniform("SunWay", () -> sunWay).uniform("LightDir", () -> lightDir).uniform("SkyInfo", () -> sky)
                    .uniform("CascadeSize", () -> cascade).uniform("Turn", () -> new float[]{steady ? frame % 64 : 0}).uniform("Clock", () -> new float[]{clock}).uniform("Cloud", () -> layer).uniform("CloudDrift", () -> drift)
                    .uniform("ThickFog", () -> new float[]{thick}).uniform("UnderWater", () -> new float[]{water}).uniform("Least", () -> new float[]{least})
                    .uniform("CameraPos", Client::camera).uniform("CameraLocal", Client::local)
                    .install();
            ObjectLayers.pass().shader("gdynworld:celestial/object")
                    .output("celestial_albedo", TerrainLayers.Format.RGBA8)
                    .output("celestial_object", TerrainLayers.Format.RGBA8)
                    .output("celestial_motion", TerrainLayers.Format.RG16F)
                    .maxDistance(96).budget(2048)
                    .install();
            RenderHooks.FLOAT_SCENE.on((frame, on) -> true);
            RenderHooks.CLOUDS.on((frame, draw) -> false);
            painter = SceneLights.paint();
            if (airMade == null) airMade = CompletableFuture.supplyAsync(Air::new);
            if (noiseMade == null) noiseMade = CompletableFuture.supplyAsync(Noise::make);
            airMap = GpuResources.volume("CelSky", GpuResources.Format.RGBA16F, Air.WIDE, Air.TALL, 1, true);
            airSun = 9;
            noiseMap = GpuResources.volume("CelNoise", GpuResources.Format.RGBA8, Noise.SIDE, Noise.SIDE, Noise.SIDE, true).repeat();
            noiseMap.pack(0, 0, 0, Noise.SIDE, Noise.SIDE, Noise.SIDE, noiseMade.join());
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
            if (airMap != null) { airMap.close(); noiseMap.close(); }
            airMap = noiseMap = null;
            airNext = null;
            SceneLights.batch(Voxels.LAMPS).close();
        }

        private void stop() {
            for (long h : posts) ClientShaders.stop(h);
            posts.clear();
            for (var v : views) v.close();
            views.clear();
            if (shake != null) shake.close();
            shake = null;
            ao = trace = light = mirror = rays = tone = cloud = glass = taa = 0;
            steady = false;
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
                int size = q == 0 ? 768 : q == 1 ? 1024 : q == 2 ? 1536 : 2048;
                float[] ranges = q >= 3 ? ULTRA_CASCADES : CASCADES;
                for (int i = 0; i < (q == 0 ? 2 : 3); i++) {
                    int every = q >= 3 ? 1 : q == 0 ? i + 2 : 1 << i;
                    views.add(RenderViews.view(PACK + "_" + i).orthographic(this::towardLight, ranges[i] * (q == 0 ? 1.4F : 1))
                            .resolution(size).atlas("core:celestial_shadows", size * 2, (i & 1) * size, (i >> 1) * size)
                            .every(every).terrainShader("gdynworld:celestial/terrain").publish("Cascade" + i).install());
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
                if (!views.isEmpty()) {
                    glass = post("glass", 10, 106, surface().texture("@output", "celestial_glass").uniform("TargetSpec", 0.5F, 0.5F, 1));
                    look.texture("@input:GlassSampler", "celestial_glass");
                }
            }
            if (CLOUDS.get(this) && q > 0) {
                cloud = post("cloud", 10, 105, Shaders.screen().texture("@output", "celestial_cloud").uniform("TargetSpec", 0.5F, 0.5F, 2));
                look.texture("@input:CloudSampler", "celestial_cloud");
            }
            if (pbr) look.texture("@input:MaterialSampler", "terrain:celestial_material");
            light = post("light", 10, 110, look.uniform("Extra", glass != 0 ? 1 : 0, pbr ? 1 : 0, 0, 0));
            if (q >= 2 && REFLECTIONS.get(this)) mirror = post("mirror", 5, 100, Shaders.screen().texture("@input:WaterSampler", "terrain:celestial_water"));
            boolean beams = RAYS.get(this) && q > 0 && !views.isEmpty();
            if (beams) rays = post("rays", 8, 90, Shaders.screen().texture("@output", "celestial_rays").uniform("TargetSpec", 0.5F, 0.5F, 2));
            // 从这里往后都在浮点画面上做，最后一步压进屏幕范围
            steady = SMOOTH.get(this);
            if (steady) {
                taa = post("taa", 8, 95, surface().texture("@output", "celestial_taa").texture("@history:HistorySampler", "celestial_taa").uniform("TargetSpec", 1, 1, 2).uniform("TemporalInput", 1)
                        .texture("@input:MotionSampler", "object:celestial_motion"));
                shake = (RenderHooks.PROJECTION_OFFSET.on((f, now) -> Minecraft.getInstance().isPaused() || now.x() != 0 || now.y() != 0 ? now
                        : new RenderHooks.PixelShift(halton(1 + frame % 8, 2) - 0.5F, halton(1 + frame % 8, 3) - 0.5F, "celestial_taa")));
            }
            look = Shaders.screen();
            if (steady) look.texture("@input:SteadySampler", "celestial_taa");
            if (ADAPT.get(this)) {
                post("meter", 8, 97, Shaders.screen().texture("@output", "celestial_meter").texture("@history:HistorySampler", "celestial_meter").uniform("TargetSpec", -1, -1, 4).uniform("TemporalInput", 1));
                look.texture("@input:MeterSampler", "celestial_meter");
            }
            look.uniform("Source", steady ? 1 : 0, ADAPT.get(this) ? 1 : 0, steady ? 0.10F : 0, 0);
            if (beams) look.texture("@input:RaysSampler", "celestial_rays");
            if (BLOOM.get(this)) {
                int deep = q == 0 ? 4 : 6;
                for (int i = 1; i <= deep; i++) post("down", 8, 100 + i, source(i).texture("@output", "celestial_bloom" + i).uniform("TargetSpec", 1F / (1 << i), 1F / (1 << i), 2)
                        .uniform("Effect", i == 1 ? 1 : 0, steady ? 1 : 0, 0, 0));
                for (int i = deep - 1; i > 0; i--) post("up", 8, 120 - i, Shaders.screen().texture("@output", "celestial_glow" + i).uniform("TargetSpec", 1F / (1 << i), 1F / (1 << i), 2)
                        .texture("@input:SmallSampler", i == deep - 1 ? "celestial_bloom" + deep : "celestial_glow" + (i + 1)).texture("@input:OwnSampler", "celestial_bloom" + i).uniform("Effect", 0.72F, 0, 0, 0));
                look.texture("@input:BloomSampler", "celestial_glow1");
            }
            tone = post("tone", 8, 300, look);
        }

        private static Shaders.Look surface() {
            return Shaders.screen().texture("@input:NormalSampler", "terrain:celestial_normal").texture("@input:LightSampler", "terrain:celestial_light")
                    .texture("@input:ObjectSampler", "object:celestial_object").texture("@input:ObjectAlbedoSampler", "object:celestial_albedo");
        }

        private Shaders.Look source(int i) {
            return i > 1 ? Shaders.screen().texture("@input:SourceSampler", "celestial_bloom" + (i - 1)) : steady ? Shaders.screen().texture("@input:SourceSampler", "celestial_taa") : Shaders.screen();
        }

        private static float halton(int i, int base) {
            float f = 1, r = 0;
            for (; i > 0; i /= base) r += (f /= base) * (i % base);
            return r;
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
            // 实时风向随时间与天气缓慢偏转，极致档幅度更生动
            double wAngle = 0.51 + Math.sin(seconds * 0.035) * 0.65 + s.rain() * 0.4 + s.thunder() * 0.55;
            windDir = new float[]{(float) Math.cos(wAngle), (float) Math.sin(wAngle)};

            frame = (frame + 1) % 4096;
            int q = QUALITY.get(this), less = q >= 3 ? 0 : steady(Math.min(2, RenderMetrics.pressureLevel()), now);
            int taps = views.isEmpty() ? 0 : Math.max(2, (q == 0 ? 4 : q == 1 ? 6 : q == 2 ? 12 : 16) >> less);
            float wide = q == 0 ? 1.4F : 1;
            float[] ranges = q >= 3 ? ULTRA_CASCADES : CASCADES;
            cascade = new float[]{ranges[0] * wide, ranges[1] * wide, ranges[2] * wide, taps};
            layer = new float[]{200, 130, 0.50F - s.rain() * 0.34F, cloud != 0 && kind == 0 ? 1 : 0};
            var eye = mc.gameRenderer.getMainCamera().getPosition();
            // 三种噪声的周期（5200、620、131）的公倍数太大，直接用真实坐标：几万格以内看不出来
            drift = new float[]{(float) (eye.x + seconds * 2.2), (float) (eye.z + seconds * 0.7), (float) (seconds * 1.1), 0};
            air();
            for (long h : posts) {
                ClientShaders.set(h, "SunWay", sunWay);
                ClientShaders.set(h, "LightDir", lightDir);
                ClientShaders.set(h, "SkyInfo", sky);
                ClientShaders.set(h, "CascadeSize", cascade);
                ClientShaders.set(h, "Clock", clock);
                ClientShaders.set(h, "Cloud", layer);
                ClientShaders.set(h, "CloudDrift", drift);
                ClientShaders.set(h, "Turn", steady ? frame % 64 : 0);
            }
            float sight = q >= 3 ? 72F : Voxels.SIGHT;
            ClientShaders.set(light, "ThickFog", thick);
            ClientShaders.set(light, "UnderWater", water);
            ClientShaders.set(light, "Least", least);
            ClientShaders.set(light, "Traced", traced = voxels == null ? 0 : voxels.ready(now), sight, voxels != null ? voxels.reach : 0, 0);
            if (trace != 0) {
                voxels.fill();
                float[][] box = voxels.box();
                ClientShaders.set(trace, "CameraLocal", local());
                ClientShaders.set(trace, "VoxelMin", box[0]);
                ClientShaders.set(trace, "VoxelMax", box[1]);
                if (glass != 0) {
                    ClientShaders.set(glass, "CameraLocal", local());
                    ClientShaders.set(glass, "VoxelMin", box[0]);
                    ClientShaders.set(glass, "VoxelMax", box[1]);
                    ClientShaders.set(glass, "Effect", voxels.ready() && !voxels.stained.isEmpty() ? 1 : 0, sight, 0, 0);
                }
                ClientShaders.set(trace, "LampBase", voxels.base());
                ClientShaders.set(trace, "Effect", voxels.ready() ? 1 : 0, Math.max(16, (q >= 3 ? 64 : q == 2 ? 40 : 28) - less * 6), sight, frame);
            }
            ClientShaders.set(light, "Effect", !CLOUDS.get(this) || cloud != 0 ? 0 : Math.max(2, q + 3 - less), ao != 0 ? 0.85F : 0, 1, 0);
            if (cloud != 0) ClientShaders.set(cloud, "Effect", Math.max(8, (q >= 3 ? 32 : q == 2 ? 22 : 14) - less * 3), 0, 0, 0);
            if (ao != 0) ClientShaders.set(ao, "Effect", 1, Math.max(4, (q >= 3 ? 16 : q == 2 ? 12 : 7) >> less), 0.9F, 0);
            if (mirror != 0) ClientShaders.set(mirror, "Effect", q >= 3 ? 48 : 36, q >= 3 ? 6 : 5, 1, 0);
            if (rays != 0) {
                ClientShaders.set(rays, "UnderWater", water);
                ClientShaders.set(rays, "Effect", 1, Math.max(4, (q >= 3 ? 24 : q == 2 ? 16 : 9) >> less), q >= 3 ? 128 : 96, 0);
            }
            if (taa != 0) ClientShaders.set(taa, "MotionBlur", MOTION_BLUR.get(this) ? 1F : 0F);
            ClientShaders.set(tone, "Effect", BLOOM.get(this) ? 0.16F : 0, rays != 0 && (thick == 0 || water > 0.5F) && kind == 0 ? 1 : 0, 1.02F, 1.06F);
        }

        /** 太阳挪了一点就在后台重算天空的颜色表，算好再换。 */
        private void air() {
            if (airSun > 2) {
                airMap.set(0, 0, 0, Air.WIDE, Air.TALL, 1, airMade.join().table(airSun = sunWay[1]));
                return;
            }
            if (airNext != null) {
                if (!airNext.isDone()) return;
                airMap.set(0, 0, 0, Air.WIDE, Air.TALL, 1, airNext.join());
                airNext = null;
            }
            if (Math.abs(sunWay[1] - airSun) < 0.0025) return;
            Air a = airMade.join();
            double at = airSun = sunWay[1];
            airNext = CompletableFuture.supplyAsync(() -> a.table(at));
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
            private static final int SIDE = 128, REACH = 3, MOST = 255;
            private final GpuResources.Volume tones = GpuResources.volume("CelVoxel", GpuResources.Format.RGBA8, SIDE, SIDE, SIDE, false);
            private final GpuResources.Volume levels = GpuResources.volume("CelVoxelLight", GpuResources.Format.RGBA8, SIDE, SIDE, SIDE, false);
            private final GpuResources.Buffer table = GpuResources.buffer("CelLamps", GpuResources.Format.RGBA32F, MOST * 2);
            private final GpuResources.Volume grid = GpuResources.volume("CelGrid", GpuResources.Format.RGBA8, 16, 16, 64, false);
            private Vec3 base = Vec3.ZERO;
            private final SpatialData.Subscription changes = SpatialData.subscribe(() -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), REACH, REACH, REACH);
            /** 每个区段位置上的灯。 */
            private final Map<Long, List<SceneLights.Light>> lamps = new HashMap<>();
            /** 有染色玻璃的区段。 */
            final Set<Long> stained = new java.util.HashSet<>();
            private final int[] packed = new int[4096], none = new int[4096];
            private Vec3 sorted;
            float reach = SIGHT + 20;

            private long full;

            /** 每帧补几毫秒，不看帧率。第一次没补满之前不用光追的结果，不然没数据的地方会黑一阵。 */
            void fill() {
                long start = System.nanoTime(), budget = full == 0 || changes.pending() > 100 ? 6_000_000 : 2_000_000;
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
                stained.remove(key);
                if (t != null) for (int v : t) if (v >>> 28 == 3) {
                    stained.add(key);
                    break;
                }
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

            /** 灯表的零点相对镜头在哪。 */
            float[] base() {
                Vec3 d = base.subtract(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
                return new float[]{(float) d.x, (float) d.y, (float) d.z};
            }

            /** 最近的两百多盏，每 8 格记下照得到这里的是哪些。 */
            void nearest() {
                Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
                if (sorted != null && sorted.distanceToSqr(eye) < 4) return;
                sorted = eye;
                lamps.keySet().removeIf(k -> Math.abs(SectionPos.x(k) - SectionPos.posToSectionCoord(eye.x)) > REACH || Math.abs(SectionPos.y(k) - SectionPos.posToSectionCoord(eye.y)) > REACH
                        || Math.abs(SectionPos.z(k) - SectionPos.posToSectionCoord(eye.z)) > REACH);
                stained.removeIf(k -> Math.abs(SectionPos.x(k) - SectionPos.posToSectionCoord(eye.x)) > REACH || Math.abs(SectionPos.z(k) - SectionPos.posToSectionCoord(eye.z)) > REACH);
                List<SceneLights.Light> all = new ArrayList<>();
                lamps.values().forEach(all::addAll);
                all.sort(Comparator.comparingDouble(l -> l.pos().distanceToSqr(eye)));
                int count = Math.min(MOST, all.size());
                reach = all.size() > MOST ? (float) Math.sqrt(all.get(MOST).pos().distanceToSqr(eye)) : SIGHT + 20;
                base = new Vec3(Math.floor(eye.x), Math.floor(eye.y), Math.floor(eye.z));
                float[] data = new float[MOST * 8];
                int[] cells = new int[16 * 16 * 64];
                int near = SectionPos.posToSectionCoord(eye.x), mid = SectionPos.posToSectionCoord(eye.y), deep = SectionPos.posToSectionCoord(eye.z);
                byte[] used = new byte[4096];
                for (int i = 0; i < count; i++) {
                    var l = all.get(i);
                    Vec3 p = l.pos().subtract(base);
                    float[] one = {(float) p.x, (float) p.y, (float) p.z, l.range(), l.r(), l.g(), l.b(), l.p0()};
                    System.arraycopy(one, 0, data, i * 8, 8);
                    int[] lo = new int[3], hi = new int[3], at = {near, mid, deep};
                    double[] c = {l.pos().x, l.pos().y, l.pos().z};
                    for (int k = 0; k < 3; k++) {   // 只登记有方块数据的那一圈，绕回来才不会串
                        lo[k] = Math.max((int) Math.floor((c[k] - l.range()) / 8), (at[k] - REACH) * 2);
                        hi[k] = Math.min((int) Math.floor((c[k] + l.range()) / 8), (at[k] + REACH) * 2 + 1);
                    }
                    // 近的灯排在前面，一格满 16 盏以后更远的不要了
                    for (int z = lo[2]; z <= hi[2]; z++) for (int y = lo[1]; y <= hi[1]; y++) for (int x = lo[0]; x <= hi[0]; x++) {
                        double dx = c[0] - Math.clamp(c[0], x * 8, x * 8 + 8), dy = c[1] - Math.clamp(c[1], y * 8, y * 8 + 8), dz = c[2] - Math.clamp(c[2], z * 8, z * 8 + 8);
                        if (dx * dx + dy * dy + dz * dz > l.range() * l.range()) continue;
                        int cell = ((z & 15) << 8) | ((y & 15) << 4) | x & 15, n = used[cell];
                        if (n >= 16) continue;
                        used[cell]++;
                        cells[(((z & 15) * 4 + (n >> 2)) << 8) | ((y & 15) << 4) | x & 15] |= (i + 1) << ((n & 3) * 8);
                    }
                }
                table.set(0, data);
                grid.pack(0, 0, 0, 16, 16, 64, cells);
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
                table.close();
                grid.close();
            }
        }

        /**
         * 大气：按空气分子、灰尘、臭氧算阳光散射，得到整个天空的颜色表（方位 × 仰角），天空、远处的雾、水面倒影都查它。
         * 算法是 Hillaire 2020《A Scalable and Production Ready Sky and Atmosphere Rendering Technique》的做法，单位千米。
         * 在处理器上算：表很小，太阳走得慢，每帧算几行就够。
         */
        private static final class Air {
            static final int WIDE = 48, TALL = 48;
            private static final double GROUND = 6360, TOP = 6460, EYE = GROUND + 0.35, SUN = 8.5;
            private static final double[] RAY = {5.802e-3, 13.558e-3, 33.1e-3}, OZONE = {0.650e-3, 1.881e-3, 0.085e-3};
            private static final double DUST = 2.0e-3, DUST_ALL = 2.3e-3;
            private static final int TM = 96, TH = 32, MS = 16;
            /** 从某个高度朝某个方向到大气外还剩多少光。 */
            private final double[] clear = new double[TM * TH * 3];
            /** 来回散射很多次的那部分。 */
            private final double[] again = new double[MS * MS * 3];

            Air() {
                for (int h = 0; h < TH; h++) for (int m = 0; m < TM; m++) {
                    double r = GROUND + (TOP - GROUND) * sq(h / (TH - 1.0)), mu = mu(m / (TM - 1.0)), far = exit(r, mu);
                    double[] sum = new double[3], out = new double[7];
                    for (int i = 0; i < 40; i++) {
                        double t = far * (i + 0.5) / 40;
                        medium(Math.sqrt(r * r + t * t + 2 * r * mu * t) - GROUND, out);
                        for (int c = 0; c < 3; c++) sum[c] += out[c] * far / 40;
                    }
                    for (int c = 0; c < 3; c++) clear[(h * TM + m) * 3 + c] = Math.exp(-sum[c]);
                }
                double[] got = new double[6];
                for (int h = 0; h < MS; h++) for (int s = 0; s < MS; s++) {
                    double r = GROUND + 0.01 + (TOP - GROUND - 0.02) * sq(h / (MS - 1.0)), sun = s / (MS - 1.0) * 2 - 1;
                    double[] light = new double[3], back = new double[3];
                    int n = 8;
                    for (int a = 0; a < n; a++) for (int b = 0; b < n; b++) {
                        double y = 1 - (a + 0.5) * 2 / n, p = (b + 0.5) * 2 * Math.PI / n, w = Math.sqrt(1 - y * y);
                        march(r, w * Math.cos(p), y, w * Math.sin(p), Math.sqrt(1 - sun * sun), sun, 0, 20, true, got);
                        for (int c = 0; c < 3; c++) {
                            light[c] += got[c] / (n * n);
                            back[c] += got[c + 3] / (n * n);
                        }
                    }
                    for (int c = 0; c < 3; c++) again[(h * MS + s) * 3 + c] = light[c] / (1 - Math.min(0.95, back[c]));
                }
            }

            private static double sq(double v) { return v * v; }

            /** 地平线附近分得细。 */
            private static double mu(double u) { return Math.signum(u - 0.3) * sq((u - 0.3) / (u > 0.3 ? 0.7 : 0.3)) * (u > 0.3 ? 1 : 0.25); }

            private static double unMu(double m) { return m > 0 ? 0.3 + 0.7 * Math.sqrt(Math.min(1, m)) : 0.3 - 0.3 * Math.sqrt(Math.min(1, -m * 4)); }

            private static double exit(double r, double mu) { return -r * mu + Math.sqrt(Math.max(0, r * r * (mu * mu - 1) + TOP * TOP)); }

            private static double floor(double r, double mu) {
                double d = r * r * (mu * mu - 1) + GROUND * GROUND;
                return d < 0 || mu >= 0 ? -1 : -r * mu - Math.sqrt(d);
            }

            /** 0～2 挡掉的，3～5 分子散射的，6 灰尘散射的。 */
            private static void medium(double h, double[] out) {
                double air = Math.exp(-h / 8), dust = Math.exp(-h / 1.2), ozone = Math.max(0, 1 - Math.abs(h - 25) / 15);
                for (int c = 0; c < 3; c++) {
                    out[c + 3] = RAY[c] * air;
                    out[c] = out[c + 3] + DUST_ALL * dust + OZONE[c] * ozone;
                }
                out[6] = DUST * dust;
            }

            private double sunlight(double r, double mu, int c) {
                if (floor(r, mu) > 0) return 0;
                double x = unMu(mu) * (TM - 1), y = Math.sqrt(Math.clamp((r - GROUND) / (TOP - GROUND), 0, 1)) * (TH - 1);
                return look(clear, TM, TH, x, y, c);
            }

            private static double look(double[] table, int w, int h, double x, double y, int c) {
                int i = Math.clamp((int) x, 0, w - 2), j = Math.clamp((int) y, 0, h - 2);
                double f = Math.clamp(x - i, 0, 1), g = Math.clamp(y - j, 0, 1);
                int at = (j * w + i) * 3 + c;
                return (table[at] * (1 - f) + table[at + 3] * f) * (1 - g) + (table[at + w * 3] * (1 - f) + table[at + w * 3 + 3] * f) * g;
            }

            /** 沿一个方向走：前三个是看见的光，后三个（even 时）是散射回来的比例。 */
            private void march(double r, double dx, double dy, double dz, double sx, double sy, double sz, int steps, boolean even, double[] out) {
                double ground = floor(r, dy), far = ground > 0 ? ground : exit(r, dy), cos = dx * sx + dy * sy + dz * sz;
                double rayleigh = even ? 1 / (4 * Math.PI) : 3 / (16 * Math.PI) * (1 + cos * cos), g = 0.78;
                double mie = even ? rayleigh : 0.6 * 3 / (8 * Math.PI) * (1 - g * g) * (1 + cos * cos) / ((2 + g * g) * Math.pow(1 + g * g - 2 * g * cos, 1.5));
                double[] left = {1, 1, 1}, m = new double[7];
                java.util.Arrays.fill(out, 0);
                double was = 0;
                for (int i = 0; i < steps; i++) {
                    double next = far * sq((i + 1.0) / steps), t = (was + next) / 2, d = next - was;
                    was = next;
                    double x = dx * t, y = r + dy * t, z = dz * t, at = Math.sqrt(x * x + y * y + z * z), up = (x * sx + y * sy + z * sz) / at;
                    medium(at - GROUND, m);
                    for (int c = 0; c < 3; c++) {
                        double s = sunlight(at, up, c), all = m[c + 3] + m[6];
                        double in = s * (m[c + 3] * rayleigh + m[6] * mie);
                        if (!even) in += all * look(again, MS, MS, (up + 1) / 2 * (MS - 1), Math.sqrt(Math.clamp((at - GROUND) / (TOP - GROUND), 0, 1)) * (MS - 1), c);
                        double k = Math.exp(-m[c] * d), part = left[c] * (1 - k) / Math.max(m[c], 1e-9);
                        out[c] += in * part;
                        if (even) out[c + 3] += all * part;
                        left[c] *= k;
                    }
                }
                if (ground > 0 && even) for (int c = 0; c < 3; c++) out[c] += left[c] * sunlight(GROUND, sy, c) * Math.max(0, sy) * 0.3 / Math.PI;
            }

            float[] table(double sunHeight) {
                float[] all = new float[WIDE * TALL * 4], row = new float[WIDE * 4];
                for (int v = 0; v < TALL; v++) {
                    row(v, sunHeight, row);
                    System.arraycopy(row, 0, all, v * row.length, row.length);
                }
                return all;
            }

            /** 表的一行：仰角 v（0 是正下方，0.5 地平线，1 天顶，地平线附近细），方位从朝着太阳到背着太阳。 */
            void row(int v, double sunHeight, float[] out) {
                double u = v / (TALL - 1.0) * 2 - 1, up = Math.sin(Math.signum(u) * u * u * Math.PI / 2), flat = Math.sqrt(1 - up * up), side = Math.sqrt(Math.max(0, 1 - sunHeight * sunHeight));
                // 太阳刚落下去那一阵，眼睛会适应变暗，照实画就太黑了
                double low = Math.toDegrees(Math.asin(sunHeight)) + 2, lift = 1 + 2.4 * Math.exp(-low * low / 40), got[] = new double[6];
                for (int x = 0; x < WIDE; x++) {
                    double a = sq(x / (WIDE - 1.0)) * Math.PI;
                    march(EYE, flat * Math.cos(a), up, flat * Math.sin(a), side, sunHeight, 0, 24, false, got);
                    for (int c = 0; c < 3; c++) out[x * 4 + c] = (float) (got[c] * SUN * lift);
                    out[x * 4 + 3] = 1;
                }
            }
        }

        /** 云用的三维噪声，四面八方接得上。 */
        private static final class Noise {
            static final int SIDE = 64;

            private static double rand(int x, int y, int z, int salt) {
                int h = x * 374761393 + y * 668265263 + z * 1274126177 + salt * 1103515245;
                h = (h ^ h >>> 13) * 1274126177;
                return ((h ^ h >>> 16) & 0xffffff) / (double) 0x1000000;
            }

            private static double ease(double t) { return t * t * (3 - 2 * t); }

            private static double value(double x, double y, double z, int cells, int salt) {
                int i = (int) Math.floor(x), j = (int) Math.floor(y), k = (int) Math.floor(z);
                double u = ease(x - i), v = ease(y - j), w = ease(z - k), sum = 0;
                for (int c = 0; c < 8; c++)
                    sum += rand(Math.floorMod(i + (c & 1), cells), Math.floorMod(j + (c >> 1 & 1), cells), Math.floorMod(k + (c >> 2), cells), salt)
                            * ((c & 1) == 1 ? u : 1 - u) * ((c >> 1 & 1) == 1 ? v : 1 - v) * (c >> 2 == 1 ? w : 1 - w);
                return sum;
            }

            /** 离最近的点多近（1 就在点上）。 */
            private static double cells(double x, double y, double z, int cells, int salt) {
                int i = (int) Math.floor(x), j = (int) Math.floor(y), k = (int) Math.floor(z);
                double best = 9;
                for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) for (int c = -1; c <= 1; c++) {
                    int p = Math.floorMod(i + a, cells), q = Math.floorMod(j + b, cells), r = Math.floorMod(k + c, cells);
                    double dx = i + a + rand(p, q, r, salt) - x, dy = j + b + rand(p, q, r, salt + 1) - y, dz = k + c + rand(p, q, r, salt + 2) - z;
                    best = Math.min(best, dx * dx + dy * dy + dz * dz);
                }
                return 1 - Math.min(1, Math.sqrt(best));
            }

            static int[] make() {
                int[] out = new int[SIDE * SIDE * SIDE];
                java.util.stream.IntStream.range(0, SIDE).parallel().forEach(z -> {
                    for (int y = 0; y < SIDE; y++) for (int x = 0; x < SIDE; x++) {
                        double a = x / (double) SIDE, b = y / (double) SIDE, c = z / (double) SIDE, soft = 0, cover = 0, gain = 0.5, all = 0;
                        for (int o = 0; o < 4; o++, gain *= 0.5) {
                            int n = 4 << o;
                            soft += gain * value(a * n, b * n, c * n, n, o);
                            cover += gain * value(a * n * 2, b * n * 2, c * n * 2, n * 2, 20 + o);
                            all += gain;
                        }
                        double puff = cells(a * 4, b * 4, c * 4, 4, 40) * 0.6 + cells(a * 9, b * 9, c * 9, 9, 50) * 0.28 + cells(a * 18, b * 18, c * 18, 18, 60) * 0.12;
                        double chip = cells(a * 6, b * 6, c * 6, 6, 70) * 0.6 + cells(a * 13, b * 13, c * 13, 13, 80) * 0.4;
                        double body = Math.clamp((soft / all * 0.55 + puff * 0.75 - 0.18) * 1.15, 0, 1);
                        out[(z * SIDE + y) * SIDE + x] = (int) (body * 255) | (int) (Math.clamp(chip, 0, 1) * 255) << 8 | (int) (Math.clamp((cover / all - 0.2) / 0.6, 0, 1) * 255) << 16;
                    }
                });
                return out;
            }
        }
    }
}
