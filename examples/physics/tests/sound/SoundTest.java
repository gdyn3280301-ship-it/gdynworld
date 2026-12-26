package sound;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.sound.Acoustics;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;
import static com.gaodynasty.gdynworld.api.script.Co.waitUntil;

/** 回声、隔墙变闷、开过去变调、跟着机器响的循环声。要真客户端；测的时候主音量开到几乎听不见。 */
public class SoundTest extends ScriptTest {
    private static void volume(TestSite t, double v) {
        t.client(() -> Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).set(v));
    }

    private static void options(boolean echo, boolean muffle, boolean doppler) {
        GdynClientConfig.setSoundEcho(echo);
        GdynClientConfig.setSoundMuffle(muffle);
        GdynClientConfig.setSoundDoppler(doppler);
    }

    private static void shell(TestSite t, int r, Block of) {
        BlockState b = of.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        t.fill(-r, 0, -r, r, r + 1, r, b);
        t.fill(1 - r, 1, 1 - r, r - 1, r, r - 1, air);
    }

    /** 一个响着的箱子，不动。 */
    private RigidBody box(TestSite t, double x, double y, double z) {
        return Bodies.create(this, t.level(), Colliders.box(0.4, 0.4, 0.4)).look(Blocks.JUKEBOX.defaultBlockState()).at(t.at(x, y, z)).gravityScale(0).spawn();
    }

    @Test(sizeX = 48, sizeZ = 48, timeout = 3000)
    @Coroutine
    public void rooms(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        options(true, true, true);
        RigidBody box = box(t, 3, 2.5, 0);
        long loop = Sounds.loop(box, "minecraft:entity.minecart.riding", 1, 1);
        t.eye().teleportTo(t.at(0, 1, 0).x, t.at(0, 1, 0).y, t.at(0, 1, 0).z);
        sleep(50);
        t.expect("filters work here", Acoustics.efx());
        t.expect("outside no echo", Acoustics.room()[0]).below(0.02);
        shell(t, 7, Blocks.STONE);
        sleep(50);
        float[] stone = Acoustics.room();
        t.expect("stone hall echoes", stone[0]).above(0.3);
        t.expect("for a while", stone[1]).between(1.5, 7);
        shell(t, 7, Blocks.WHITE_WOOL);
        sleep(50);
        float[] wool = Acoustics.room();
        t.expect("wool swallows it", wool[1] / stone[1]).below(0.25);
        shell(t, 3, Blocks.STONE);
        sleep(50);
        t.expect("small room is short", Acoustics.room()[1] / stone[1]).below(0.7);
        options(false, true, true);
        sleep(60);
        t.expect("echo off", Acoustics.room()[0]).is(0);
        t.expect("no OpenAL errors", Acoustics.error()).is(0);
        Sounds.stop(t.level(), loop);
        sleep(5);
        t.expect("stopped", Acoustics.heard("minecart.riding") == null);
        options(true, true, true);
        volume(t, 0);
    }

    @Test(sizeX = 48, sizeZ = 48, timeout = 3000)
    @Coroutine
    public void walls(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        options(true, true, true);
        var b = Blocks.STONE.defaultBlockState();
        RigidBody box = box(t, 6.5, 1.6, 0.5);
        Sounds.loop(box, "minecraft:entity.minecart.riding", 1, 1);
        t.eye().teleportTo(t.at(0.5, 0, 0.5).x, t.at(0, 0, 0).y, t.at(0.5, 0, 0.5).z);
        waitUntil(() -> Acoustics.heard("minecart.riding") != null);
        sleep(30);
        t.expect("clear", Acoustics.heard("minecart.riding")[1]).above(0.95);
        t.fill(3, 0, 0, 3, 3, 0, b);   // 一根柱子，绕得过去
        sleep(30);
        float pillar = Acoustics.heard("minecart.riding")[1];
        t.expect("behind a pillar", pillar).between(0.4, 0.9);
        t.fill(3, 0, -12, 3, 12, 12, b);
        sleep(30);
        float wall = Acoustics.heard("minecart.riding")[1];
        t.expect("behind a wall", wall).below(pillar - 0.1);
        t.fill(2, 0, -12, 4, 12, 12, b);
        sleep(30);
        float[] thick = Acoustics.heard("minecart.riding");
        t.expect("behind a thick wall", thick[1]).below(wall * 0.5);
        t.expect("still faintly there", thick[0]).above(0.1);
        options(true, false, true);
        sleep(30);
        t.expect("muffling off", Acoustics.heard("minecart.riding")[1]).above(0.99);
        options(true, true, true);
        volume(t, 0);
    }

    /** 水花在水面上听是清楚的，一头扎进去就闷，出水马上又清楚。 */
    @Test(sizeX = 24, sizeZ = 24, timeout = 2000)
    @Coroutine
    public void surface(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        options(true, true, true);
        t.fill(-5, 0, -5, 5, 4, 5, Blocks.STONE.defaultBlockState());
        t.fill(-4, 1, -4, 4, 4, 4, Blocks.WATER.defaultBlockState());
        float[] heard = new float[3];
        for (int i = 0; i < 3; i++) {
            double feet = i == 1 ? 1.5 : 4;
            t.eye().teleportTo(t.at(0.5, 0, 0.5).x, t.at(0, feet, 0).y, t.at(0.5, 0, 0.5).z);
            sleep(20);
            Vec3 at = t.at(1.5, 4.5, 0.5);
            t.client(() -> Minecraft.getInstance().level.playLocalSound(at.x, at.y, at.z, net.minecraft.sounds.SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1, 1, false));
            waitUntil(() -> Acoustics.heard("generic.splash") != null);
            heard[i] = Acoustics.heard("generic.splash")[1];
            sleep(60);
        }
        t.expect("above", heard[0]).above(0.95);
        t.expect("under", heard[1]).below(0.5);
        t.expect("above again", heard[2]).above(0.95);
        t.fill(-5, 0, -5, 5, 4, 5, Blocks.AIR.defaultBlockState());
        volume(t, 0);
    }

    /** 从旁边开过去：先迎面来，再远去。 */
    @Test(sizeX = 16, sizeZ = 128, timeout = 3000)
    @Coroutine
    public void passing(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        options(true, true, true);
        t.eye().teleportTo(t.at(3, 0, 0).x, t.at(0, 0, 0).y, t.at(0, 0, 0.5).z);
        RigidBody box = box(t, 0, 1.6, -45);
        Sounds.loop(box, "minecraft:entity.minecart.riding", 3, 1);
        sleep(10);
        double near = 0, away = 0;
        for (int i = 0; i < 60; i++) {
            box.velocity(new Vec3(0, 0, 30), Vec3.ZERO);
            sleep(1);
            float[] h = Acoustics.heard("minecart.riding");
            if (h == null) continue;
            near = Math.max(near, h[2]);
            away = Math.min(away, h[2]);
        }
        t.expect("coming at me", near).near(30, 4);
        t.expect("going away", away).near(-30, 4);
        t.expect("no OpenAL errors", Acoustics.error()).is(0);
        volume(t, 0);
    }

    /** 小车的发动机：有人坐着就响，开起来音调变高，走远了停、回来接着响。 */
    @Test(sizeX = 32, sizeZ = 160, timeout = 3000)
    @Coroutine
    public void engine(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        RigidBody car = t.machine("lordera_creation:physics/machines/DemoCar", 0, 0.9, -60);
        TestPlayer p = t.player(3, 0, -60);
        t.eye().teleportTo(t.at(4, 2, -60).x, t.at(0, 2, 0).y, t.at(0, 0, -60).z);
        sleep(20);
        t.expect("silent when parked", Acoustics.heard("sounds/engine") == null);
        p.click(car);
        waitUntil(() -> Acoustics.heard("sounds/engine") != null);
        p.press(TestPlayer.Key.FORWARD);
        for (int i = 0; i < 160 && (i < 70 || Acoustics.heard("sounds/engine") != null); i++) sleep(1);   // 客户端的钟比测试的慢
        t.note("drove", car.position().distanceTo(t.eye().position()));
        t.expect("too far to hear", Acoustics.heard("sounds/engine") == null);
        Vec3 by = car.position();
        t.eye().teleportTo(by.x + 4, by.y + 2, by.z + 14);
        waitUntil(() -> Acoustics.heard("sounds/engine") != null);
        t.expect("no OpenAL errors", Acoustics.error()).is(0);
        p.releaseAll();
        p.stopRiding();
        volume(t, 0);
    }
}
