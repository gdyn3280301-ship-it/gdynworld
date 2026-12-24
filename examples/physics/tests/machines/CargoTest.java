package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 掉落物、原版的船、矿车、TNT 待得住在会动的甲板上；活塞推得动人和物体。 */
public class CargoTest extends ScriptTest {
    private RigidBody deck(TestSite t, double z, Map<BlockPos, BlockState> more) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (int x = -2; x <= 2; x++) for (int k = -8; k <= 8; k++) cells.put(new BlockPos(x, 0, k), Blocks.OAK_PLANKS.defaultBlockState());
        cells.putAll(more);
        return Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), cells).at(t.at(0, 4, z)).gravityScale(0).keep("test:cargo").spawn();
    }

    private static <E extends Entity> E put(TestSite t, E e, Vec3 at) {
        e.setPos(at.x, at.y, at.z);
        t.level().addFreshEntity(e);
        return e;
    }

    @Test(sizeX = 16, sizeZ = 128)
    @Coroutine
    public void stays(TestSite t) {
        RigidBody deck = deck(t, -45, Map.of());
        Vec3 o = deck.position();
        List<Entity> cargo = new ArrayList<>();
        var item = new ItemEntity(t.level(), 0, 0, 0, new ItemStack(Items.DIAMOND));
        item.setDeltaMovement(Vec3.ZERO);
        cargo.add(put(t, item, o.add(1, 1.3, 5)));
        cargo.add(put(t, EntityType.BOAT.create(t.level()), o.add(0, 1.3, 2)));
        cargo.add(put(t, EntityType.MINECART.create(t.level()), o.add(0, 1.3, -1)));
        var tnt = new PrimedTnt(t.level(), 0, 0, 0, null);
        tnt.setFuse(2000);
        tnt.setDeltaMovement(Vec3.ZERO);
        cargo.add(put(t, tnt, o.add(0, 1.3, -4)));
        sleep(30);
        double[] z = new double[4];
        for (int i = 0; i < 4; i++) z[i] = deck.pose().local(cargo.get(i).position()).z;
        for (int i = 1; i <= 80; i++) {
            deck.velocity(new Vec3(0, 0, Math.min(8, i * 0.15)), new Vec3(0, 0.15 * Math.sin(i * 0.08), 0));
            sleep(1);
        }
        for (int i = 0; i < 4; i++) {
            Entity e = cargo.get(i);
            String name = e.getType().toShortString();
            Vec3 l = deck.pose().local(e.position());
            t.expect(name + " is there", e.isAlive());
            t.expect(name + " on deck", l.y).near(1, 0.06);
            t.expect(name + " stays put", l.z).near(z[i], 0.3);
        }
        tnt.discard();
    }

    /** 重的原版东西压得动甲板。 */
    @Test(sizeX = 16, sizeZ = 24)
    @Coroutine
    public void weighs(TestSite t) {
        RigidBody deck = deck(t, 0, Map.of());
        put(t, EntityType.BOAT.create(t.level()), deck.position().add(0, 1.1, 7));
        sleep(40);
        t.expect("deck tips under the boat", deck.pose().rotate(new Vec3(0, 0, 1)).y).below(-0.005);
    }

    @Test(sizeX = 16, sizeZ = 24)
    @Coroutine
    public void pistonAboard(TestSite t) {
        var head = Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST);
        RigidBody deck = deck(t, 0, Map.of(new BlockPos(-2, 1, 0), head));
        // 船头转 30 度，推的方向也得跟着转
        deck.teleport(deck.position(), new org.joml.Quaterniond().rotationY(Math.toRadians(30)));
        sleep(5);
        var stand = put(t, EntityType.ARMOR_STAND.create(t.level()), deck.pose().world(new Vec3(-0.9, 1.01, 0)));
        sleep(10);
        Vec3 was = deck.pose().local(stand.position());
        deck.pieces().get(0).set(new BlockPos(-2, 2, 0), Blocks.REDSTONE_BLOCK.defaultBlockState());
        sleep(12);
        Vec3 now = deck.pose().local(stand.position());
        t.note("pushed", now.subtract(was));
        t.expect("pushed along the ship", now.x - was.x).between(0.4, 1.3);
        t.expect("not sideways", now.z - was.z).near(0, 0.1);
    }

    @Test(sizeX = 24, sizeZ = 16)
    @Coroutine
    public void pistonAshore(TestSite t) {
        BlockPos at = BlockPos.containing(t.at(-4, 0.5, 0));
        RigidBody box = Bodies.create(this, t.level(), Colliders.box(1, 1, 1)).mass(2).at(Vec3.atCenterOf(at.east())).spawn();
        sleep(10);
        double x = box.position().x;
        t.level().setBlockAndUpdate(at, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        t.level().setBlockAndUpdate(at.above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        sleep(15);
        t.note("moved", box.position().x - x);
        t.expect("box pushed", box.position().x - x).between(0.9, 6);
    }
}
