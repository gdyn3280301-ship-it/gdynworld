package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.SoftBody;
import com.gaodynasty.gdynworld.api.physics.Softs;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 软的东西：布、旗子、蹦床、果冻。 */
public class SoftTest extends ScriptTest {
    static double low(SoftBody s) {
        double y = 1e9;
        for (int i = 0; i < s.size(); i++) y = Math.min(y, s.point(i).y);
        return y;
    }

    static double high(SoftBody s) {
        double y = -1e9;
        for (int i = 0; i < s.size(); i++) y = Math.max(y, s.point(i).y);
        return y;
    }

    /** 布盖住半砖、楼梯、整块，旁边一块盖在刚体上。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void cover(TestSite t) {
        t.set(0, 0, 0, Blocks.STONE.defaultBlockState());
        t.set(1, 0, 0, Blocks.STONE_SLAB.defaultBlockState());
        SoftBody a = Softs.cloth(this, t.level(), 4, 4).at(t.at(0.5, 2.5, 0)).look(Blocks.RED_WOOL.defaultBlockState()).spawn();
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(0, 0.5, -5)).mass(2).look(Blocks.BARREL.defaultBlockState()).spawn();
        SoftBody b = Softs.cloth(this, t.level(), 3, 3).at(t.at(0, 2, -5)).look(Blocks.LIGHT_BLUE_WOOL.defaultBlockState()).spawn();
        sleep(160);
        double floor = t.at(0, 0, 0).y;
        t.expect("on the block", Math.abs(high(a) - floor - 1.095)).below(0.08);
        t.expect("edge on the floor", Math.abs(low(a) - floor - 0.095)).below(0.05);
        t.expect("over the box", Math.abs(high(b) - floor - 1.095)).below(0.08);
        t.expect("asleep on blocks", a.asleep());
        t.expect("asleep on the box", b.asleep());
        t.shot("cover", t.at(4, 4, 5), t.at(0, 0.5, -2));
        box.velocity(new Vec3(0, 9, 0), Vec3.ZERO);
        sleep(6);
        t.expect("the box lifts it", high(b) - floor).above(1.5);
    }

    /** 旗子插在一根会动的杆子上，风吹得起来。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void flag(TestSite t) {
        RigidBody pole = Bodies.create(this, t.level(), Colliders.box(0.2, 5, 0.2)).at(t.at(-1.6, 3, 0)).mass(5).gravityScale(0).look(Blocks.OAK_LOG.defaultBlockState()).spawn();
        var held = Joints.fix(this, pole, null);
        SoftBody flag = Softs.cloth(this, t.level(), 3, 2).at(t.at(0, 4.4, 0)).rotation(new Quaterniond().rotateX(Math.PI / 2)).look(Blocks.RED_WOOL.defaultBlockState()).spawn();
        sleep(1);
        flag.pin(flag.edge(Direction.WEST), pole);
        sleep(60);
        double hang = flag.center().x - t.at(-1.5, 0, 0).x;
        t.shot("hang", t.at(0, 4, 8), t.at(0, 3.5, 0));
        held.close();
        double from = pole.position().x;
        flag.wind(new Vec3(16, 0, 3));
        sleep(50);
        double blown = flag.center().x - t.at(-1.5, 0, 0).x;
        t.note("center", hang + " -> " + blown);
        t.expect("hangs down", hang).below(1.2);
        t.expect("wind lifts it", blown).above(hang + 0.2);
        t.expect("wind reaches the pole", pole.position().x - from).above(0.1);
        t.expect("holds together", flag.stretch()).below(1.3);
        t.shot("wind", t.at(0, 4, 8), t.at(0, 3.5, 0));
        pole.close();
        sleep(2);
        t.expect("free without the pole", !flag.pinned(flag.edge(Direction.WEST)[0]));
    }

    /** 蹦床：羊站得住、掉下来弹得起、箱子也弹。 */
    @Test(sizeX = 24, sizeZ = 16)
    @Coroutine
    public void trampoline(TestSite t) {
        SoftBody bed = Softs.cloth(this, t.level(), 5, 5).at(t.at(0, 3, 0)).softness(0.01).look(Blocks.BLACK_WOOL.defaultBlockState()).spawn();
        for (Direction d : Direction.Plane.HORIZONTAL) bed.pin(bed.edge(d), null);
        LivingEntity sheep = EntityType.SHEEP.create(t.level());
        sheep.moveTo(t.at(0, 6, 0));
        t.level().addFreshEntity(sheep);
        double lowest = 9, again = 0;
        int turned = 0;
        for (int i = 0; i < 160; i++) {
            double y = t.local(sheep.position()).y;
            if (y < lowest) {
                lowest = y;
                turned = i;
            } else if (i < 80) again = Math.max(again, turned > 0 && i > turned ? y : 0);
            sleep(1);
            if (i == 30) t.shot("sheep", t.at(5, 5, 6), t.at(0, 3, 0));
        }
        double rest = t.local(sheep.position()).y;
        t.note("sheep", "lowest " + lowest + " bounced to " + again + " rests at " + rest + " bed " + t.local(bed.center()) + " health " + sheep.getHealth());
        t.expect("caught", lowest).above(0.3);
        t.expect("bounced", again).above(lowest + 0.5);
        t.expect("not hurt", sheep.getHealth()).is(sheep.getMaxHealth());
        sheep.discard();
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).at(t.at(0, 6, 0)).mass(3).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        sleep(60);
        t.expect("holds a box", t.local(box.position()).y).above(1);
    }

    /** 果冻：掉下来不散、压得扁、拿开又回来。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void jelly(TestSite t) {
        SoftBody j = Softs.jelly(this, t.level(), new Vec3(2, 2, 2)).softness(0.01).at(t.at(0, 3, 0)).look(Blocks.SLIME_BLOCK.defaultBlockState()).spawn();
        sleep(60);
        double tall = high(j) - low(j);
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(2.4, 0.6, 2.4)).at(t.at(0, 2.8, 0)).mass(40).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        sleep(50);
        double pressed = high(j) - low(j);
        double y = t.local(box.position()).y;
        t.shot("jelly", t.at(3, 3, 4), t.at(0, 1, 0));
        box.close();
        sleep(40);
        double back = high(j) - low(j);
        t.note("height", tall + " pressed " + pressed + " back " + back + " box at " + y);
        t.expect("keeps its shape", tall).above(1.7);
        t.expect("squashes", pressed).below(tall - 0.1);
        t.expect("carries the box", y).above(1);
        t.expect("springs back", back).above(tall - 0.1);
    }

    /** 使劲扯会破，存档里也是破的，钉子还在。 */
    @Test(sizeX = 16, sizeZ = 16)
    @Coroutine
    public void tearAndSave(TestSite t) {
        SoftBody s = Softs.cloth(this, t.level(), 2, 2).at(t.at(0, 6, 0)).tear(60).keep("test:cloth").spawn();
        RigidBody hook = Bodies.create(this, t.level(), Colliders.box(2, 0.1, 0.1)).at(t.at(0, 6, -1)).gravityScale(0).mass(100).keep("test:cloth").spawn();
        sleep(1);
        s.pin(s.edge(Direction.NORTH), hook);
        sleep(20);
        t.expect("holds itself", s.torn()).is(0);
        int[] end = s.edge(Direction.SOUTH);
        for (int k = 0; k < 20 && s.torn() == 0; k++) {
            for (int i : end) s.push(i, new Vec3(0, -250, 0));
            sleep(1);
        }
        t.expect("tears", s.torn()).above(0);
        sleep(10);
        int torn = s.torn();
        t.reopen();
        sleep(3);
        var found = Softs.kept(t.level(), "test:cloth");
        t.expect("saved", found.size()).is(1);
        t.expect("still torn", found.get(0).torn()).is(torn);
        t.expect("still pinned", found.get(0).pinned(end.length / 2));
        found.get(0).close();
        for (var b : Bodies.kept(t.level(), "test:cloth")) b.close();
    }
}
