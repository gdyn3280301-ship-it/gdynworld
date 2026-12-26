package machines;

import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import physics.parts.SeatPart;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 坐在车里、飞机里按 F5 看出去：整辆车都在画面里，背后有墙也不会穿进去。只在 --view 时跑。 */
public class CameraTest extends ScriptTest {
    private static final String[] WHAT = {"DemoCar", "Biplane"};

    @Test(sizeX = 48, sizeZ = 48, values = {0, 1}, timeout = 900)
    @Coroutine
    public void looks(TestSite t, double which) {
        var me = t.eye();
        if (me == null) {
            t.note("skipped", "needs --view");
            return;
        }
        RigidBody b = t.machine("lordera_creation:physics/machines/" + WHAT[(int) which], 0, which == 0 ? 1.2 : 3.6, 0);
        sleep(30);
        me.setGameMode(GameType.CREATIVE);
        Vec3 near = b.position();
        me.teleportTo(near.x, near.y + 12, near.z);
        me.getAbilities().flying = true;
        me.onUpdateAbilities();
        sleep(3);
        t.part(b, SeatPart.class).sit(me);
        sleep(6);
        t.expect("seated", Seats.of(me) == b);
        double[] far = new double[1];
        for (var type : CameraType.values()) {
            t.client(() -> {
                var mc = Minecraft.getInstance();
                mc.setScreen(null);
                mc.options.hideGui = true;
                mc.options.setCameraType(type);
                mc.player.setXRot(type == CameraType.FIRST_PERSON ? 5 : 12);
            });
            sleep(16);
            t.screenShot(WHAT[(int) which] + " " + type.name().toLowerCase());
            if (type != CameraType.THIRD_PERSON_BACK) continue;
            t.client(() -> far[0] = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceTo(b.position()));
            t.expect("backs off to fit", far[0]).between(which == 0 ? 4 : 11, which == 0 ? 10 : 28);
        }
        // 歪着的时候座舱跟着歪
        b.teleport(b.position().add(0, 6, 0), new Quaterniond().rotationZ(0.5));
        b.velocity(Vec3.ZERO, Vec3.ZERO);
        t.client(() -> Minecraft.getInstance().options.setCameraType(CameraType.FIRST_PERSON));
        sleep(8);
        t.screenShot(WHAT[(int) which] + " leaning");
        t.client(() -> Minecraft.getInstance().options.hideGui = false);
        me.stopRiding();
        me.setGameMode(GameType.SPECTATOR);
    }
}
