package space;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 船上的床：睡下跟着船走，起来站在船上，死了在船现在的地方醒。 */
public class BedTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 48)
    @Coroutine
    public void sleepsAndRespawnsAboard(TestSite t) {
        RigidBody ship = t.machine("lordera_creation:physics/machines/HoverDeck", 0, 3, 0);
        BlockPiece deck = ship.pieces().get(0);
        TestPlayer p = t.player(1, 3.6, 0);
        ServerPlayer raw = p.raw();
        p.mode(GameType.CREATIVE);
        sleep(20);
        p.give(new ItemStack(Items.RED_BED));
        BlockPos floor = deck.cellAt(ship.pose().world(new Vec3(1, 0, 1)));
        p.use(deck, floor, Direction.UP);
        BlockPos foot = floor.above();
        t.expect("bed placed", deck.get(foot).is(Blocks.RED_BED));
        raw.getInventory().clearContent();
        long day = t.level().getDayTime();
        t.level().setDayTime(18000);
        sleep(5);
        p.use(deck, foot, Direction.UP);
        t.expect("asleep", raw.isSleeping());
        Vec3 lying = ship.pose().local(raw.position());
        t.expect("lies in the bed", raw.position().distanceTo(deck.world(foot))).below(1.6);
        ship.velocity(new Vec3(4, 0, 0), new Vec3(0, 0.5, 0));
        sleep(20);
        t.expect("still asleep", raw.isSleeping());
        t.expect("carried in bed", ship.pose().local(raw.position()).distanceTo(lying)).below(0.4);
        t.shot("asleep", ship.position().add(5, 6, 6), ship.position());
        raw.stopSleepInBed(true, true);
        t.level().setDayTime(day);
        t.expect("gets up on deck", ship.pose().local(raw.position()).y).between(0.4, 1.2);
        t.expect("awake", !raw.isSleeping());
        ship.velocity(new Vec3(6, 0, 0), Vec3.ZERO);
        sleep(20);
        DimensionTransition wake = raw.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
        t.expect("respawn point found", !wake.missingRespawnBlock());
        t.expect("respawns by the bed, where the ship is now", wake.pos().distanceTo(deck.world(foot))).below(3);
        // 重启以后隐藏世界的坐标全变了，还是找得到；船没醒也找得到
        t.reopen();
        wake = raw.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
        RigidBody back = Bodies.near(t.level(), t.at(0, 3, 0), 24).get(0);
        t.expect("found after restart", !wake.missingRespawnBlock());
        t.expect("still by the bed", back.pose().local(wake.pos()).distanceTo(new Vec3(1, 0.5, 1))).below(3);
        sleep(15);
        BlockPiece again = back.pieces().get(0);
        again.destroy(again.cellAt(back.pose().world(new Vec3(1, 0.9, 1))), false);
        sleep(2);
        t.expect("bed gone, back to the world spawn", raw.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING).missingRespawnBlock());
    }
}
