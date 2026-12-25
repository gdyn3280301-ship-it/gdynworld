package vfx;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Damages;
import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Explosions;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 自定义爆炸：墙挡得住、信号只来一次；战损冒烟。 */
public class BlastTest extends ScriptTest {
    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void wall(TestSite t) {
        t.fill(3, 0, -4, 3, 4, 4, Blocks.OBSIDIAN.defaultBlockState());
        t.fill(5, 0, -1, 5, 1, 1, Blocks.OAK_PLANKS.defaultBlockState());
        t.fill(-5, 0, -1, -5, 1, 1, Blocks.OAK_PLANKS.defaultBlockState());
        LivingEntity[] two = new LivingEntity[2];
        for (int i = 0; i < 2; i++) {
            two[i] = EntityType.IRON_GOLEM.create(t.level());
            two[i].setPos(t.at(i == 0 ? -4 : 7, 0, 3));
            t.level().addFreshEntity(two[i]);
        }
        int[] heard = {0};
        own(Explosions.BLAST.on(b -> heard[0]++));
        sleep(2);
        Explosions.at(t.level(), t.at(0, 1, 0)).sphere(8).power(6).damage(30).friendlyFire(true).knockback(0).detonate();
        t.shot("flash", t.at(-4, 6, -14), t.at(0, 1, 0));
        t.expect("one signal", heard[0]).is(1);
        t.expect("open side gone", t.level().getBlockState(t.block(-5, 0, 0)).isAir());
        t.expect("behind the wall stays", !t.level().getBlockState(t.block(5, 0, 0)).isAir());
        float open = two[0].getMaxHealth() - two[0].getHealth(), hidden = two[1].getMaxHealth() - two[1].getHealth();
        t.note("hurt", open + " / " + hidden);
        t.expect("the wall protects", hidden).below(open * 0.4);
        for (int i = 0; i < 4; i++) {
            sleep(3);
            t.shot("after" + i, t.at(-4, 6, -14), t.at(0, 1, 0));
        }
        for (var e : two) e.discard();
    }

    /** 烟往上翻、跟着风走，开不开光影都看一遍。 */
    @Test(sizeX = 40, sizeZ = 40, timeout = 2400)
    @Coroutine
    public void plume(TestSite t) {
        if (t.eye() == null) return;
        t.level().setDayTime(3000);
        own(com.gaodynasty.gdynworld.api.physics.Physics.wind(this, t.level(), new net.minecraft.world.phys.AABB(t.block(0, 0, 0)).inflate(30), at -> new Vec3(3, 0, 0)));
        for (int on = 0; on < 2; on++) {
            render.CelestialTest.set("enabled", on);
            sleep(on == 1 ? 120 : 20);
            String name = on == 1 ? "shaded " : "plain ";
            t.shot(name + "before", t.at(-3, 5, -18), t.at(1, 4, 0));
            Explosions.at(t.level(), t.at(0, 1, 0)).sphere(6).power(0).damage(0).knockback(0).detonate();
            t.shot(name + "burst", t.at(-3, 5, -18), t.at(1, 4, 0));
            for (int i = 0; i < 5; i++) {
                t.shot(name + i, t.at(-3, 5, -18), t.at(1, 4, 0));
                sleep(i < 2 ? 3 : 30);
            }
            sleep(100);
        }
        render.CelestialTest.set("enabled", 0);
    }

    @Test(sizeX = 24, sizeZ = 24)
    @Coroutine
    public void scars(TestSite t) {
        for (var r : new PhysicsRule[]{PhysicsRule.SCARS, PhysicsRule.DAMAGE}) own(r.force(this, true));
        Map<BlockPos, BlockState> hull = new HashMap<>();
        for (int x = 0; x < 7; x++) for (int y = 0; y < 2; y++) for (int z = 0; z < 3; z++) hull.put(new BlockPos(x, y, z), Blocks.OAK_PLANKS.defaultBlockState());
        RigidBody b = Bodies.create(this, t.level()).blocks(new com.gaodynasty.gdynworld.api.physics.Colliders.Pose(new Vec3(-0.5, -0.5, -0.5)), hull).at(t.at(-3, 3, 0)).gravityScale(0).strength(0).velocity(new Vec3(1, 0, 0), Vec3.ZERO).spawn();
        sleep(2);
        var piece = b.pieces().get(0);
        for (int x = 0; x < 7; x++) Damages.add(piece.level(), piece.at(new BlockPos(x, 1, 1)), 1, false);
        for (int i = 0; i < 3; i++) {
            sleep(20);
            t.shot("smoke" + i, b.position().add(3, 5, -8), b.position().add(3, 1, 1));
        }
        t.expect("still one body", b.active());
    }
}
