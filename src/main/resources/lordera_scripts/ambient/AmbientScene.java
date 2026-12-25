package core.ambient;

import com.gaodynasty.gdynworld.api.render.SpatialData;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.Airflow;
import com.gaodynasty.gdynworld.api.script.client.ClientEnv;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.gaodynasty.gdynworld.api.script.client.Mesh;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.CherryLeavesBlock;
import net.minecraft.world.level.block.FlowerBlock;
import net.minecraft.world.level.block.GrassBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

/**
 * 动态环境：落叶、萤火虫、呼气、脚步扬尘和脚印、水圈、火星……只在客户端，只是画面。
 * <p>怎么省：附近的区段变了才扫，每刻最多扫两段，扫出来记下「哪里有树叶、花、火」；小东西的位置在脚本里每刻算一次，
 * 几百个拼成一块网格一次画完。总开关关掉就退订、清空，什么都不做。
 * <p>声音（{@link AmbientSounds}）和夜空（{@link AmbientSky}）读这里的风、遮挡和扫描结果，跟着这里的总开关。
 */
@Script(defaultOn = true)
public final class AmbientScene extends RuleScript {

    public static final class Client extends ClientScript {
        static final Param<Boolean> ENABLED = Param.bool("enabled", true).label("param.gdynworld.ambient.enabled").hint("param.gdynworld.ambient.enabled.desc").order(0);
        public static final Param<Double> AMOUNT = Param.decimal("amount", 1).range(0.25, 3).step(0.25).label("param.gdynworld.ambient.amount").order(1);
        static final Param<Boolean> LEAVES = Param.bool("leaves", true).label("param.gdynworld.ambient.leaves").order(2);
        static final Param<Boolean> FIREFLIES = Param.bool("fireflies", true).label("param.gdynworld.ambient.fireflies").order(3);
        static final Param<Boolean> POLLEN = Param.bool("pollen", true).label("param.gdynworld.ambient.pollen").order(4);
        static final Param<Boolean> BREATH = Param.bool("breath", true).label("param.gdynworld.ambient.breath").order(5);
        static final Param<Boolean> STEPS = Param.bool("steps", true).label("param.gdynworld.ambient.steps").order(6);
        static final Param<Boolean> RIPPLES = Param.bool("ripples", true).label("param.gdynworld.ambient.ripples").order(7);
        static final Param<Boolean> FALLS = Param.bool("falls", true).label("param.gdynworld.ambient.falls").order(8);
        static final Param<Boolean> SPARKS = Param.bool("sparks", true).label("param.gdynworld.ambient.sparks").order(9);
        static final Param<Boolean> DRIFT = Param.bool("drift", false).label("param.gdynworld.ambient.drift").order(10);
        static final Param<Boolean> HEAT = Param.bool("heat", false).label("param.gdynworld.ambient.heat").order(11);
        static final Param<Boolean> MIST = Param.bool("mist", false).label("param.gdynworld.ambient.mist").order(12);

        // 别的脚本要用的都是 public：单独热重载一个脚本时两边不在同一个类加载器里
        /** 正在跑的那份；总开关关着是 null。 */
        public static Client now;
        /** 声音那边也要用扫描结果。 */
        public static boolean listening;

        public final Survey survey = new Survey();
        public final Around around = new Around();
        private final Motes motes = new Motes();
        private final Strides strides = new Strides();
        private final Map<Entity, Integer> breathing = new WeakHashMap<>();
        private final Random random = new Random();
        private ClientLevel level;
        private long haze;
        private float hazeNow, mistNow;

        @Override public void close() { stop(); }

        private void stop() {
            survey.close();
            motes.clear();
            strides.clear();
            breathing.clear();
            if (haze != 0) ClientShaders.stop(haze);
            haze = 0;
            hazeNow = mistNow = 0;
            ClientEnv.clear("core:ambient_mist");
            if (now == this) now = null;
        }

        @Override public void tick() {
            var mc = Minecraft.getInstance();
            if (!ENABLED.get(this) || mc.level == null || mc.player == null) {
                if (now == this) stop();
                return;
            }
            if (level != mc.level) {
                stop();
                level = mc.level;
            }
            now = this;
            if (mc.isPaused() || !level.tickRateManager().runsNormally()) return;
            Camera camera = mc.gameRenderer.getMainCamera();
            Vec3 eye = camera.getPosition();
            around.tick(level, eye);
            boolean scan = listening || LEAVES.get(this) || FIREFLIES.get(this) || POLLEN.get(this) || FALLS.get(this) || SPARKS.get(this) || DRIFT.get(this) || MIST.get(this);
            if (scan) survey.tick(level);
            else survey.close();
            if (around.liquid) {
                motes.tick(level, around);
                return;
            }
            double much = AMOUNT.get(this);
            // 数到的地方越多越密，几十处就够满
            if (LEAVES.get(this)) spawn(Survey.LEAF, 4.5 * much * Math.min(1, survey.total(Survey.LEAF) / 250.0) * (0.4 + around.speed * 0.5), this::leaf);
            if (FIREFLIES.get(this) && around.night > 0.6 && around.rain < 0.1 && around.warm > 0.3 && around.warm < 1.4)
                spawn(Survey.GRASS, 5 * much * Math.min(1, survey.total(Survey.GRASS) / 200.0), this::firefly);
            if (POLLEN.get(this) && around.night < 0.2 && around.rain < 0.1) spawn(Survey.FLOWER, 5 * much * Math.min(1, survey.total(Survey.FLOWER) / 12.0), this::pollen);
            if (SPARKS.get(this)) spawn(Survey.FIRE, 7 * much * Math.min(1, survey.total(Survey.FIRE) / 5.0), this::spark);
            if (FALLS.get(this)) spawn(Survey.FALL, 70 * much * Math.min(1, survey.total(Survey.FALL) / 6.0), this::spray);
            if (DRIFT.get(this) && around.speed > 0.9) spawn(Survey.LOOSE, 70 * much * Math.min(1, survey.total(Survey.LOOSE) / 200.0) * Math.min(1, around.speed - 0.7), this::drift);
            if (RIPPLES.get(this) && around.rain > 0.15) rain(eye, much);
            if (BREATH.get(this) || STEPS.get(this)) bodies(mc, eye);
            motes.tick(level, around);
            haze();
            mist();
        }

        private interface Maker { void make(BlockPos at); }

        /** 平均每秒这么多个，从扫到的地方里随便挑；太远的不要。 */
        private void spawn(int kind, double perSecond, Maker maker) {
            double n = perSecond / 20;
            int count = (int) n + (random.nextDouble() < n - (int) n ? 1 : 0);
            Vec3 eye = around.eye;
            for (int i = 0; i < count; i++) for (int tries = 0; tries < 5; tries++) {
                BlockPos p = survey.pick(kind, random);
                if (p == null) return;
                if (p.distToCenterSqr(eye) > 30 * 30) continue;
                maker.make(p);
                break;
            }
        }

        private double r(double half) { return (random.nextDouble() * 2 - 1) * half; }

        // ---- 各种小东西 ----

        private void leaf(BlockPos p) {
            BlockState s = level.getBlockState(p);
            if (!s.is(BlockTags.LEAVES)) return;
            int c = Minecraft.getInstance().getBlockColors().getColor(s, level, p, 0);
            if (c == -1) c = s.getMapColor(level, p).col;
            // 地图色、染色都比贴图亮；有的叶子已经黄了
            c = shade(c, 0.62 + random.nextDouble() * 0.25);
            if (random.nextInt(5) == 0) c = blend(c, 0xB08A3A, 0.6);
            motes.add(Motes.LEAF, Motes.FALL, p.getX() + random.nextDouble(), p.getY() - 0.08, p.getZ() + random.nextDouble(),
                    0, -0.02, 0, 0.11 + random.nextDouble() * 0.05, 0, 600, c, 1);
        }

        private void firefly(BlockPos p) {
            if (motes.count(Motes.FLY) >= 40 * AMOUNT.get(this) || level.getBrightness(LightLayer.SKY, p.above()) < 9 || level.getBrightness(LightLayer.BLOCK, p.above()) > 7) return;
            motes.add(Motes.GLOW, Motes.FLY, p.getX() + 0.5 + r(1), p.getY() + 1.3 + random.nextDouble() * 1.6, p.getZ() + 0.5 + r(1),
                    r(0.02), 0, r(0.02), 0.34, 0, 160 + random.nextInt(160), random.nextInt(4) == 0 ? 0xE8FF6A : 0xC8FF50, 1);
        }

        private void pollen(BlockPos p) {
            if (level.getBrightness(LightLayer.SKY, p) < 10) return;
            motes.add(Motes.GLOW, Motes.FLOAT, p.getX() + 0.5 + r(1.2), p.getY() + 0.5 + random.nextDouble() * 0.7, p.getZ() + 0.5 + r(1.2),
                    r(0.004), 0.004 + random.nextDouble() * 0.005, r(0.004), 0.085, 0, 120 + random.nextInt(80), 0xFFF0B0, 0.55);
        }

        private void spark(BlockPos p) {
            BlockState s = level.getBlockState(p);
            boolean lava = s.getFluidState().is(FluidTags.LAVA);
            if (!lava && !(s.getBlock() instanceof BaseFireBlock) && !CampfireBlock.isLitCampfire(s)) return;
            if (lava && random.nextInt(3) != 0) return;
            motes.add(Motes.GLOW, Motes.RISE, p.getX() + 0.5 + r(0.3), p.getY() + (lava ? 1 : 0.6), p.getZ() + 0.5 + r(0.3),
                    r(0.015), 0.05 + random.nextDouble() * 0.05, r(0.015), 0.1 + random.nextDouble() * 0.05, 0, 28 + random.nextInt(36),
                    s.is(Blocks.SOUL_FIRE) || s.is(Blocks.SOUL_CAMPFIRE) ? 0x5AD8FF : random.nextInt(3) == 0 ? 0xFFC860 : 0xFF8A30, 1);
        }

        private void spray(BlockPos p) {
            // 水柱外面、水面以上才看得见
            double x = p.getX() + 0.5 + r(1.7), z = p.getZ() + 0.5 + r(1.7);
            BlockPos at = BlockPos.containing(x, p.getY() + 1, z);
            if (!level.getBlockState(at).isAir()) return;
            FluidState under = level.getFluidState(at.below());
            double y = under.isEmpty() ? p.getY() + 0.3 : p.getY() + under.getHeight(level, at.below()) + 0.05;
            double ox = x - p.getX() - 0.5, oz = z - p.getZ() - 0.5;
            if (random.nextInt(3) == 0) motes.add(Motes.DROP, Motes.BALL, x, y, z, ox * 0.05 + r(0.03), 0.1 + random.nextDouble() * 0.13, oz * 0.05 + r(0.03),
                    0.035 + random.nextDouble() * 0.025, 0, 24, 0xE8F4FF, 0.85);
            else motes.add(Motes.PUFF, Motes.FLOAT, x, y + 0.1, z, ox * 0.015, 0.015 + random.nextDouble() * 0.025, oz * 0.015,
                    0.3 + random.nextDouble() * 0.25, 0.02, 30 + random.nextInt(26), 0xF2F8FF, 0.12);
        }

        private void drift(BlockPos p) {
            if (level.getBrightness(LightLayer.SKY, p.above()) < 14) return;
            BlockState s = level.getBlockState(p);
            boolean snow = s.is(BlockTags.SNOW);
            motes.add(Motes.STREAK, Motes.FLOAT, p.getX() + random.nextDouble(), p.getY() + (s.getBlock() instanceof SnowLayerBlock ? 0.25 : 1.1) + random.nextDouble() * random.nextDouble() * 1.4, p.getZ() + random.nextDouble(),
                    around.wind.x * 0.11, 0.002, around.wind.z * 0.11, 0.7 + random.nextDouble() * 0.9, 0.012, 26 + random.nextInt(24), snow ? 0xF2F7FF : shade(s.getMapColor(level, p).col, 0.9), snow ? 0.42 : 0.4);
        }

        /** 雨点落下的地方：水面一圈圈，硬地上小水花。只落在头顶没遮挡的格子上。 */
        private void rain(Vec3 eye, double much) {
            int n = (int) Math.round(9 * much * around.rain);
            for (int i = 0; i < n; i++) {
                double far = 2 + random.nextDouble() * 13, turn = random.nextDouble() * Math.PI * 2;
                double x = eye.x + Math.cos(turn) * far, z = eye.z + Math.sin(turn) * far;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
                if (Math.abs(top - eye.y) > 12) continue;
                BlockPos p = BlockPos.containing(x, top - 1, z);
                if (level.getBiome(p).value().getPrecipitationAt(p) != Biome.Precipitation.RAIN) continue;
                BlockState s = level.getBlockState(p);
                FluidState f = s.getFluidState();
                if (f.is(FluidTags.WATER)) {
                    motes.add(Motes.RING, Motes.STILL, x, p.getY() + f.getHeight(level, p) + 0.015, z, 0, 0, 0, 0.06, 0.03, 14, 0xE8F4FF, 0.95);
                    if (random.nextInt(4) == 0) motes.add(Motes.DROP, Motes.BALL, x, p.getY() + 1, z, r(0.02), 0.1, r(0.02), 0.022, 0, 12, 0xDCEBFA, 0.8);
                } else if (s.isFaceSturdy(level, p, Direction.UP)) {
                    if (s.is(BlockTags.MINEABLE_WITH_PICKAXE)) motes.add(Motes.RING, Motes.STILL, x, top + 0.015, z, 0, 0, 0, 0.03, 0.02, 7, 0xE8F4FF, 0.5);
                    for (int k = 0; k < 2; k++) motes.add(Motes.DROP, Motes.BALL, x, top + 0.03, z, r(0.05), 0.07 + random.nextDouble() * 0.05, r(0.05), 0.017, 0, 10, 0xDCEBFA, 0.7);
                }
            }
        }

        // ---- 人和动物 ----

        private void bodies(Minecraft mc, Vec3 eye) {
            for (Entity e : level.entitiesForRendering()) {
                if (!(e instanceof LivingEntity b) || e.distanceToSqr(eye) > 20 * 20 || e.isInvisible() || e.isSpectator() || !b.isAlive()) continue;
                if (STEPS.get(this)) step(b);
                if (BREATH.get(this)) breathe(mc, b);
            }
        }

        private void step(LivingEntity b) {
            int foot = strides.step(b);
            if (foot == 0 || b.isInWater()) return;
            BlockPos under = b.getOnPos();
            BlockState s = level.getBlockState(under), in = level.getBlockState(b.blockPosition());
            if (in.is(BlockTags.SNOW)) s = in;
            boolean snow = s.is(BlockTags.SNOW), sand = s.is(BlockTags.SAND), dry = snow || sand || s.is(Blocks.GRAVEL) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.RED_SAND) || s.is(Blocks.SOUL_SAND);
            if (!dry) return;
            Vec3 go = strides.way(b);
            int c = snow ? 0xF4F8FF : s.getMapColor(level, under).col;
            double fast = Math.min(1, go.length() / 0.28), wide = b.getBbWidth();
            boolean wet = around.rain > 0.2 && level.isRainingAt(b.blockPosition().above());
            if (!wet) for (int i = 0, n = fast > 0.75 ? 3 : random.nextInt(2); i < n; i++)
                motes.add(Motes.PUFF, Motes.FLOAT, b.getX() + r(0.15), b.getY() + 0.08, b.getZ() + r(0.15), r(0.012) - go.x * 0.1, 0.008 + random.nextDouble() * 0.012, r(0.012) - go.z * 0.1,
                        0.11 + 0.08 * fast, 0.011, 14 + random.nextInt(12), c, 0.34);
            if (!(snow || sand) || !(b instanceof Player || b instanceof PathfinderMob && b.getBbHeight() > 1.4)) return;
            double len = go.horizontalDistance();
            if (len < 1e-3) return;
            double fx = go.x / len, fz = go.z / len, side = wide * 0.2 * foot;
            double x = b.getX() - fz * side, z = b.getZ() + fx * side;
            // 台阶边上脚印会悬空：印子的四头底下都得是一样高的地
            for (int i = -1; i <= 1; i += 2) if (!flat(x + fx * 0.18 * i, b.getY(), z + fz * 0.18 * i)) return;
            motes.add(Motes.PRINT, Motes.STILL, x, b.getY() + 0.012, z, fx, 0, fz, Math.min(0.2, wide * 0.29), 0, 400, shade(c, snow ? 0.62 : 0.6), snow ? 0.5 : 0.42);
        }

        private boolean flat(double x, double y, double z) {
            for (int down = 0; down < 2; down++) {
                BlockPos p = BlockPos.containing(x, y - down * 0.5 + 0.01, z);
                VoxelShape shape = level.getBlockState(p).getCollisionShape(level, p);
                if (!shape.isEmpty()) return Math.abs(p.getY() + shape.max(Direction.Axis.Y) - y) < 0.02;
            }
            return false;
        }

        private static boolean breathes(LivingEntity b) {
            return b instanceof Player || b instanceof PathfinderMob && !b.isInvertedHealAndHarm() && !b.fireImmune() && !(b instanceof AbstractGolem) && !(b instanceof WaterAnimal) && b.getBbHeight() > 0.8;
        }

        private void breathe(Minecraft mc, LivingEntity b) {
            if (!breathes(b) || b.isUnderWater()) return;
            boolean moving = b.isSprinting();
            int wait = breathing.computeIfAbsent(b, k -> random.nextInt(60)) - 1;
            if (wait <= -7) wait = (moving ? 26 : 58) + random.nextInt(14);
            breathing.put(b, wait);
            if (wait >= 0 || !cold(b)) return;
            boolean self = b == mc.getCameraEntity() && !mc.gameRenderer.getMainCamera().isDetached();
            Vec3 look = b.getViewVector(1), mouth = b.getEyePosition().add(look.scale(self ? 0.55 : b.getBbWidth() * 0.55)).add(0, self ? -0.3 : -b.getBbHeight() * 0.08, 0);
            motes.add(Motes.PUFF, Motes.FLOAT, mouth.x + r(0.03), mouth.y + r(0.02), mouth.z + r(0.03), look.x * 0.035 + b.getX() - b.xo, look.y * 0.03 + 0.006, look.z * 0.035 + b.getZ() - b.zo,
                    0.06, 0.012, 22 + random.nextInt(8), 0xF0F5FF, self ? 0.12 : 0.36);
        }

        private boolean cold(LivingEntity b) {
            BlockPos p = b.blockPosition();
            if (level.getBrightness(LightLayer.BLOCK, p) > 11 || level.dimensionType().ultraWarm()) return false;
            return level.getBiome(p).value().coldEnoughToSnow(p) || level.dimensionType().hasSkyLight() && p.getY() > 190;
        }

        // ---- 全屏的两样，默认关 ----

        private void haze() {
            boolean hot = HEAT.get(this) && around.warm > 1.4 && around.night < 0.1 && around.rain < 0.1 && around.open > 0.3;
            hazeNow += ((hot ? 1 : 0) - hazeNow) * 0.03F;
            if (hazeNow > 0.02 && haze == 0) haze = ClientShaders.screen("gdynworld:ambient/heat", Shaders.screen().loop().uniform("WorldPost", 1).uniform("PostOrder", 150).param(0, 0));
            if (haze == 0) return;
            if (hazeNow < 0.01) {
                ClientShaders.stop(haze);
                haze = 0;
            } else ClientShaders.set(haze, "Params", hazeNow * (float) Math.min(1.5, 0.5 + 0.5 * AMOUNT.get(this)), 0, 0, 0);
        }

        /** 清晨：湿的地方日出前后起雾，太阳一高就散。 */
        private void mist() {
            float day = (level.getDayTime() % 24000) / 1000F, dawn = Math.max(Mth.clamp((day - 22) / 1.2F, 0, 1), Mth.clamp((2.2F - day) / 1.6F, 0, 1));
            float want = MIST.get(this) && around.sky && around.damp > 0.5 && around.warm < 1.2 ? dawn * around.open * (float) Math.min(1, 0.6 + 0.2 * AMOUNT.get(this)) : 0;
            mistNow += (want - mistNow) * 0.02F;
            if (mistNow < 0.01) ClientEnv.clear("core:ambient_mist");
            else {
                ClientEnv.set("core:ambient_mist", ClientEnv.Look.of().fogRange(4, 110), mistNow * 0.85);
                // 贴着地一团团慢慢挪的
                Maker bank = p -> motes.add(Motes.PUFF, Motes.FLOAT, p.getX() + 0.5 + r(1), p.getY() + 1.3 + random.nextDouble() * 0.6, p.getZ() + 0.5 + r(1), 0, 0, 0,
                        1.3 + random.nextDouble() * 1.4, 0.004, 160 + random.nextInt(120), 0xE6ECF2, 0.07 * mistNow);
                spawn(Survey.GRASS, 14 * AMOUNT.get(this) * Math.min(1, survey.total(Survey.GRASS) / 300.0), bank);
            }
        }

        @Override public void renderStage(WorldDraw.Stage stage, WorldDraw draw) {
            if (stage == WorldDraw.Stage.PARTICLES && now == this) motes.draw(draw);
        }

        static int shade(int c, double k) {
            return (int) Math.min(255, (c >> 16 & 255) * k) << 16 | (int) Math.min(255, (c >> 8 & 255) * k) << 8 | (int) Math.min(255, (c & 255) * k);
        }

        static int blend(int a, int b, double k) {
            int out = 0;
            for (int s = 0; s < 24; s += 8) out |= (int) Mth.lerp(k, a >> s & 255, b >> s & 255) << s;
            return out;
        }

        // ---- 身边是什么样 ----

        /** 镜头身边的风、天气、有没有遮挡。慢的那几样每半秒看一次，数都是平滑过的。 */
        public static final class Around {
            public Vec3 eye = Vec3.ZERO;
            /** 风往哪吹，格/秒；多大；阵风 0～1。 */
            public Vec3 wind = Vec3.ZERO;
            public double speed, gust;
            /** 头顶敞开多少（树冠算敞开）、天有多黑、雨多大、气温、多潮。 */
            public float open = 1, night, rain, warm = 0.8F, damp = 0.4F;
            public boolean sky, liquid, ocean, forest, swamp, covered;
            Biome biome;
            /** 屋顶的顶面在镜头上面几格。 */
            public int roofUp = 99;
            private float openTo = 1;
            private int age;

            void tick(ClientLevel level, Vec3 eye) {
                this.eye = eye;
                double t = level.getGameTime() / 20.0;
                rain = level.getRainLevel(1);
                night = Mth.clamp((0.75F - level.getSkyDarken(1)) / 0.45F, 0, 1);
                gust = Mth.clamp(0.5 + 0.34 * Math.sin(t * 0.23) + 0.26 * Math.sin(t * 0.61 + 1.3) + 0.14 * Math.sin(t * 1.37 + 4), 0, 1);
                speed = (0.45 + 1.1 * gust + rain * 0.8 + level.getThunderLevel(1) * 1.2) * (1 + Mth.clamp((eye.y - 90) / 90, 0, 1.2));
                // 和天穹光影里草木摆的方向一样，左右慢慢偏
                double turn = 0.513 + 0.35 * Math.sin(t * 0.05);
                wind = new Vec3(Math.cos(turn) * speed, 0, Math.sin(turn) * speed);
                if (age++ % 10 == 0) look(level, BlockPos.containing(eye));
                open += (openTo - open) * 0.12F;
            }

            private void look(ClientLevel level, BlockPos at) {
                sky = level.dimensionType().hasSkyLight() && !level.dimensionType().hasCeiling();
                liquid = !level.getFluidState(at).isEmpty();
                var b = level.getBiome(at);
                biome = b.value();
                warm = biome.getBaseTemperature();
                damp = biome.getModifiedClimateSettings().downfall();
                ocean = b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_BEACH);
                forest = b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA) || b.is(BiomeTags.IS_JUNGLE);
                swamp = b.is(net.minecraft.world.level.biome.Biomes.SWAMP) || b.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP);
                covered = false;
                roofUp = 99;
                if (!sky) {
                    openTo = 0;
                    return;
                }
                int free = 0;
                BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    int x = at.getX() + dx * 3, z = at.getZ() + dz * 3, top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    BlockState s = top <= at.getY() + 1 ? null : level.getBlockState(p.set(x, top - 1, z));
                    if (s == null || s.is(BlockTags.LEAVES)) free++;
                    else if (dx == 0 && dz == 0) {
                        covered = true;
                        roofUp = top - at.getY();
                    }
                }
                openTo = free / 25F * (covered ? 0.45F : 1);
                if (covered && level.getBrightness(LightLayer.SKY, at) == 0) openTo = 0;
            }

            Vec3 windAt(double x, double y, double z) {
                return Airflow.still() ? wind : wind.add(Airflow.at(new Vec3(x, y, z)));
            }
        }

        // ---- 扫方块 ----

        /** 附近哪里有树叶、花、草、火、瀑布脚、沙雪。区段变了才重扫，每刻最多两段，每段每种最多记 {@link #KEEP} 处。 */
        public static final class Survey {
            public static final int LEAF = 0, FLOWER = 1, GRASS = 2, FIRE = 3, FALL = 4, LOOSE = 5, KINDS = 6, KEEP = 40;

            private static final class Cell {
                final long[][] at = new long[KINDS][];
                final int[] seen = new int[KINDS];
            }

            private final Map<Long, Cell> cells = new HashMap<>();
            private final long[][] all = new long[KINDS][0];
            private final int[] totals = new int[KINDS];
            private final long[] keep = new long[KINDS * KEEP];
            private final int[] seen = new int[KINDS];
            private final Random random = new Random(7);
            private SpatialData.Subscription sub;
            private boolean dirty;
            /** 瀑布脚变过几次，声音按它重新分堆。 */
            public int version;

            void close() {
                if (sub == null) return;
                sub.close();
                sub = null;
                cells.clear();
                dirty = true;
                merge();
            }

            public int total(int kind) { return totals[kind]; }

            public long[] all(int kind) { return all[kind]; }

            public BlockPos pick(int kind, Random random) {
                long[] a = all[kind];
                return a.length == 0 ? null : BlockPos.of(a[random.nextInt(a.length)]);
            }

            void tick(ClientLevel level) {
                if (sub == null) sub = SpatialData.subscribe(() -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), 2, 1, 1);
                sub.poll(key -> scan(level, key), 2);
                if (dirty) merge();
            }

            private void merge() {
                dirty = false;
                version++;
                if (sub != null) {
                    var c = SectionPos.of(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
                    cells.keySet().removeIf(k -> Math.abs(SectionPos.x(k) - c.x()) > 2 || Math.abs(SectionPos.z(k) - c.z()) > 2 || Math.abs(SectionPos.y(k) - c.y()) > 1);
                }
                for (int k = 0; k < KINDS; k++) {
                    int n = 0, sum = 0;
                    for (Cell c : cells.values()) {
                        n += c.at[k].length;
                        sum += c.seen[k];
                    }
                    long[] out = n == 0 ? new long[0] : new long[n];
                    int i = 0;
                    if (n > 0) for (Cell c : cells.values()) {
                        System.arraycopy(c.at[k], 0, out, i, c.at[k].length);
                        i += c.at[k].length;
                    }
                    all[k] = out;
                    totals[k] = sum;
                }
            }

            private static boolean matters(BlockState s) {
                return s.is(BlockTags.LEAVES) || s.getBlock() instanceof FlowerBlock || s.getBlock() instanceof GrassBlock || s.getBlock() instanceof BaseFireBlock || s.getBlock() instanceof CampfireBlock
                        || !s.getFluidState().isEmpty() || s.is(BlockTags.SAND) || s.is(BlockTags.SNOW);
            }

            private void scan(ClientLevel level, long key) {
                int sx = SectionPos.x(key), sy = SectionPos.y(key), sz = SectionPos.z(key);
                var chunk = level.getChunkSource().getChunkNow(sx, sz);
                int index = level.getSectionIndexFromSectionY(sy);
                Cell was = cells.get(key);
                if (chunk == null || index < 0 || index >= chunk.getSectionsCount() || chunk.getSection(index).hasOnlyAir() || !chunk.getSection(index).maybeHas(Survey::matters)) {
                    if (cells.remove(key) != null) dirty = true;
                    return;
                }
                var here = chunk.getSection(index);
                java.util.Arrays.fill(seen, 0);
                int x0 = sx << 4, y0 = sy << 4, z0 = sz << 4;
                BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState s = here.getBlockState(x, y, z);
                    if (s.isAir() || !matters(s)) continue;
                    p.set(x0 + x, y0 + y, z0 + z);
                    if (s.is(BlockTags.LEAVES)) {   // 樱花原版自己会落
                        if (!(s.getBlock() instanceof CherryLeavesBlock) && beside(level, here, p, y, -1).isAir()) put(LEAF, p);
                        continue;
                    }
                    FluidState f = s.getFluidState();
                    if (!f.isEmpty()) {
                        if (f.is(FluidTags.LAVA)) {
                            if (beside(level, here, p, y, 1).isAir()) put(FIRE, p);
                        } else if (falling(f) && !falling(beside(level, here, p, y, -1).getFluidState()) && falling(beside(level, here, p, y, 1).getFluidState())) put(FALL, p);
                        continue;
                    }
                    if (s.getBlock() instanceof FlowerBlock) put(FLOWER, p);
                    else if (s.getBlock() instanceof BaseFireBlock || CampfireBlock.isLitCampfire(s)) put(FIRE, p);
                    else if (!beside(level, here, p, y, 1).blocksMotion()) {
                        if (s.getBlock() instanceof GrassBlock) put(GRASS, p);
                        else if (s.is(BlockTags.SAND) || s.is(BlockTags.SNOW)) put(LOOSE, p);
                    }
                }
                Cell c = new Cell();
                boolean same = was != null;
                for (int k = 0; k < KINDS; k++) {
                    c.seen[k] = seen[k];
                    c.at[k] = java.util.Arrays.copyOfRange(keep, k * KEEP, k * KEEP + Math.min(KEEP, seen[k]));
                    same &= was != null && was.seen[k] == seen[k] && (seen[k] > KEEP || java.util.Arrays.equals(was.at[k], c.at[k]));
                }
                if (same) return;   // 多半只是光照变了
                cells.put(key, c);
                dirty = true;
            }

            private static boolean falling(FluidState f) {
                return f.is(FluidTags.WATER) && f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING);
            }

            private static BlockState beside(ClientLevel level, net.minecraft.world.level.chunk.LevelChunkSection here, BlockPos p, int y, int up) {
                int to = y + up;
                return to >= 0 && to < 16 ? here.getBlockState(p.getX() & 15, to, p.getZ() & 15) : level.getBlockState(new BlockPos(p.getX(), p.getY() + up, p.getZ()));
            }

            /** 蓄水池抽样：记满了以后，后来的按机会换掉前面的，挑出来的处处均匀。 */
            private void put(int kind, BlockPos p) {
                int n = seen[kind]++;
                int slot = n < KEEP ? n : random.nextInt(n + 1);
                if (slot < KEEP) keep[kind * KEEP + slot] = p.asLong();
            }
        }

        // ---- 脚步 ----

        /** 一步一步：走够一步报一次左脚（-1）或右脚（1）。 */
        public static final class Strides {
            private static final class Track {
                double x, z, left, dx, dz;
                int foot = 1;
            }

            private final Map<Entity, Track> tracks = new WeakHashMap<>();

            public void clear() { tracks.clear(); }

            public int step(LivingEntity b) {
                Track t = tracks.get(b);
                if (t == null) {
                    tracks.put(b, t = new Track());
                    t.x = b.getX();
                    t.z = b.getZ();
                }
                double dx = b.getX() - t.x, dz = b.getZ() - t.z, far = Math.sqrt(dx * dx + dz * dz);
                t.x = b.getX();
                t.z = b.getZ();
                if (far > 3 || !b.onGround() || b.isPassenger() || b.isCrouching()) return 0;
                t.dx = dx;
                t.dz = dz;
                t.left -= far;
                if (t.left > 0 || far < 0.02) return 0;
                t.left = Math.max(0.75, far * 3.2);
                return t.foot = -t.foot;
            }

            public Vec3 way(LivingEntity b) {
                Track t = tracks.get(b);
                return t == null ? Vec3.ZERO : new Vec3(t.dx, 0, t.dz);
            }
        }

        // ---- 小东西 ----

        /** 几百个小东西，一列一个数。每刻挪一次，每帧在两刻之间取中间，拼成一块网格一次画完。 */
        static final class Motes {
            /** 长什么样，和着色器里的编号一致。 */
            static final int PUFF = 0, GLOW = 1, LEAF = 2, STREAK = 3, RING = 4, PRINT = 5, DROP = 6;
            /** 怎么动。 */
            static final int FALL = 0, FLOAT = 1, FLY = 2, RISE = 3, STILL = 4, BALL = 5;
            private static final int MOST = 1000;

            private final double[] x = new double[MOST], y = new double[MOST], z = new double[MOST], ox = new double[MOST], oy = new double[MOST], oz = new double[MOST];
            private final float[] vx = new float[MOST], vy = new float[MOST], vz = new float[MOST], size = new float[MOST], was = new float[MOST], grow = new float[MOST], alpha = new float[MOST], lit = new float[MOST], turn = new float[MOST], spin = new float[MOST];
            private final int[] kind = new int[MOST], move = new int[MOST], color = new int[MOST], age = new int[MOST], life = new int[MOST], id = new int[MOST];
            private final boolean[] down = new boolean[MOST];
            private final int[] counts = new int[6];
            private final Random random = new Random();
            private int n, next;
            private long clock;

            void clear() {
                n = 0;
                java.util.Arrays.fill(counts, 0);
            }

            int count(int how) { return counts[how]; }

            int size() { return n; }

            void add(int kind, int move, double px, double py, double pz, double sx, double sy, double sz, double size, double grow, int life, int color, double alpha) {
                if (n >= MOST) return;
                int i = n++;
                this.kind[i] = kind;
                this.move[i] = move;
                counts[move]++;
                x[i] = ox[i] = px;
                y[i] = oy[i] = py;
                z[i] = oz[i] = pz;
                vx[i] = (float) sx;
                vy[i] = (float) sy;
                vz[i] = (float) sz;
                this.size[i] = was[i] = (float) size;
                this.grow[i] = (float) grow;
                this.life[i] = life;
                this.color[i] = color;
                this.alpha[i] = (float) alpha;
                age[i] = 0;
                down[i] = false;
                id[i] = next = next + 1 & 63;
                turn[i] = random.nextFloat() * 6.28F;
                spin[i] = (random.nextFloat() - 0.5F) * 0.3F;
                lit[i] = -1;
            }

            private void drop(int i) {
                counts[move[i]]--;
                int l = --n;
                x[i] = x[l]; y[i] = y[l]; z[i] = z[l];
                ox[i] = ox[l]; oy[i] = oy[l]; oz[i] = oz[l];
                vx[i] = vx[l]; vy[i] = vy[l]; vz[i] = vz[l];
                size[i] = size[l]; was[i] = was[l]; grow[i] = grow[l]; alpha[i] = alpha[l]; lit[i] = lit[l]; turn[i] = turn[l]; spin[i] = spin[l];
                kind[i] = kind[l]; move[i] = move[l]; color[i] = color[l]; age[i] = age[l]; life[i] = life[l]; id[i] = id[l]; down[i] = down[l];
            }

            void tick(ClientLevel level, Around around) {
                clock++;
                BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
                float day = level.getSkyDarken(1);
                for (int i = n - 1; i >= 0; i--) {
                    ox[i] = x[i];
                    oy[i] = y[i];
                    oz[i] = z[i];
                    was[i] = size[i];
                    double far = around.eye.distanceToSqr(x[i], y[i], z[i]);
                    if (++age[i] >= life[i] || far > 44 * 44) {
                        drop(i);
                        continue;
                    }
                    size[i] += grow[i];
                    boolean own = kind[i] == GLOW;   // 自己发光的不看光照
                    if (lit[i] < 0 || !own && (clock + i & 7) == 0) {
                        p.set(x[i], y[i] + 0.05, z[i]);
                        float sky = level.getBrightness(LightLayer.SKY, p) / 15F, block = level.getBrightness(LightLayer.BLOCK, p) / 15F;
                        lit[i] = own ? 1 : 0.1F + 0.9F * Math.max(sky * sky * day, block * block);
                    }
                    if (move[i] == STILL || down[i]) continue;
                    double t = clock * 0.05 + id[i] * 1.7;
                    Vec3 wind = move[i] == BALL || move[i] == FLY ? Vec3.ZERO : around.windAt(x[i], y[i], z[i]);
                    switch (move[i]) {
                        case FALL -> {   // 打着旋飘：横着来回荡，荡到头时掉得慢
                            turn[i] += spin[i];
                            double sway = Math.sin(t * 2.1), k = 0.09;
                            vx[i] += (float) ((wind.x * 0.028 + Math.cos(turn[i] * 0.4 + id[i]) * sway * 0.045 - vx[i]) * k);
                            vz[i] += (float) ((wind.z * 0.028 + Math.sin(turn[i] * 0.4 + id[i]) * sway * 0.045 - vz[i]) * k);
                            vy[i] += (float) ((-0.05 - 0.03 * Math.abs(Math.cos(t * 2.1)) - vy[i]) * 0.12);
                        }
                        case FLOAT -> {
                            double k = kind[i] == STREAK ? 0.02 : 0.05;
                            vx[i] += (float) ((wind.x * 0.035 - vx[i]) * k);
                            vz[i] += (float) ((wind.z * 0.035 - vz[i]) * k);
                            vy[i] *= 0.97F;
                            if (kind[i] == GLOW) {
                                vx[i] += (float) (Math.sin(t * 1.3) * 0.0006);
                                vy[i] += (float) (Math.sin(t * 0.9 + 2) * 0.0005 + 0.0001);
                            }
                        }
                        case FLY -> {
                            vx[i] = (float) (vx[i] * 0.94 + (random.nextFloat() - 0.5) * 0.012);
                            vy[i] = (float) (vy[i] * 0.94 + (random.nextFloat() - 0.5) * 0.007);
                            vz[i] = (float) (vz[i] * 0.94 + (random.nextFloat() - 0.5) * 0.012);
                        }
                        case RISE -> {
                            vx[i] += (float) ((wind.x * 0.02 + Math.sin(t * 5 + id[i]) * 0.05 - vx[i]) * 0.06);
                            vz[i] += (float) ((wind.z * 0.02 + Math.cos(t * 4.3 + id[i] * 2) * 0.05 - vz[i]) * 0.06);
                            vy[i] = vy[i] * 0.985F;
                        }
                        default -> vy[i] -= 0.022F;
                    }
                    double nx = x[i] + vx[i], ny = y[i] + vy[i], nz = z[i] + vz[i];
                    p.set(nx, ny, nz);
                    BlockState s = level.getBlockState(p);
                    FluidState f = s.getFluidState();
                    if (!s.isAir()) {
                        double top = Double.NEGATIVE_INFINITY;
                        VoxelShape shape = s.is(BlockTags.LEAVES) ? net.minecraft.world.phys.shapes.Shapes.empty() : s.getCollisionShape(level, p);
                        if (!shape.isEmpty()) top = p.getY() + shape.max(Direction.Axis.Y);
                        else if (!f.isEmpty()) top = p.getY() + f.getHeight(level, p);
                        if (ny < top) {
                            if (y[i] >= top - 0.12 && vy[i] <= 0) {   // 从上面落下来的
                                if (move[i] == BALL) {
                                    drop(i);
                                    continue;
                                }
                                y[i] = top + 0.02;
                                if (move[i] == FALL) {
                                    down[i] = true;
                                    x[i] = nx;
                                    z[i] = nz;
                                    life[i] = Math.min(life[i], age[i] + 90 + random.nextInt(80));
                                    continue;
                                }
                                vy[i] = Math.abs(vy[i]) * 0.3F;
                                ny = y[i];
                            } else if (move[i] == BALL) {
                                drop(i);
                                continue;
                            } else {   // 撞墙：横着停下
                                vx[i] *= -0.2F;
                                vz[i] *= -0.2F;
                                if (move[i] == FLY) vy[i] = Math.abs(vy[i]) + 0.01F;
                                nx = x[i];
                                nz = z[i];
                                ny = move[i] == FALL ? y[i] + vy[i] : y[i];
                            }
                        }
                    }
                    x[i] = nx;
                    y[i] = ny;
                    z[i] = nz;
                }
            }

            void draw(WorldDraw draw) {
                if (n == 0) return;
                Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
                Vec3 cam = draw.camera();
                var l = camera.getLeftVector();
                var u = camera.getUpVector();
                var f = camera.getLookVector();
                float partial = draw.partialTick();
                Mesh m = new Mesh();
                double time = clock + partial;
                for (int i = 0; i < n; i++) {
                    double px = Mth.lerp(partial, ox[i], x[i]) - cam.x, py = Mth.lerp(partial, oy[i], y[i]) - cam.y, pz = Mth.lerp(partial, oz[i], z[i]) - cam.z;
                    float s = Mth.lerp(partial, was[i], size[i]);
                    double ahead = px * f.x + py * f.y + pz * f.z;
                    if (ahead < -s) continue;
                    double far = Math.sqrt(px * px + py * py + pz * pz);
                    // 刚出来和快没了时淡入淡出；远处的也淡掉，不会突然冒出来
                    float a = age[i] + partial, left = life[i] - a;
                    double show = alpha[i] * Math.min(1, left / (life[i] > 200 ? 50 : life[i] * 0.55)) * Mth.clamp((34 - far) / 8, 0, 1);
                    switch (move[i]) {
                        case FLOAT -> show *= Math.min(1, a / (kind[i] == PUFF ? life[i] > 100 ? 40 : 3 : 14));
                        case FLY -> {
                            double b = Math.sin(time * 0.045 + id[i] * 2.4) * Math.sin(time * 0.017 + id[i]);
                            show *= Math.min(1, a / 20) * (0.08 + 0.92 * Mth.smoothstep(Mth.clamp(b * 2.4 + 0.45, 0, 1)));
                        }
                        default -> {}
                    }
                    if (kind[i] == PUFF || kind[i] == STREAK) show *= Mth.clamp((ahead - 0.15) / (kind[i] == PUFF && s < 0.2 ? 0.3 : 1.2), 0, 1);   // 别糊在脸上
                    if (show < 0.01) continue;
                    double light = lit[i];
                    int c = color[i], argb = (int) (Math.min(1, show) * 255) << 24 | (int) ((c >> 16 & 255) * light) << 16 | (int) ((c >> 8 & 255) * light) << 8 | (int) ((c & 255) * light);
                    double ax, ay, az, bx, by, bz;
                    switch (kind[i]) {
                        case LEAF -> {
                            double w = down[i] ? turn[i] : turn[i] + spin[i] * partial, cos = Math.cos(w), sin = Math.sin(w);
                            double tilt = down[i] ? 0 : 0.9 * Math.sin(time * 0.105 + id[i] * 1.7), ct = Math.cos(tilt), st = Math.sin(tilt);
                            ax = cos * s; ay = 0; az = sin * s;
                            bx = -sin * ct * s; by = st * s; bz = cos * ct * s;
                        }
                        case RING -> {
                            ax = s; ay = 0; az = 0;
                            bx = 0; by = 0; bz = s;
                        }
                        case PRINT -> {   // 速度那三个数放的是朝哪边走
                            ax = -vz[i] * s * 0.55; ay = 0; az = vx[i] * s * 0.55;
                            bx = vx[i] * s; by = 0; bz = vz[i] * s;
                        }
                        case STREAK -> {
                            double len = Math.max(1e-4, Math.sqrt(vx[i] * vx[i] + vz[i] * vz[i]));
                            ax = vx[i] / len * s * 2.2; ay = 0; az = vz[i] / len * s * 2.2;
                            // 竖着的那边朝镜头
                            double cx = -az * py, cy = az * px - ax * pz, cz = ax * py, cl = Math.max(1e-4, Math.sqrt(cx * cx + cy * cy + cz * cz)) / (s * 0.42);
                            bx = cx / cl; by = cy / cl; bz = cz / cl;
                        }
                        default -> {
                            ax = l.x * s; ay = l.y * s; az = l.z * s;
                            bx = u.x * s; by = u.y * s; bz = u.z * s;
                        }
                    }
                    double u0 = kind[i] * 2, v0 = id[i] * 2;
                    m.vertex(px - ax - bx, py - ay - by, pz - az - bz, u0, v0, argb);
                    m.vertex(px + ax - bx, py + ay - by, pz + az - bz, u0 + 1, v0, argb);
                    m.vertex(px + ax + bx, py + ay + by, pz + az + bz, u0 + 1, v0 + 1, argb);
                    m.vertex(px - ax - bx, py - ay - by, pz - az - bz, u0, v0, argb);
                    m.vertex(px + ax + bx, py + ay + by, pz + az + bz, u0 + 1, v0 + 1, argb);
                    m.vertex(px - ax + bx, py - ay + by, pz - az + bz, u0, v0 + 1, argb);
                }
                if (m.vertices() > 0) draw.shaderMesh("gdynworld:ambient/particle", m, cam, LOOK);
            }

            private static final Shaders.Look LOOK = Shaders.billboard(1).loop();
        }
    }
}
