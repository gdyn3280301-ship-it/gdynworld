package npc;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.script.Actions;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Explosions;
import com.gaodynasty.gdynworld.api.script.NpcSpawn;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 炸飞还活着：倒下，自己爬起来，接着干活。 */
public class DownTest extends ScriptTest {
    @Test(sizeX = 32, sizeZ = 32, timeout = 400)
    @Coroutine
    public void getsUp(TestSite t) {
        own(PhysicsRule.KNOCKDOWN.force(this, true));
        List<String> heard = new ArrayList<>();
        own(Actions.DOWNED.on(d -> heard.add(d.who().getType().toShortString() + d.phase())));
        var npc = NpcSpawn.at(t.level(), t.at(2, 0, 0)).spawn();
        LivingEntity pig = EntityType.PIG.create(t.level());
        pig.setPos(t.at(-2, 0, 0));
        t.level().addFreshEntity(pig);
        sleep(10);
        Tasks.order(npc, Tasks.walkTo(t.at(2, 0, 12)));
        sleep(6);
        Vec3 before = npc.position();
        Explosions.at(t.level(), t.at(0, 0.5, npc.getZ() - t.at(0, 0, 0).z)).sphere(4).damage(4).friendlyFire(true).breaksBlocks(false).knockback(1).detonate();
        sleep(2);
        t.expect("both down", Actions.down(npc) && Actions.down(pig));
        for (int i = 0; i < 4; i++) {
            t.shot("fly" + i, npc.position().add(0, 2.5, -6), npc.position());
            sleep(6);
        }
        t.expect("was thrown", npc.position().distanceTo(before)).above(1);
        int n = 0;
        while (Actions.down(npc) && n++ < 120) {
            sleep(1);
            if (heard.contains("npcRISE") && n % 3 == 0) t.shot("rise" + n, npc.position().add(0, 2.5, -6), npc.position());
        }
        t.note("heard", heard + " after " + n);
        t.expect("up again", !Actions.down(npc));
        sleep(100);
        t.expect("kept walking", t.local(npc.position()).z).above(9);
        t.expect("pig up", !Actions.down(pig));
        npc.discard();
        pig.discard();
    }

    /** 真玩家：倒着走不动，起来就能走。 */
    @Test(sizeX = 32, sizeZ = 32, timeout = 300)
    @Coroutine
    public void player(TestSite t) {
        var eye = t.eye();
        if (eye == null) return;
        eye.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        Vec3 from = t.at(0, 0, -8);
        eye.teleportTo(t.level(), from.x, from.y, from.z, 0, 0);
        sleep(8);
        t.expect("knocked", Actions.knockdown(eye, 25, new Vec3(3, 0, 0)));
        sleep(3);
        walk(t, true);
        Vec3 at = eye.position();
        sleep(15);
        t.screenShot("first");
        t.expect("can't walk", eye.position().distanceTo(at)).below(0.5);
        for (int i = 0; i < 60 && Actions.down(eye); i++) sleep(1);
        t.expect("up", !Actions.down(eye));
        at = eye.position();
        sleep(20);
        t.expect("walks again", eye.position().distanceTo(at)).above(2);
        walk(t, false);
        sleep(2);
        eye.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
    }

    private static void walk(TestSite t, boolean on) {
        t.client(() -> net.minecraft.client.Minecraft.getInstance().options.keyUp.setDown(on));
    }
}
