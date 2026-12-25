package render;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.script.ClientScriptParams;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static com.gaodynasty.gdynworld.api.script.Co.await;
import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 动态环境：每样各搭一个小场景拍一张；屋里不该有外面的东西；总开关关掉什么都不剩。 */
public class AmbientTest extends ScriptTest {
    private static BlockState s(Block b) { return b.defaultBlockState(); }

    static void set(String script, String param, double value) {
        Minecraft.getInstance().submit(() -> {
            for (var d : ClientScriptParams.all()) if (d.scriptId().contains(script) && d.id().equals(param)) ClientScriptParams.set(d, value);
        }).join();
    }

    private static Object field(Object o, String name) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) try {
            var f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (NoSuchFieldException ignored) {
            // 看父类
        }
        throw new NoSuchFieldException(name);
    }

    /** 一共几个小东西，每种动法各几个：落、飘、飞、升、不动、掉。 */
    static int[] motes() {
        return Minecraft.getInstance().submit(() -> {
            try {
                for (var d : ClientScriptParams.all()) if (d.scriptId().contains("AmbientScene")) {
                    Object m = field(d.script(), "motes");
                    int[] c = (int[]) field(m, "counts"), out = Arrays.copyOf(c, 8);
                    out[7] = (int) field(m, "n");
                    return out;
                }
                return new int[8];
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).join();
    }

    /** 反复放，直到有一颗正好在北边划。 */
    private static boolean meteor() {
        return Minecraft.getInstance().submit(() -> {
            try {
                for (var d : ClientScriptParams.all()) if (d.scriptId().contains("AmbientSky")) {
                    var launch = d.script().getClass().getDeclaredMethod("launch");
                    launch.setAccessible(true);
                    for (int i = 0; i < 400; i++) {
                        launch.invoke(d.script());
                        Vec3 from = (Vec3) field(d.script(), "from");
                        if (from.z < -0.6 && Math.abs(from.x) < 0.35 && from.y < 0.75) {
                            var life = d.script().getClass().getDeclaredField("life");
                            life.setAccessible(true);
                            life.setInt(d.script(), 60);
                            return true;
                        }
                    }
                }
                return false;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }).join();
    }

    static List<String> sounds() {
        return Minecraft.getInstance().submit(() -> Mixer.events().stream().filter(e -> e.id.contains("ambient/")).map(e -> e.id.substring(e.id.indexOf("ambient/") + 8) + String.format("(%.2f)", e.audible)).sorted().collect(Collectors.toList())).join();
    }

    private static void biome(TestSite t, int half, String id) {
        t.level().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_COMMAND_MODIFICATION_BLOCK_LIMIT).set(10_000_000, t.level().getServer());
        var a = t.block(-half, -6, -half);
        var b = t.block(half, 24, half);
        t.level().getServer().getCommands().performPrefixedCommand(t.level().getServer().createCommandSourceStack().withLevel(t.level()).withSuppressedOutput(),
                "fillbiome " + a.getX() + " " + a.getY() + " " + a.getZ() + " " + b.getX() + " " + b.getY() + " " + b.getZ() + " " + id);
    }

    private static void eye(TestSite t, double x, double y, double z, double tx, double ty, double tz) {
        Vec3 p = t.at(x, y, z), d = t.at(tx, ty, tz).subtract(p);
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z)), pitch = (float) Math.toDegrees(-Math.atan2(d.y, d.horizontalDistance()));
        t.eye().teleportTo(t.level(), p.x, p.y - t.eye().getEyeHeight(), p.z, yaw, pitch);
    }

    private static void tree(TestSite t, int x, int z, int h) {
        BlockState l = s(Blocks.OAK_LEAVES).setValue(LeavesBlock.PERSISTENT, true);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int y = h - 2; y <= h + 1; y++)
            if (Math.abs(dx) + Math.abs(dz) < (y > h - 1 ? 3 : 4)) t.set(x + dx, y, z + dz, l);
        t.fill(x, 0, z, x, h, z, s(Blocks.OAK_LOG));
    }

    private static void quiet(TestSite t) {
        t.client(() -> Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.004));
        for (String p : new String[]{"drift", "heat", "mist"}) set("AmbientScene", p, 0);
        set("AmbientScene", "enabled", 1);
        set("AmbientScene", "amount", 1);
        set("AmbientSounds", "creatures", 0);
        CelestialTest.set("enabled", 0);
        CelestialTest.rain(t, false);
    }

    private static void light(boolean on) {
        CelestialTest.set("quality", 1);
        CelestialTest.set("enabled", on ? 1 : 0);
    }

    @Test(sizeX = 64, sizeZ = 64, timeout = 6000)
    @Coroutine
    public void forest(TestSite t) {
        if (t.eye() == null) return;
        quiet(t);
        biome(t, 30, "minecraft:forest");
        t.floor(s(Blocks.GRASS_BLOCK));
        for (int i = 0; i < 14; i++) tree(t, i * 37 % 48 - 24, i * 23 % 44 - 22, 5 + i % 3);
        for (int i = 0; i < 60; i++) t.set(i * 31 % 50 - 25, 0, i * 19 % 46 - 23, s(i % 3 == 0 ? Blocks.DANDELION : i % 3 == 1 ? Blocks.POPPY : Blocks.SHORT_GRASS));
        t.fill(-6, 0, 3, -6, 0, 3, s(Blocks.CAMPFIRE));
        t.level().setDayTime(5000);
        eye(t, -2, 1.7, -8, -4, 2, 6);
        sleep(260);
        t.note("day motes", Arrays.toString(motes()));
        t.note("day sounds", sounds());
        t.expect("leaves fall", motes()[0]).above(3);
        t.expect("sparks", motes()[3]).above(0);
        t.shot("day", t.at(-2, 1.7, -8), t.at(-4, 2, 6));
        t.shot("day near", t.at(-5, 1.2, 0.5), t.at(-6, 0.9, 3));
        light(true);
        sleep(80);
        t.shot("day celestial", t.at(-2, 1.7, -8), t.at(-4, 2, 6));
        light(false);
        t.level().setDayTime(16000);
        sleep(300);
        t.note("night motes", Arrays.toString(motes()));
        t.expect("fireflies", motes()[2]).above(5);
        t.shot("night", t.at(-2, 1.7, -8), t.at(-4, 2, 6));
        light(true);
        sleep(80);
        t.shot("night celestial", t.at(-2, 1.7, -8), t.at(-4, 2, 6));
        light(false);
        set("AmbientScene", "enabled", 0);
        sleep(4);
        t.expect("nothing left", motes()[7]).is(0);
        sleep(40);
        t.expect("silent " + sounds(), sounds().size()).is(0);
        t.shot("night off", t.at(-2, 1.7, -8), t.at(-4, 2, 6));
        set("AmbientScene", "enabled", 1);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 6000)
    @Coroutine
    public void water(TestSite t) {
        if (t.eye() == null) return;
        quiet(t);
        biome(t, 26, "minecraft:plains");
        t.floor(s(Blocks.GRASS_BLOCK));
        t.level().setDayTime(5000);
        // 崖上三格水源往下流进池子
        t.fill(-4, 0, 8, 4, 8, 13, s(Blocks.STONE));
        t.fill(-6, -3, 0, 6, -1, 7, s(Blocks.STONE));
        t.fill(-5, -2, 1, 5, -1, 6, s(Blocks.WATER));
        t.fill(-1, 8, 9, 1, 8, 10, s(Blocks.WATER));
        t.set(-1, 8, 8, s(Blocks.AIR));
        t.set(0, 8, 8, s(Blocks.AIR));
        t.set(1, 8, 8, s(Blocks.AIR));
        t.fill(-3, 8, 8, -2, 9, 8, s(Blocks.STONE));
        t.fill(2, 8, 8, 3, 9, 8, s(Blocks.STONE));
        eye(t, -4, 2.2, -5, 0, 0.5, 7);
        sleep(260);
        t.note("motes", Arrays.toString(motes()));
        t.note("sounds", sounds());
        t.shot("falls", t.at(-4, 2.2, -5), t.at(0, 0.5, 7));
        t.expect("mist", motes()[1]).above(3);
        CelestialTest.rain(t, true);
        sleep(160);
        t.note("rain motes", Arrays.toString(motes()));
        t.expect("rings", motes()[4]).above(5);
        t.shot("rain", t.at(-4, 2.2, -5), t.at(0, -0.5, 4));
        t.shot("rain near", t.at(-3, 1.2, -1), t.at(-2, -0.2, 3));
        light(true);
        sleep(80);
        t.shot("rain celestial", t.at(-4, 2.2, -5), t.at(0, -0.5, 4));
        light(false);
        // 屋里：没有落在头顶下面的水圈，雨声闷着
        t.fill(-14, 0, -14, -8, 4, -8, s(Blocks.OAK_PLANKS));
        t.fill(-13, 0, -13, -9, 3, -9, s(Blocks.AIR));
        eye(t, -11, 1.6, -12.5, -11, 1, -9);
        sleep(140);
        t.note("indoor sounds", sounds());
        t.shot("indoor", t.at(-11, 1.6, -12.5), t.at(-11, 1, -9));
        t.expect("rain on the roof", sounds().toString().contains("roof"));
        CelestialTest.rain(t, false);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 6000)
    @Coroutine
    public void cold(TestSite t) {
        if (t.eye() == null) return;
        quiet(t);
        biome(t, 26, "minecraft:snowy_plains");
        t.floor(s(Blocks.SNOW_BLOCK));
        t.level().setDayTime(4000);
        eye(t, -3.5, 1.6, 1, 0, 0.8, 4);
        TestPlayer p = t.player(0, 0, -6);
        p.look(t.at(0, 1.6, 20));
        sleep(60);
        p.press(TestPlayer.Key.FORWARD);
        sleep(42);
        p.release(TestPlayer.Key.FORWARD);
        t.note("motes", Arrays.toString(motes()));
        t.expect("footprints", motes()[4]).above(4);
        t.shot("prints", t.at(-3.5, 1.6, 1), t.at(0, 0.8, 4));
        p.look(t.at(-6, 1.6, 6));
        t.film("breath", 6, 9, t.at(-1.2, 1.7, 4.4), t.at(0, 1.5, 3.2));
        sleep(70);
        light(true);
        sleep(80);
        t.shot("prints celestial", t.at(-3.5, 1.6, 1), t.at(0, 0.8, 4));
        light(false);
        set("AmbientScene", "drift", 1);
        sleep(260);
        t.shot("drift", t.at(-3.5, 1.6, 1), t.at(10, 0.8, 10));
        set("AmbientScene", "drift", 0);
        t.level().setDayTime(18000);
        eye(t, 0, 1.6, 10, 0, 14, -20);
        sleep(260);
        t.shot("aurora", t.at(0, 1.6, 10), t.at(0, 16, -20));
        light(true);
        sleep(80);
        t.shot("aurora celestial", t.at(0, 1.6, 10), t.at(0, 16, -20));
        light(false);
        for (int i = 0; i < 40 && !meteor(); i++) sleep(1);
        sleep(38);
        t.shot("meteors", t.at(0, 1.6, 10), t.at(0, 20, -20));
        t.expect("indoors no snow drift left", motes()[7]).below(60);
    }

    @Test(sizeX = 56, sizeZ = 56, timeout = 6000)
    @Coroutine
    public void desert(TestSite t) {
        if (t.eye() == null) return;
        quiet(t);
        biome(t, 27, "minecraft:desert");
        t.fill(-27, -2, -27, 27, -2, 27, s(Blocks.SANDSTONE));
        t.floor(s(Blocks.SAND));
        for (int i = 0; i < 6; i++) t.fill(i * 13 % 40 - 20, 0, 4 + i * 4, i * 13 % 40 - 20, 2, 4 + i * 4, s(Blocks.CACTUS));
        t.level().setDayTime(6000);
        eye(t, 0, 1.7, -24, 0, 1.2, 20);
        sleep(60);
        t.shot("plain", t.at(0, 1.7, -24), t.at(0, 1.2, 20));
        set("AmbientScene", "drift", 1);
        set("AmbientScene", "heat", 1);
        sleep(320);
        t.note("motes", Arrays.toString(motes()));
        t.shot("drift and heat", t.at(0, 1.7, -24), t.at(0, 1.2, 20));
        light(true);
        sleep(80);
        t.shot("drift and heat celestial", t.at(0, 1.7, -24), t.at(0, 1.2, 20));
        light(false);
        set("AmbientScene", "drift", 0);
        set("AmbientScene", "heat", 0);
        sleep(200);
        biome(t, 27, "minecraft:swamp");
        t.floor(s(Blocks.GRASS_BLOCK));
        t.level().setDayTime(23600);
        set("AmbientScene", "mist", 1);
        sleep(300);
        t.shot("mist", t.at(0, 1.7, -24), t.at(0, 1.2, 20));
        light(true);
        sleep(80);
        t.shot("mist celestial", t.at(0, 1.7, -24), t.at(0, 1.2, 20));
        light(false);
        set("AmbientScene", "mist", 0);
    }

    /** 热重载以后只有一份在跑，声音不叠。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 4000)
    @Coroutine
    public void reload(TestSite t) {
        if (t.eye() == null) return;
        quiet(t);
        biome(t, 18, "minecraft:forest");
        for (int i = 0; i < 6; i++) tree(t, i * 7 - 16, i * 11 % 30 - 15, 5);
        eye(t, 0, 1.7, -8, 0, 2, 6);
        sleep(140);
        String before = sounds().toString();
        for (int i = 0; i < 2; i++) {
            Minecraft.getInstance().submit(() -> {
                for (var d : com.gaodynasty.gdynworld.internal.client.script.ClientScripts.list()) if (d.id().contains("/Ambient") || d.id().contains(":ambient/")) {
                    com.gaodynasty.gdynworld.internal.client.script.ClientScripts.setEnabled(d.id(), false);
                    com.gaodynasty.gdynworld.internal.client.script.ClientScripts.setEnabled(d.id(), true);
                }
            }).join();
            sleep(60);
        }
        sleep(100);
        var now = sounds();
        t.note("before", before);
        t.note("after", now);
        t.expect("one wind", now.stream().filter(x -> x.startsWith("wind")).count()).is(1);
        t.expect("leaves again", motes()[0]).above(0);
    }

    /** 默认那几样全开时一帧多花多少。 */
    @Test(sizeX = 64, sizeZ = 64, timeout = 6000)
    @Coroutine
    public void cost(TestSite t) {
        if (!t.benching() || t.eye() == null) return;
        quiet(t);
        biome(t, 30, "minecraft:forest");
        t.floor(s(Blocks.GRASS_BLOCK));
        for (int i = 0; i < 20; i++) tree(t, i * 37 % 56 - 28, i * 23 % 52 - 26, 5 + i % 3);
        for (int i = 0; i < 90; i++) t.set(i * 31 % 50 - 25, 0, i * 19 % 46 - 23, s(i % 2 == 0 ? Blocks.DANDELION : Blocks.SHORT_GRASS));
        for (int i = 0; i < 4; i++) t.set(i * 5 - 8, 0, 4, s(Blocks.CAMPFIRE));
        eye(t, -2, 1.7, -8, -4, 2, 6);
        t.level().setDayTime(5000);
        sleep(200);
        await(t.compare("ambient day", t.at(-2, 1.7, -8), t.at(-4, 2, 6), 6, on -> toggle(on)));
        CelestialTest.rain(t, true);
        sleep(140);
        await(t.compare("ambient rain", t.at(-2, 1.7, -8), t.at(-4, 2, 6), 6, on -> toggle(on)));
        CelestialTest.rain(t, false);
        biome(t, 30, "minecraft:snowy_plains");
        t.level().setDayTime(18000);
        sleep(200);
        await(t.compare("ambient aurora", t.at(-2, 1.7, -8), t.at(-4, 20, -30), 6, on -> toggle(on)));
        toggle(true);
    }

    private static void toggle(boolean on) {
        for (var d : ClientScriptParams.all()) if (d.scriptId().contains("AmbientScene") && d.id().equals("enabled")) ClientScriptParams.set(d, on ? 1 : 0);
    }
}
