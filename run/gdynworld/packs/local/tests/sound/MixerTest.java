package sound;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Sounds;
import com.gaodynasty.gdynworld.api.script.client.ClientMusic;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.sound.Acoustics;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;
import static com.gaodynasty.gdynworld.api.script.Co.waitUntil;

/** 声音事件：限流、虚拟声道、总线、晚到、门窗传声、分层音乐。要真客户端。 */
public class MixerTest extends ScriptTest {
    private static void volume(TestSite t, double v) {
        t.client(() -> Minecraft.getInstance().options.getSoundSourceOptionInstance(SoundSource.MASTER).set(v));
    }

    private static Mixer.Event event(String id) {
        for (var e : Mixer.events()) if (e.id.equals(id)) return e;
        return null;
    }

    private static long count(String id) {
        return Mixer.events().stream().filter(e -> e.id.equals(id)).count();
    }

    private static void eye(TestSite t, double x, double y, double z) {
        Vec3 p = t.at(x, y, z);
        t.eye().teleportTo(p.x, p.y, p.z);
    }

    private RigidBody box(TestSite t, double x, double y, double z) {
        return Bodies.create(this, t.level(), Colliders.box(0.4, 0.4, 0.4)).look(Blocks.JUKEBOX.defaultBlockState()).at(t.at(x, y, z)).gravityScale(0).spawn();
    }

    /** 一口气来三十下，只响得了几个。 */
    @Test(sizeX = 16, sizeZ = 16, timeout = 1200)
    @Coroutine
    public void crowd(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        eye(t, 0, 0, 0);
        sleep(10);
        long most = 0;
        for (int i = 0; i < 30; i++) {
            Sounds.emit(t.level(), t.at(3, 1, i % 5), "gdynworld:impact/metal").param("speed", 12).param("mass", 30);
            sleep(1);
            most = Math.max(most, count("gdynworld:impact/metal"));
        }
        t.expect("some of them play", most).between(1, 5);
        t.expect("no script errors", Acoustics.error()).is(0);
        sleep(60);
        t.expect("all done", count("gdynworld:impact/metal")).is(0);
        volume(t, 0);
    }

    /** 走远了不占声道，时间照走；回来接着响。 */
    @Test(sizeX = 16, sizeZ = 160, timeout = 2000)
    @Coroutine
    public void away(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        eye(t, 2, 1, -60);
        var loop = Sounds.attach(box(t, 0, 1.6, -60), "gdynworld:scrape/metal").param("power", 1).param("speed", 8);
        waitUntil(() -> event("gdynworld:scrape/metal") != null && event("gdynworld:scrape/metal").real());
        eye(t, 2, 1, 0);
        sleep(30);
        t.expect("no channel when far", event("gdynworld:scrape/metal") == null || !event("gdynworld:scrape/metal").real());
        eye(t, 2, 1, -60);
        sleep(30);
        t.expect("back", event("gdynworld:scrape/metal") != null && event("gdynworld:scrape/metal").real());
        loop.param("power", 0);
        sleep(30);
        t.expect("silent has no channel", !event("gdynworld:scrape/metal").real());
        loop.stop();
        sleep(10);
        t.expect("stopped", event("gdynworld:scrape/metal") == null);
        volume(t, 0);
    }

    /** 压住一条总线：压下去、慢慢放开；巨响让别的让开；远处的晚到。 */
    @Test(sizeX = 16, sizeZ = 200, timeout = 2400)
    @Coroutine
    public void buses(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        eye(t, 0, 0, -80);
        var world = Mixer.buses().stream().filter(b -> b.name.equals("physics")).findFirst().orElseThrow();
        Sounds.hold(t.eye(), "test", "world", 0.2, 0.3, 1);
        sleep(12);
        t.expect("held down", world.gain()).near(0.2, 0.05);
        t.expect("and dull", world.high()).near(0.3, 0.05);
        sleep(50);
        t.expect("let go by itself", world.gain()).near(1, 0.01);
        Sounds.emit(t.level(), t.at(0, 2, 60), "gdynworld:blast").param("radius", 8).range(400);
        sleep(4);
        var far = event("gdynworld:blast");
        t.expect("known", far != null);
        t.expect("not heard yet", far != null && !far.real());
        sleep(14);
        t.expect("arrives late", far != null && far.real());
        sleep(80);
        Sounds.emit(t.level(), t.at(0, 2, -76), "gdynworld:blast").param("radius", 8);
        waitUntil(() -> Mixer.top() > 100);
        t.expect("no OpenAL errors", Acoustics.error()).is(0);
        volume(t, 0);
    }

    /** 隔着墙，门开着就从门口传来，关上就闷。 */
    @Test(sizeX = 32, sizeZ = 32, timeout = 2400)
    @Coroutine
    public void doorway(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        GdynClientConfig.setSoundMuffle(true);
        // 石头屋子，门在东边，声音在屋里靠西
        var stone = Blocks.STONE.defaultBlockState();
        t.fill(-5, 0, -4, 5, 6, 4, stone);
        t.fill(-4, 1, -3, 4, 5, 3, Blocks.AIR.defaultBlockState());
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        t.fill(5, 1, 0, 5, 1, 0, door.setValue(DoorBlock.OPEN, true));
        t.fill(5, 2, 0, 5, 2, 0, door.setValue(DoorBlock.OPEN, true).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        Sounds.loop(box(t, 0.5, 2.2, 0.5), "minecraft:entity.minecart.riding", 2, 1);
        eye(t, 7.5, 1, 9.5);
        waitUntil(() -> Acoustics.heard("minecart.riding") != null);
        sleep(60);
        float open = Acoustics.heard("minecart.riding")[1];
        Vec3 from = Acoustics.seems("minecart.riding").subtract(t.at(7.5, 2.6, 9.5)).normalize(), gap = t.at(6, 2, 0.5).subtract(t.at(7.5, 2.6, 9.5)).normalize();
        t.expect("seems to come from the door", from.dot(gap)).above(0.93);
        t.fill(5, 1, 0, 5, 1, 0, door);
        t.fill(5, 2, 0, 5, 2, 0, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        sleep(60);
        float shut = Acoustics.heard("minecart.riding")[1];
        t.note("open", open);
        t.note("shut", shut);
        t.expect("shutting it muffles", shut).below(open * 0.6);
        volume(t, 0);
    }

    /** 两段音乐，各两层：参数改音量，换段等小节。 */
    @Test(sizeX = 8, sizeZ = 8, timeout = 1200)
    @Coroutine
    public void music(TestSite t) {
        if (t.eye() == null) return;
        volume(t, 0.004);
        t.client(() -> ClientMusic.play("local:sounds/test_music", 1, 0));
        waitUntil(() -> "calm".equals(ClientMusic.section()));
        t.client(() -> {
            ClientMusic.param("danger", 1);
            ClientMusic.section("fight");
        });
        waitUntil(() -> "fight".equals(ClientMusic.section()));
        sleep(40);
        t.expect("keeps going", "fight".equals(ClientMusic.section()));
        t.client(() -> ClientMusic.stop(0));
        sleep(3);
        t.expect("gone", ClientMusic.section() == null);
        volume(t, 0);
    }
}
