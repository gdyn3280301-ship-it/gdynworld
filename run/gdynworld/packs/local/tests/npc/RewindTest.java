package npc;

import com.gaodynasty.gdynworld.api.script.*;
import com.gaodynasty.gdynworld.api.test.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 射击按开枪的人看到的位置算。 */
public class RewindTest extends ScriptTest {
    /** 猪每刻往旁边挪半格，朝它几刻前的位置开枪：玩家打得中，朝现在的位置打不中；猪自己开枪正好相反。 */
    @Test(sizeX = 20)
    @Coroutine
    public void ray(TestSite t) {
        var p = t.player(0, 1, -5).raw();
        var pig = t.spawn(EntityType.PIG, -4, 1, 0);
        var other = t.spawn(EntityType.PIG, 0, 1, -6);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        other.setNoAi(true);
        sleep(2);
        for (int i = 0; i <= 12; i++) {
            pig.setPos(t.at(-4 + i * 0.5, 1, 0));
            sleep(1);
        }
        double age = Rewind.age(p);
        t.expect("age", age).between(3, 8);
        t.expect("a mob sees now", Rewind.age(other)).is(0);
        Vec3 now = pig.position(), then = Rewind.position(pig, age);
        t.expect("lag in blocks", now.x - then.x).between(age * 0.5 - 0.6, age * 0.5 + 0.6);
        Vec3 up = new Vec3(0, 0.4, 0), from = t.at(0, 1.4, -5);
        t.expect("hits what the player saw", hit(p, from, then.add(up)) == pig);
        t.expect("misses where it is now", hit(p, from, now.add(up)) == null);
        t.expect("a mob hits where it is", hit(other, from, now.add(up)) == pig);
        t.expect("a mob misses the past", hit(other, from, then.add(up)) == null);
        // 传送以后不能打中传送前的影子
        pig.teleportTo(now.x, now.y, now.z + 9);
        sleep(1);
        t.expect("no ghost after a teleport", hit(p, from, now.add(up)) == null);
    }

    private static net.minecraft.world.entity.Entity hit(net.minecraft.world.entity.Entity who, Vec3 from, Vec3 aim) {
        var r = Rewind.ray(who, from, from.add(aim.subtract(from).scale(1.3)), 0, e -> e instanceof net.minecraft.world.entity.animal.Pig);
        return r == null ? null : r.getEntity();
    }
}
