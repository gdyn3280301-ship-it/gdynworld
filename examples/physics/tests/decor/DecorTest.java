package decor;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Decor;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.physics.DecorWorld;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 只有样子的物理物体和布娃娃，都在客户端算，只在 --view 时跑。 */
public class DecorTest extends ScriptTest {
    private static boolean blind(TestSite t) {
        if (t.eye() != null) return false;
        t.note("skipped", "needs --view");
        return true;
    }

    /** 掉在地上、台阶上、水里，会停下来睡着，到时间全没了。 */
    @Test(sizeX = 16, sizeZ = 16, timeout = 900)
    @Coroutine
    public void debris(TestSite t) {
        if (blind(t)) return;
        t.fill(-6, 0, -6, -2, 0, -2, Blocks.OAK_STAIRS.defaultBlockState());
        t.fill(2, 0, 2, 7, 1, 7, Blocks.STONE.defaultBlockState());
        t.fill(3, 0, 3, 6, 1, 6, Blocks.WATER.defaultBlockState());
        t.shot("before", t.at(0, 8, -11), t.at(0, 0, 1));
        for (int i = 0; i < 60; i++) {
            Decor d = i % 4 == 0 ? Decor.item(new ItemStack(Items.DIAMOND_SWORD)) : i % 4 == 1 ? Decor.block(Blocks.OAK_PLANKS.defaultBlockState()).size(0.4).pile().mass(0.03)
                    : i % 4 == 2 ? Decor.block(Blocks.BRICKS.defaultBlockState()).size(0.5, 0.25, 0.3).pile() : Decor.block(Blocks.SLIME_BLOCK.defaultBlockState()).shaped(Colliders.sphere(0.2)).material(0.6, 0.7);
            d.life(400).velocity(new Vec3(i % 7 - 3, 5, i % 5 - 2), new Vec3(i % 3, 4, i % 4)).spawn(t.level(), t.at(i % 10 - 4, 3 + i % 6, i / 10 * 1.5 - 4));
        }
        sleep(20);
        t.shot("falling", t.at(0, 8, -11), t.at(0, 0, 1));
        sleep(150);
        t.shot("landed", t.at(0, 8, -11), t.at(0, 0, 1));
        t.note("ms", DecorWorld.ms);
        t.note("awake", DecorWorld.awake());
        t.expect("pieces", DecorWorld.count()).between(50, 60);
        t.expect("mostly asleep", DecorWorld.awake()).below(25);
        sleep(260);
        t.expect("all gone", DecorWorld.count()).below(1);
    }

    /** 落在开着的船上跟着走。 */
    @Test(sizeX = 40, sizeZ = 16, timeout = 400)
    @Coroutine
    public void aboard(TestSite t) {
        if (blind(t)) return;
        RigidBody deck = Bodies.create(this, t.level(), Colliders.box(6, 0.5, 6)).at(t.at(-10, 3, 0)).look(Blocks.SPRUCE_PLANKS.defaultBlockState()).mass(100).gravityScale(0).spawn();
        t.shot("deck", t.at(-10, 8, -9), t.at(-10, 3, 0));
        for (int i = 0; i < 9; i++) Decor.block(Blocks.BRICKS.defaultBlockState()).size(0.4).life(300).spawn(t.level(), t.at(-11 + i % 3, 4, -1 + i / 3));
        sleep(30);
        for (int i = 0; i < 80; i++) {
            deck.velocity(new Vec3(4, 0, 0), Vec3.ZERO);
            sleep(1);
        }
        t.shot("carried", deck.position().add(0, 5, -9), deck.position());
        t.expect("still aboard", DecorWorld.lowest() - deck.position().y).above(0.3);
        deck.close();
        sleep(5);
    }

    /** 各种东西死掉。 */
    @Test(sizeX = 24, sizeZ = 16, timeout = 700)
    @Coroutine
    public void ragdolls(TestSite t) {
        if (blind(t)) return;
        t.shot("view", t.at(0, 4, -10), t.at(0, 1, 0));
        var npc = t.npc(-8, 0, 0);
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        npc.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        npc.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        List<EntityType<? extends Mob>> kinds = List.of(EntityType.ZOMBIE, EntityType.COW, EntityType.CREEPER, EntityType.SPIDER, EntityType.VILLAGER, EntityType.IRON_GOLEM, EntityType.CHICKEN);
        java.util.List<LivingEntity> all = new java.util.ArrayList<>();
        all.add(npc);
        for (int i = 0; i < kinds.size(); i++) {
            Mob m = t.spawn(kinds.get(i), -5.5 + i * 2.2, 0, 0);
            m.setNoAi(true);
            m.setYRot(180);
            m.setYBodyRot(180);
            all.add(m);
        }
        sleep(20);
        t.shot("alive", t.at(0, 4, -10), t.at(0, 1, 0));
        for (var e : all) e.hurt(t.level().damageSources().generic(), 1000);
        sleep(4);
        t.note("limbs", DecorWorld.count());
        t.shot("start", t.at(0, 4, -10), t.at(0, 1, 0));
        t.expect("limbs", DecorWorld.count()).above(30);
        sleep(60);
        t.shot("lying", t.at(0, 4, -10), t.at(0, 1, 0));
        t.note("ms", DecorWorld.ms);
        t.expect("above ground", DecorWorld.lowest() - t.at(0, 0, 0).y).above(-0.1);
        t.level().explode(null, t.at(0, 0.5, 1).x, t.at(0, 0.5, 1).y, t.at(0, 0.5, 1).z, 3, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
        sleep(6);
        t.shot("blown", t.at(0, 5, -12), t.at(0, 2, 0));
        sleep(130);
        t.expect("gone", DecorWorld.count()).below(1);
    }
}
