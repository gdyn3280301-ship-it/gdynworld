package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import physics.parts.DoorPart;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 机械箱：潜行右键轮换，哪怕正对着一台机器；每种都放得出来；「拆除」拆得掉。 */
public class MachineKitTest extends ScriptTest {
    private static final String[] KINDS = {"DemoCar", "Turntable", "GearTrain", "Dynamo", "LiftPlatform", "RopeSwing", "Catapult", "HoverDeck", "HotAirBalloon", "Biplane", "ControlPanel", "Barrel", "shapes", "trampoline", "flag", "jelly", "balance"};

    private static int count(TestSite t, String tag) {
        return Bodies.kept(t.level(), tag).size() + Softs.kept(t.level(), tag).size();
    }

    @Test(sizeX = 48, sizeZ = 288)
    @Coroutine
    public void cycles(TestSite t) {
        TestPlayer p = t.player(0, 0, -130);
        p.mode(GameType.CREATIVE);
        p.give(new ItemStack(ItemScript.itemOf("demo:machine_kit")));
        sleep(5);
        for (int i = 0; i < KINDS.length; i++) {
            String tag = "lordera_creation:physics/machines/" + KINDS[i];
            int before = count(t, tag);
            p.teleport(t.at(0, 0, -130 + i * 16));
            p.look(t.at(0, 0, -125 + i * 16));
            sleep(2);
            p.use();
            sleep(8);
            int put = count(t, tag);   // 车门也算
            t.expect(KINDS[i], put - before).above(0);
            if (i > 9) {
                sleep(40);
                Vec3 at = t.at(0, 0, -125 + i * 16);
                t.shot(KINDS[i], at.add(7, 4, -5), at.add(0, 2, 0));
            }
            p.press(Key.SNEAK);   // 正对着刚放的机器
            sleep(1);
            p.use();
            sleep(8);
            p.release(Key.SNEAK);
            t.expect(KINDS[i] + " still there", count(t, tag)).is(put);
        }
        // 拆除：点车门，整辆车一起没
        String car = "lordera_creation:physics/machines/DemoCar";
        RigidBody body = Bodies.kept(t.level(), car).stream().max(java.util.Comparator.comparingDouble(RigidBody::mass)).get();
        RigidBody leaf = t.part(body, DoorPart.class).leaf();
        int before = Bodies.kept(t.level(), car).size();
        p.teleport(t.at(5, 0, t.local(leaf.position()).z));
        if (t.local(leaf.position()).x < t.local(body.position()).x) p.teleport(t.at(-5, 0, t.local(leaf.position()).z));
        sleep(1);
        p.look(leaf.center());
        sleep(1);
        p.use();
        sleep(8);
        t.expect("bodies removed", before - Bodies.kept(t.level(), car).size()).is(3);
        // 点布也行，架子和布一起没
        String bed = "lordera_creation:physics/machines/trampoline";
        p.teleport(t.at(0, 0, t.local(Softs.kept(t.level(), bed).get(0).center()).z - 4));
        sleep(1);
        p.look(Softs.kept(t.level(), bed).get(0).center().add(0, -0.1, 0));
        sleep(1);
        p.use();
        sleep(8);
        t.expect("trampoline removed", count(t, bed)).is(0);
    }
}
