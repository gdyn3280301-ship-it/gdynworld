package machines;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.physics.Seats;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestPlayer;
import com.gaodynasty.gdynworld.api.test.TestPlayer.Key;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import physics.parts.DoorPart;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 飞行甲板：开得动、边飞边盖；车的板件打得掉。 */
public class DeckTest extends ScriptTest {
    @Test(sizeX = 48, sizeZ = 96)
    @Coroutine
    public void flies(TestSite t) {
        RigidBody deck = t.machine("lordera_creation:physics/machines/HoverDeck", 0, 3, -30);
        BlockPiece hull = deck.pieces().get(0);
        TestPlayer p = t.player(0, 3.6, -28), hand = t.player(-1, 3.6, -32);
        hand.mode(GameType.CREATIVE);
        sleep(20);
        t.expect("hovers", t.local(deck.position()).y).near(3, 0.3);
        t.shot("deck", deck.position().add(9, 6, 9), deck.position());
        p.click(deck, "helm");
        t.expect("sits at helm", Seats.of(p.raw()) == deck);
        p.look(p.raw().getEyePosition().add(0, 2, 10));
        p.press(Key.FORWARD);
        sleep(60);
        t.expect("speed", deck.velocity().z).above(7);
        t.expect("climbs", t.local(deck.position()).y).above(5);
        // 船在飞，另一个人在上面盖东西
        t.expect("deckhand carried", Math.abs(deck.pose().local(hand.position()).z + 2)).below(0.6);
        hand.give(new ItemStack(Items.STONE_BRICKS, 9));
        hand.use(hull, new BlockPos(1, 0, -1), Direction.UP);
        t.expect("builds in flight", hull.get(new BlockPos(1, 1, -1)).is(Blocks.STONE_BRICKS));
        p.release(Key.FORWARD);
        p.press(Key.LEFT);
        sleep(40);
        t.expect("turns left", deck.spin().y).above(0.4);
        t.expect("stays level", deck.pose().rotate(new Vec3(0, 1, 0)).y).above(0.98);
        p.releaseAll();
        sleep(100);
        t.expect("comes to rest", deck.velocity().length()).below(0.1);
    }

    @Test(sizeX = 16, sizeZ = 32)
    @Coroutine
    public void carFallsApart(TestSite t) {
        RigidBody car = t.machine(CarTest.CAR, 0, 0.9, 0);
        TestPlayer p = t.player(0, 0, 4);
        p.give(new ItemStack(Items.NETHERITE_SWORD));
        sleep(40);
        double mass = car.mass();
        int hits = 0;
        while (car.parts().contains("hood") && hits < 12) {
            p.punch(car, "hood");
            hits++;
            sleep(20);
        }
        t.expect("hits to knock the hood off", hits).between(3, 6);
        t.expect("lighter", mass - car.mass()).near(1.2, 0.01);
        t.expect("rest of the car is fine", car.parts().contains("trunk") && car.active());
        DoorPart door = t.part(car, DoorPart.class);
        RigidBody leaf = door.leaf();
        p.teleport(leaf.position().add(1.8, -0.4, 0));
        for (int i = 0; i < 6 && door.on(); i++) {
            p.punch(leaf);
            sleep(20);
        }
        t.expect("door knocked off", !door.on() && leaf.active());
        t.shot("apart", car.position().add(4, 3, 5), car.position());
    }
}
