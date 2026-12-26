package core.ambient;

import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientSound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 动态环境的声音：风声、树叶声、浪声、瀑布、雨落在不同东西上、洞里滴水、走路时盔甲响。跟着 {@link AmbientScene} 的总开关。
 * 声音长什么样都在 {@code lordera_sounds/ambient/*.json} 里，这里只报「风多大、敞开多少、离瀑布多近」。
 * 回声、隔墙变闷是核心算的。
 */
@Script(defaultOn = true)
public final class AmbientSounds extends RuleScript {

    public static final class Client extends ClientScript {
        private static final String ID = "gdynworld:ambient/";
        static final Param<Double> VOLUME = Param.decimal("volume", 0.7).range(0, 1.5).step(0.1).label("param.gdynworld.ambient.volume").order(0);
        static final Param<Boolean> WIND = Param.bool("wind", true).label("param.gdynworld.ambient.sound_wind").order(1);
        static final Param<Boolean> WATER = Param.bool("water", true).label("param.gdynworld.ambient.sound_water").order(2);
        static final Param<Boolean> RAIN = Param.bool("rain", true).label("param.gdynworld.ambient.sound_rain").order(3);
        static final Param<Boolean> CAVE = Param.bool("cave", true).label("param.gdynworld.ambient.sound_cave").order(4);
        static final Param<Boolean> STEPS = Param.bool("steps", true).label("param.gdynworld.ambient.sound_steps").order(5);
        static final Param<Boolean> CREATURES = Param.bool("creatures", false).label("param.gdynworld.ambient.sound_creatures").order(6);

        /** 一直响的一条：要响才开，轻到听不见就停掉，不占声道。 */
        private static final class Bed {
            final String id;
            ClientSound.Loop loop;
            double level;

            Bed(String id) { this.id = id; }

            void run(double want, double volume, String name, double value, float open) {
                level += (want - level) * 0.05;
                if (level < 0.01 && want < 0.01 || volume <= 0) {
                    stop();
                    return;
                }
                if (loop == null) loop = ClientSound.loop(ID + id);
                loop.tune(volume * level, 1);
                loop.param(name, value).param("open", 0.15 + 0.85 * open);
            }

            void stop() {
                if (loop != null) loop.stop();
                loop = null;
                level = 0;
            }
        }

        private record Fall(Vec3 at, int size) {}

        private final Bed wind = new Bed("wind"), leaves = new Bed("leaves"), surf = new Bed("surf"), roof = new Bed("roof");
        private final Map<Long, ClientSound.Loop> falls = new java.util.HashMap<>();
        private final AmbientScene.Client.Strides strides = new AmbientScene.Client.Strides();
        private final Random random = new Random();
        private int seen = -1, fallAge;
        private Object level;

        @Override public void close() { stop(); }

        private void stop() {
            AmbientScene.Client.listening = false;
            for (Bed b : List.of(wind, leaves, surf, roof)) b.stop();
            falls.values().forEach(ClientSound.Loop::stop);
            falls.clear();
            strides.clear();
            seen = -1;
            level = null;
        }

        @Override public void tick() {
            var mc = Minecraft.getInstance();
            var scene = AmbientScene.Client.now;
            double volume = VOLUME.get(this);
            if (scene == null || mc.level == null || mc.player == null || volume <= 0) {
                if (level != null) stop();
                return;
            }
            if (level != mc.level) {
                stop();
                level = mc.level;
            }
            AmbientScene.Client.listening = WIND.get(this) || WATER.get(this) || CREATURES.get(this);
            if (mc.isPaused() || !mc.level.tickRateManager().runsNormally()) return;
            var a = scene.around;
            float o = a.open;
            boolean air = !a.liquid && a.sky;
            double blow = Mth.clamp((a.speed - 0.5) / 3.2, 0, 1), trees = Math.min(1, scene.survey.total(AmbientScene.Client.Survey.LEAF) / 160.0);
            boolean windy = WIND.get(this) && air;
            double outside = 0.2 + 0.8 * a.open;
            wind.run(windy ? outside : 0, volume, "wind", blow, o);
            leaves.run(windy && trees > 0.05 ? trees * outside : 0, volume, "wind", Mth.clamp(a.gust * 0.7 + blow * 0.4, 0, 1), o);
            if (leaves.loop != null) leaves.loop.param("trees", 1);
            double t = mc.level.getGameTime() / 20.0;
            surf.run(WATER.get(this) && air ? sea(mc.level, a.eye) * outside : 0, volume, "swell", Math.pow(0.5 + 0.5 * Math.sin(t * 0.62 + 0.8 * Math.sin(t * 0.17)), 2) * (0.7 + 0.3 * Math.sin(t * 0.11)), o);
            if (surf.loop != null) surf.loop.param("sea", 1);
            roof.run(RAIN.get(this) && a.covered && wet(mc.level, a.eye) ? a.rain * Mth.clamp(1 - (a.roofUp - 3) / 7.0, 0, 1) : 0, volume, "rain", a.rain, o);
            falls(scene, volume);
            if (RAIN.get(this) && !a.liquid && a.rain > 0.15) drops(mc.level, a, volume);
            if (CAVE.get(this) && a.sky && !a.liquid && a.open < 0.02 && random.nextInt(70) == 0) drip(mc.level, a.eye, volume);
            if (STEPS.get(this)) steps(mc, a, volume);
            if (CREATURES.get(this) && air) creatures(scene, volume);
        }

        private float beach;
        private int beachAge;

        /** 离海多近，0～1：看周围一圈里海和沙滩占几成。每两秒看一次。 */
        private float sea(ClientLevel level, Vec3 eye) {
            if (beachAge++ % 40 != 0) return beach;
            int n = 0;
            for (int i = 0; i < 8; i++) for (int far = 12; far <= 36; far += 24) {
                BlockPos p = BlockPos.containing(eye.x + Math.cos(i * 0.785) * far, level.getSeaLevel(), eye.z + Math.sin(i * 0.785) * far);
                var b = level.getBiome(p);
                if (b.is(BiomeTags.IS_OCEAN) && level.getFluidState(p.below()).is(FluidTags.WATER)) n++;
            }
            return beach = Math.min(1, n / 7F) * (float) Mth.clamp(1 - (Math.abs(eye.y - level.getSeaLevel()) - 12) / 30, 0, 1);
        }

        private static boolean wet(ClientLevel level, Vec3 eye) {
            BlockPos p = BlockPos.containing(eye);
            return level.getBiome(p).value().getPrecipitationAt(p) == Biome.Precipitation.RAIN;
        }

        private void at(String id, Vec3 p, double volume, String param, double value) {
            ClientSound.at(ID + id, p, volume, Map.of(param, (float) value));
        }

        // ---- 瀑布 ----

        /** 瀑布脚按 6 格一堆，最近最大的三堆在响。 */
        private void falls(AmbientScene.Client scene, double volume) {
            if (!WATER.get(this)) {
                falls.values().forEach(ClientSound.Loop::stop);
                falls.clear();
                return;
            }
            if (fallAge++ % 20 != 0 && seen == scene.survey.version) return;
            seen = scene.survey.version;
            Map<Long, double[]> piles = new java.util.HashMap<>();
            for (long l : scene.survey.all(AmbientScene.Client.Survey.FALL)) {
                BlockPos p = BlockPos.of(l);
                double[] c = piles.computeIfAbsent(BlockPos.asLong(Math.floorDiv(p.getX(), 6), Math.floorDiv(p.getY(), 6), Math.floorDiv(p.getZ(), 6)), k -> new double[4]);
                c[0] += p.getX() + 0.5;
                c[1] += p.getY() + 0.5;
                c[2] += p.getZ() + 0.5;
                c[3]++;
            }
            List<Map.Entry<Long, double[]>> near = new ArrayList<>(piles.entrySet());
            near.sort(java.util.Comparator.comparingDouble(e -> {
                double[] c = e.getValue();
                return scene.around.eye.distanceToSqr(c[0] / c[3], c[1] / c[3], c[2] / c[3]) / (1 + c[3]);
            }));
            java.util.Set<Long> keep = new java.util.HashSet<>();
            for (var e : near) {
                double[] c = e.getValue();
                Vec3 p = new Vec3(c[0] / c[3], c[1] / c[3], c[2] / c[3]);
                if (keep.size() >= 3 || p.distanceToSqr(scene.around.eye) > 36 * 36) continue;
                keep.add(e.getKey());
                falls.computeIfAbsent(e.getKey(), k -> ClientSound.loop(ID + "falls", p)).tune(volume, 1).param("amount", Math.min(1, c[3] / 8));
            }
            falls.entrySet().removeIf(e -> {
                if (keep.contains(e.getKey())) return false;
                e.getValue().stop();
                return true;
            });
        }

        // ---- 雨点 ----

        /** 附近挑几格，看雨先碰到什么。 */
        private void drops(ClientLevel level, AmbientScene.Client.Around a, double volume) {
            if (random.nextDouble() > 0.55 * a.rain) return;
            double far = 1.5 + random.nextDouble() * 9, turn = random.nextDouble() * Math.PI * 2;
            double x = a.eye.x + Math.cos(turn) * far, z = a.eye.z + Math.sin(turn) * far;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
            BlockPos p = BlockPos.containing(x, top - 1, z);
            if (Math.abs(top - a.eye.y) > 10 || level.getBiome(p).value().getPrecipitationAt(p) != Biome.Precipitation.RAIN) return;
            ClientSound.at(ID + "rain/" + family(level.getBlockState(p)), new Vec3(x, top, z), volume, Map.of());
        }

        private static String family(BlockState s) {
            if (s.getFluidState().is(FluidTags.WATER)) return "water";
            if (s.is(BlockTags.LEAVES)) return "leaf";
            if (s.is(BlockTags.WOOL) || s.is(BlockTags.WOOL_CARPETS)) return "cloth";
            SoundType t = s.getSoundType();
            if (t == SoundType.GLASS || t == SoundType.AMETHYST) return "glass";
            if (t == SoundType.METAL || t == SoundType.COPPER || t == SoundType.ANVIL || t == SoundType.NETHERITE_BLOCK || t == SoundType.LANTERN || t == SoundType.CHAIN || t == SoundType.COPPER_BULB || t == SoundType.COPPER_GRATE) return "metal";
            if (t == SoundType.WOOL) return "cloth";
            if (s.is(BlockTags.MINEABLE_WITH_AXE)) return "wood";
            return s.is(BlockTags.MINEABLE_WITH_SHOVEL) ? "leaf" : "stone";
        }

        /** 洞里往上找得到石头顶的地方滴一滴。 */
        private void drip(ClientLevel level, Vec3 eye, double volume) {
            BlockPos.MutableBlockPos p = BlockPos.containing(eye.x + (random.nextDouble() - 0.5) * 20, eye.y, eye.z + (random.nextDouble() - 0.5) * 20).mutable();
            if (!level.getBlockState(p).isAir() || level.getBrightness(LightLayer.SKY, p) > 0) return;
            for (int i = 0; i < 6 && level.getBlockState(p).isAir(); i++) p.move(Direction.DOWN);
            if (level.getBlockState(p).isFaceSturdy(level, p, Direction.UP) || level.getFluidState(p).is(FluidTags.WATER)) ClientSound.at(ID + "drip", Vec3.atCenterOf(p).add(0, 0.5, 0), volume, Map.of());
        }

        // ---- 走路 ----

        private void steps(Minecraft mc, AmbientScene.Client.Around a, double volume) {
            for (Player b : mc.level.players()) {
                if (b.isSpectator() || b.isInvisible() || b.distanceToSqr(a.eye) > 16 * 16 || strides.step(b) == 0) continue;
                double fast = Mth.clamp((strides.way(b).horizontalDistance() - 0.08) / 0.2, 0, 1);
                Vec3 p = b.position().add(0, 0.8, 0);
                String gear = gear(b);
                if (gear != null) at("gear/" + gear, p, volume, "speed", fast);
                BlockState in = mc.level.getBlockState(b.blockPosition());
                if (in.getBlock() instanceof BushBlock && !in.isAir()) at("brush", b.position(), volume, "speed", fast);
                else if (a.rain > 0.3 && mc.level.isRainingAt(b.blockPosition().above())) at("splash", b.position(), volume, "speed", fast);
            }
        }

        /** 看胸甲和护腿：有板甲听板甲，有锁链听锁链。 */
        private static String gear(LivingEntity b) {
            String best = null;
            for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.CHEST, EquipmentSlot.LEGS}) {
                if (!(b.getItemBySlot(s).getItem() instanceof ArmorItem i)) continue;
                var m = i.getMaterial();
                if (m.is(ArmorMaterials.CHAIN.unwrapKey().orElseThrow())) best = "metal".equals(best) ? best : "chain";
                else if (m.is(ArmorMaterials.LEATHER.unwrapKey().orElseThrow())) best = best == null ? "leather" : best;
                else best = "metal";
            }
            return best;
        }

        // ---- 鸟、虫、蛙：合成的，默认关 ----

        private void creatures(AmbientScene.Client scene, double volume) {
            var a = scene.around;
            if (a.rain > 0.2 || a.warm < 0.2 || a.warm > 1.5 || a.open < 0.03) return;
            var s = scene.survey;
            if (a.night > 0.6) {
                if (random.nextInt(9) == 0) voice(s.pick(AmbientScene.Client.Survey.GRASS, random), "cricket", a, volume);
                if (a.swamp && random.nextInt(60) == 0) voice(s.pick(AmbientScene.Client.Survey.GRASS, random), "frog", a, volume);
            } else if (a.night < 0.3 && random.nextInt(75) == 0) voice(s.pick(AmbientScene.Client.Survey.LEAF, random), "bird", a, volume);
        }

        private void voice(BlockPos p, String id, AmbientScene.Client.Around a, double volume) {
            // 离人太近的虫子会停
            if (p != null && p.distToCenterSqr(a.eye) > 5 * 5) ClientSound.at(ID + id, Vec3.atCenterOf(p).add(0, 0.6, 0), volume, Map.of());
        }
    }
}
