package creation.shaders;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import com.gaodynasty.gdynworld.api.render.RenderViews;
import com.gaodynasty.gdynworld.api.render.ShaderPacks;
import com.gaodynasty.gdynworld.api.render.SkyState;
import com.gaodynasty.gdynworld.api.render.TerrainLayers;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 创造附属 · 内置现代脚本光影包「天穹光影 v2 / Celestial Shaders」。
 * <p>
 * 位于 {@code lordera_scripts/shaders/} 专用内置光影目录，基于 {@link ShaderPacks} 管理生命周期、
 * 三档预设（性能 / 均衡 / 电影）与帧耗自适应；默认关闭，保持原版外观，开启后提供：
 * <ul>
 *   <li>物理天空穹顶 + Raymarched 立体体积云 + 夜晚繁星与末地星云（自动隐藏原版方块云）</li>
 *   <li>完整世界风动（草/花/农作物/树叶/藤蔓/海草/海带/灯笼）+ 雷雨风速动态联动 + LabPBR 法线与自发光 G-Buffer</li>
 *   <li>写实动态波纹水体（菲涅耳反射 + 水深光学吸收 + 浅水焦散闪光，玻璃与冰保持原版）</li>
 *   <li>IGN 旋转 12-tap Poisson 级联软阴影 + 植被逆光次表面散射（SSS）+ 动态手持光源 + 雨天积水涟漪 + 水下焦散 + Contact AO</li>
 *   <li>晨昏大气散射雾 + 太阳丁达尔神光 + 可选潮湿地面/水面 SSR 反射（默认关闭）+ 柔光 Bloom + ACES 色调映射 + 可选 HDR/自动曝光</li>
 * </ul>
 */
@Script(defaultOn = true)
public final class CelestialShaders extends RuleScript {

    public static final class Client extends ClientScript {
        public static final String PACK_ID = "lordera_creation:celestial";
        private static final String[] PRESET_NAMES = {"performance", "balanced", "cinematic"};
        private static final float[] CASCADE_EXTENTS = {28.0F, 64.0F, 128.0F};

        // 默认关闭，保持原版画面；在「光影与视觉」页签一键开启并调节预设与模块
        static final Param.Bool ENABLED = Param.bool("enabled", false);
        static final Param.Int PRESET = Param.integer("preset", 1).range(0, 2);
        static final Param.Bool CLOUDS = Param.bool("clouds", true);
        static final Param.Bool SHADOWS = Param.bool("shadows", true);
        static final Param.Bool WATER = Param.bool("water", true);
        static final Param.Bool FOLIAGE = Param.bool("foliage", true);
        static final Param.Bool HAND_LIGHT = Param.bool("hand_light", true);
        static final Param.Bool ATMOSPHERE = Param.bool("atmosphere", true);
        static final Param.Bool BLOOM = Param.bool("bloom", true);
        static final Param.Bool AO = Param.bool("ao", true);
        // 遵循默认关闭原则：潮湿地面/水面屏幕空间反射、世界 HDR 与自动曝光默认关闭
        static final Param.Bool REFLECTIONS = Param.bool("reflections", false);
        static final Param.Bool WORLD_HDR = Param.bool("world_hdr", false);
        static final Param.Bool AUTO_EXPOSURE = Param.bool("auto_exposure", false);

        static {
            ENABLED.label("param.lordera_creation.celestial.enabled");
            PRESET.label("param.lordera_creation.celestial.preset");
            CLOUDS.label("param.lordera_creation.celestial.clouds");
            SHADOWS.label("param.lordera_creation.celestial.shadows");
            WATER.label("param.lordera_creation.celestial.water");
            FOLIAGE.label("param.lordera_creation.celestial.foliage");
            HAND_LIGHT.label("param.lordera_creation.celestial.hand_light");
            ATMOSPHERE.label("param.lordera_creation.celestial.atmosphere");
            BLOOM.label("param.lordera_creation.celestial.bloom");
            AO.label("param.lordera_creation.celestial.ao");
            REFLECTIONS.label("param.lordera_creation.celestial.reflections");
            WORLD_HDR.label("param.lordera_creation.celestial.world_hdr");
            AUTO_EXPOSURE.label("param.lordera_creation.celestial.auto_exposure");
        }

        private final List<RenderHooks.Binding> bindings = new ArrayList<>();
        private long skyHandle;
        private long lightingHandle;
        private long postHandle;

        private boolean lastEnabled;
        private int lastPreset = -1;
        private int lastFlags = -1;
        private int lastPressureTier = 0;

        // 实时缓存（仅在切换维度或手持发光物品变化时轻量刷新对应通道）
        private int activeQuality = 1;
        private boolean activeShadows;
        private int lastDimType = -1;
        private int lastHandLightKey = -1;

        @Override
        public void init() {
            ShaderPacks.define(PACK_ID)
                    .presets(PRESET_NAMES)
                    .setup(this::installPack)
                    .register();
            syncPackState(true);
        }

        @Override
        public void tick() {
            syncPackState(false);
            if (!lastEnabled) return;
            int dim = currentDimType();
            if (dim != lastDimType && skyHandle != 0) {
                lastDimType = dim;
                rebindSkyPass(dim);
            }
            float[] hl = HAND_LIGHT.get(this) ? currentHandLight() : new float[]{0f, 0f, 0f, 0f};
            int hlKey = Math.round(hl[0] * 100) * 1000000 + Math.round(hl[1] * 100) * 10000
                    + Math.round(hl[2] * 100) * 100 + Math.round(hl[3] * 100);
            if (hlKey != lastHandLightKey && lightingHandle != 0) {
                lastHandLightKey = hlKey;
                rebindLightingPass(hl);
            }
        }

        @Override
        public void close() {
            teardown();
        }

        private void syncPackState(boolean force) {
            boolean wantEnabled = ENABLED.get(this);
            int wantPreset = Math.clamp(PRESET.get(this), 0, PRESET_NAMES.length - 1);
            int flags = (CLOUDS.get(this) ? 1 : 0)
                    | (SHADOWS.get(this) ? 2 : 0)
                    | (WATER.get(this) ? 4 : 0)
                    | (FOLIAGE.get(this) ? 8 : 0)
                    | (HAND_LIGHT.get(this) ? 16 : 0)
                    | (ATMOSPHERE.get(this) ? 32 : 0)
                    | (BLOOM.get(this) ? 64 : 0)
                    | (AO.get(this) ? 128 : 0)
                    | (REFLECTIONS.get(this) ? 256 : 0)
                    | (WORLD_HDR.get(this) ? 512 : 0)
                    | (AUTO_EXPOSURE.get(this) ? 1024 : 0);
            int pressure = wantEnabled ? RenderMetrics.pressureLevel() : 0;
            int pressureTier = pressure >= 3 ? 2 : pressure >= 2 ? 1 : 0;

            if (!force && wantEnabled == lastEnabled && wantPreset == lastPreset
                    && flags == lastFlags && pressureTier == lastPressureTier) {
                return;
            }
            boolean needReinstall = wantEnabled && lastEnabled
                    && (flags != lastFlags || pressureTier != lastPressureTier);
            lastEnabled = wantEnabled;
            lastPreset = wantPreset;
            lastFlags = flags;
            lastPressureTier = pressureTier;

            ShaderPacks.preset(PACK_ID, PRESET_NAMES[wantPreset]);
            ShaderPacks.enable(PACK_ID, wantEnabled);
            GdynClientConfig.setWorldHdr(wantEnabled && WORLD_HDR.get(this));
            GdynClientConfig.setAutoExposure(wantEnabled && WORLD_HDR.get(this) && AUTO_EXPOSURE.get(this));
            if (needReinstall) {
                ShaderPacks.enable(PACK_ID, false);
                ShaderPacks.enable(PACK_ID, true);
            }
        }

        private void installPack(ShaderPacks.Context ctx) {
            teardown();
            ctx.onTeardown(this::teardown);

            String preset = ctx.preset();
            int baseQuality = "cinematic".equals(preset) ? 2 : "performance".equals(preset) ? 0 : 1;
            int pressure = RenderMetrics.pressureLevel();
            int quality = pressure >= 3 ? Math.max(0, baseQuality - 2)
                    : pressure >= 2 ? Math.max(0, baseQuality - 1) : baseQuality;
            activeQuality = quality;

            boolean wantClouds = CLOUDS.get(this);
            boolean wantShadows = SHADOWS.get(this);
            boolean wantWater = WATER.get(this);
            boolean wantFoliage = FOLIAGE.get(this);
            boolean wantAtmosphere = ATMOSPHERE.get(this);
            boolean wantBloom = BLOOM.get(this);
            boolean wantReflections = REFLECTIONS.get(this);

            // 0. 隐藏原版方块云并安装物理天空穹顶 + 立体体积云（PostOrder = 80）
            if (wantClouds) {
                bindings.add(RenderHooks.CLOUDS.on((frame, draw) -> false));
            }
            lastDimType = currentDimType();
            rebindSkyPass(lastDimType);

            // 1. 地形 G-Buffer（法线 + 光照 + 植被/自发光标记）与完整世界风动
            if (TerrainLayers.unavailable() == null) {
                // 显式列出全部原版草花与树叶 ID（同时保留 tag 兼容模组），避免客户端标签同步前匹配不到方块导致树叶不摆动
                bindings.add(TerrainLayers.material("lordera_creation:grass",
                        List.of("minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern", "minecraft:large_fern",
                                "minecraft:wheat", "minecraft:carrots", "minecraft:potatoes", "minecraft:beetroots",
                                "minecraft:nether_wart", "minecraft:sweet_berry_bush",
                                "minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium",
                                "minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:orange_tulip",
                                "minecraft:white_tulip", "minecraft:pink_tulip", "minecraft:oxeye_daisy",
                                "minecraft:cornflower", "minecraft:lily_of_the_valley", "minecraft:wither_rose",
                                "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush", "minecraft:peony",
                                "#minecraft:small_flowers", "#minecraft:tall_flowers"),
                        List.of()));
                bindings.add(TerrainLayers.material("lordera_creation:leaves",
                        List.of("minecraft:oak_leaves", "minecraft:spruce_leaves", "minecraft:birch_leaves",
                                "minecraft:jungle_leaves", "minecraft:acacia_leaves", "minecraft:dark_oak_leaves",
                                "minecraft:mangrove_leaves", "minecraft:cherry_leaves",
                                "minecraft:azalea_leaves", "minecraft:flowering_azalea_leaves",
                                "minecraft:vine", "minecraft:cave_vines", "minecraft:cave_vines_plant",
                                "#minecraft:leaves"),
                        List.of()));
                bindings.add(TerrainLayers.material("lordera_creation:aquatic",
                        List.of("minecraft:seagrass", "minecraft:tall_seagrass", "minecraft:kelp", "minecraft:kelp_plant"),
                        List.of()));
                bindings.add(TerrainLayers.material("lordera_creation:hanging",
                        List.of("minecraft:lantern", "minecraft:soul_lantern", "minecraft:chain", "minecraft:hanging_roots"),
                        List.of()));
                bindings.add(TerrainLayers.material("lordera_creation:emissive",
                        List.of("minecraft:torch", "minecraft:wall_torch", "minecraft:soul_torch", "minecraft:soul_wall_torch",
                                "minecraft:lantern", "minecraft:soul_lantern", "minecraft:glowstone", "minecraft:sea_lantern",
                                "minecraft:shroomlight", "minecraft:ochre_froglight", "minecraft:verdant_froglight",
                                "minecraft:pearlescent_froglight", "minecraft:end_rod", "minecraft:magma_block",
                                "minecraft:jack_o_lantern", "minecraft:redstone_lamp", "minecraft:crying_obsidian"),
                        List.of("minecraft:lava")));

                float foliageStrength = wantFoliage ? (quality == 2 ? 1.15F : 1.0F) : 0.0F;
                for (var layer : List.of(TerrainLayers.Layer.SOLID, TerrainLayers.Layer.CUTOUT_MIPPED, TerrainLayers.Layer.CUTOUT)) {
                    bindings.add(TerrainLayers.pass(layer)
                            .shader("lordera_creation:celestial_terrain")
                            .output("celestial_normal", TerrainLayers.Format.RGBA16F)
                            .output("celestial_light", TerrainLayers.Format.RGBA8)
                            .atlasData("NormalAtlas", "_n", 0x8080FFFF)
                            .uniform("GrassId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:grass")})
                            .uniform("LeavesId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:leaves")})
                            .uniform("AquaticId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:aquatic")})
                            .uniform("HangingId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:hanging")})
                            .uniform("EmissiveId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:emissive")})
                            .uniform("FoliageStrength", () -> new float[]{foliageStrength})
                            .uniform("WindStrength", Client::windStrength)
                            .uniform("Clock", Client::clockSeconds)
                            .install());
                }

                // 2. 写实波纹与菲涅耳水体（半透明层，仅改水，保留玻璃与冰）
                if (wantWater) {
                    bindings.add(TerrainLayers.material("lordera_creation:water", List.of(), List.of("minecraft:water")));
                    bindings.add(TerrainLayers.waterlogged("lordera_creation:water_logged", List.of("minecraft:water")));
                    float waterQuality = quality == 2 ? 1.0F : quality == 1 ? 0.7F : 0.35F;
                    bindings.add(TerrainLayers.pass(TerrainLayers.Layer.TRANSLUCENT)
                            .shader("lordera_creation:celestial_water")
                            .uniform("WaterId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:water")})
                            .uniform("LoggedId", () -> new float[]{TerrainLayers.materialIndex("lordera_creation:water_logged")})
                            .uniform("Clock", Client::clockSeconds)
                            .uniform("WaterQuality", () -> new float[]{waterQuality})
                            .install());
                }
                // 触发一次区块网格重烘焙，确保已加载区块立刻写入草/树叶/水/自发光 MaterialId（否则开光影后植被风动不会生效）
                Minecraft mc = Minecraft.getInstance();
                if (mc.level != null && mc.levelRenderer != null) {
                    mc.levelRenderer.allChanged();
                }
            }

            // 3. 多级太阳/月亮深度图集阴影（性能档 2 级，均衡/电影档 3 级）
            activeShadows = false;
            if (wantShadows && RenderViews.unavailable() == null) {
                int cascades = quality == 0 ? 2 : 3;
                int tileRes = quality == 2 ? 1024 : 512;
                int atlasSize = tileRes * 2;
                for (int i = 0; i < cascades; i++) {
                    bindings.add(RenderViews.view("lordera_creation:cascade" + i)
                            .orthographic(Client::towardLight, CASCADE_EXTENTS[i])
                            .resolution(tileRes)
                            .atlas("lordera_creation:shadows", atlasSize, (i & 1) * tileRes, (i >> 1) * tileRes)
                            .every(1 << i)
                            .terrainShader("lordera_creation:celestial_terrain")
                            .publish("Cascade" + i)
                            .install());
                }
                activeShadows = true;
            }

            // 4. 光照、旋转软阴影、植被 SSS、手持动态光源、雨滴涟漪、水下焦散与 Contact AO（PostOrder = 150）
            float[] hl = HAND_LIGHT.get(this) ? currentHandLight() : new float[]{0f, 0f, 0f, 0f};
            lastHandLightKey = Math.round(hl[0] * 100) * 1000000 + Math.round(hl[1] * 100) * 10000
                    + Math.round(hl[2] * 100) * 100 + Math.round(hl[3] * 100);
            rebindLightingPass(hl);

            // 5. 大气雾、神光、可选 SSR 反射（默认关闭）、水下介质、Bloom 与 ACES 色调映射（PostOrder = 300）
            float atmo = wantAtmosphere ? (quality == 2 ? 1.15F : 1.0F) : 0.0F;
            float rays = (wantAtmosphere && quality >= 1) ? (quality == 2 ? 1.0F : 0.65F) : 0.0F;
            float bloom = wantBloom ? (quality == 2 ? 1.0F : 0.72F) : 0.0F;
            float aces = wantBloom ? 0.88F : 0.65F;
            float reflStrength = wantReflections ? (quality == 2 ? 0.85F : quality == 1 ? 0.60F : 0.40F) : 0.0F;
            postHandle = ClientShaders.screen("lordera_creation:celestial_post", Shaders.screen().loop()
                    .uniform("WorldPost", 1)
                    .uniform("PostOrder", 300)
                    .uniform("ReflectionStrength", reflStrength)
                    .param(0, atmo)
                    .param(1, rays)
                    .param(2, bloom)
                    .param(3, aces)
                    .texture("@input:NormalSampler", "terrain:celestial_normal"));
        }

        private void rebindSkyPass(int dimType) {
            if (skyHandle != 0) ClientShaders.stop(skyHandle);
            float clouds = CLOUDS.get(this) ? 1.0F : 0.0F;
            skyHandle = ClientShaders.screen("lordera_creation:celestial_sky", Shaders.screen().loop()
                    .uniform("WorldPost", 1)
                    .uniform("PostOrder", 80)
                    .param(0, clouds)
                    .param(1, (float) activeQuality)
                    .param(2, (float) dimType)
                    .param(3, 0.0F));
        }

        private void rebindLightingPass(float[] handLight) {
            if (lightingHandle != 0) ClientShaders.stop(lightingHandle);
            float shadowStrength = activeShadows ? (activeQuality == 2 ? 0.92F : 0.80F) : 0.0F;
            float aoStrength = AO.get(this) ? (activeQuality == 2 ? 0.75F : activeQuality == 1 ? 0.45F : 0.0F) : 0.0F;
            lightingHandle = ClientShaders.screen("lordera_creation:celestial_lighting", Shaders.screen().loop()
                    .uniform("WorldPost", 1)
                    .uniform("PostOrder", 150)
                    .uniform("HandLight", handLight[0], handLight[1], handLight[2], handLight[3])
                    .param(0, shadowStrength)
                    .param(1, 1.0F)
                    .param(2, (float) activeQuality)
                    .param(3, aoStrength)
                    .texture("@input:NormalSampler", "terrain:celestial_normal")
                    .texture("@input:LightSampler", "terrain:celestial_light"));
        }

        private void teardown() {
            if (skyHandle != 0) {
                ClientShaders.stop(skyHandle);
                skyHandle = 0;
            }
            if (lightingHandle != 0) {
                ClientShaders.stop(lightingHandle);
                lightingHandle = 0;
            }
            if (postHandle != 0) {
                ClientShaders.stop(postHandle);
                postHandle = 0;
            }
            for (var b : bindings) {
                b.close();
            }
            bindings.clear();
        }

        private static int currentDimType() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return 0;
            var dim = mc.level.dimension();
            if (dim.equals(Level.NETHER)) return 1;
            if (dim.equals(Level.END)) return 2;
            return 0;
        }

        /** 读取玩家主/副手最强光源（颜色 + 强度 0..1），支持原版照明物品与脚本发光装备。 */
        private static float[] currentHandLight() {
            Minecraft mc = Minecraft.getInstance();
            Player p = mc.player;
            if (p == null) return new float[]{0f, 0f, 0f, 0f};
            float[] main = lightOf(p.getMainHandItem());
            float[] off = lightOf(p.getOffhandItem());
            return main[3] >= off[3] ? main : off;
        }

        private static float[] lightOf(ItemStack stack) {
            if (stack == null || stack.isEmpty()) return new float[]{0f, 0f, 0f, 0f};
            String scriptId = ScriptItem.idOf(stack);
            if (scriptId != null) {
                if (scriptId.contains("omega") || scriptId.contains("ultimate")) {
                    return new float[]{0.45f, 0.85f, 1.0f, 0.85f};
                }
                if (scriptId.contains("flame") || scriptId.contains("lava")) {
                    return new float[]{1.0f, 0.55f, 0.18f, 0.80f};
                }
            }
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            return switch (id) {
                case "torch", "lantern", "campfire", "jack_o_lantern", "blaze_rod", "blaze_powder" ->
                        new float[]{1.0f, 0.72f, 0.34f, 0.85f};
                case "soul_torch", "soul_lantern", "soul_campfire" ->
                        new float[]{0.32f, 0.86f, 1.0f, 0.78f};
                case "glowstone", "glowstone_dust", "shroomlight", "ochre_froglight", "lava_bucket" ->
                        new float[]{1.0f, 0.68f, 0.28f, 0.95f};
                case "sea_lantern", "end_rod", "beacon", "pearlescent_froglight", "spectral_arrow" ->
                        new float[]{0.78f, 0.92f, 1.0f, 0.90f};
                case "verdant_froglight", "glow_berries", "glow_ink_sac" ->
                        new float[]{0.58f, 0.96f, 0.68f, 0.65f};
                case "redstone_torch", "redstone_lamp" ->
                        new float[]{1.0f, 0.28f, 0.18f, 0.55f};
                default -> new float[]{0f, 0f, 0f, 0f};
            };
        }

        private static float[] windStrength() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return new float[]{1.0F};
            float rain = mc.level.getRainLevel(1.0F);
            float thunder = mc.level.getThunderLevel(1.0F);
            return new float[]{1.0F + rain * 0.85F + thunder * 0.80F};
        }

        private static float[] clockSeconds() {
            return new float[]{(System.nanoTime() % 1_000_000_000_000L) / 1e9f};
        }

        private static Vector3f towardLight() {
            SkyState sky = SkyState.current();
            Vec3 d = sky.sun().y > 0.05 ? sky.sun() : sky.moon();
            return new Vector3f((float) d.x, (float) Math.max(d.y, 0.06), (float) d.z);
        }
    }
}
