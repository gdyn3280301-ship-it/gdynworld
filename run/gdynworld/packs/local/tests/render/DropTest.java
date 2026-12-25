package local.render;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.client.ClientPhysics;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.physics.DropPose;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 画面上的掉落物和 TNT：在船上不抖、不穿下去、躺得平；点 TNT 听得见。 */
public class DropTest extends ScriptTest {
    private static final Item[] ITEMS = {Items.DIAMOND_SWORD, Items.OAK_LOG, Items.TORCH, Items.IRON_INGOT, Items.CHEST, Items.OAK_STAIRS, Items.SHIELD, Items.COBBLESTONE};

    /** 客户端看到的它在船上的位置。 */
    private static Vec3 seen(int entity, int body) {
        return Minecraft.getInstance().submit(() -> {
            Entity e = Minecraft.getInstance().level.getEntity(entity);
            var pose = body < 0 ? null : ClientPhysics.pose(body, 1);
            return e == null ? null : pose == null ? e.position() : pose.local(e.position());
        }).join();
    }

    private static double lean(int entity) {
        return Minecraft.getInstance().submit(() -> DropPose.lean(Minecraft.getInstance().level.getEntity(entity))).join();
    }

    private static List<Entity> drop(TestSite t, Vec3 at, double dx) {
        List<Entity> out = new ArrayList<>();
        for (int i = 0; i < ITEMS.length; i++) {
            var e = new ItemEntity(t.level(), at.x + (i % 4 - 1.5) * dx, at.y, at.z + (i / 4 - 0.5) * dx, new ItemStack(ITEMS[i], i % 2 == 0 ? 1 : Math.min(20, ITEMS[i].getDefaultMaxStackSize())));
            e.setDeltaMovement(Vec3.ZERO);
            e.setPickUpDelay(32767);
            t.level().addFreshEntity(e);
            out.add(e);
        }
        return out;
    }

    private RigidBody deck(TestSite t, Vec3 at) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) cells.put(new BlockPos(x, 0, z), Blocks.OAK_PLANKS.defaultBlockState());
        cells.put(new BlockPos(2, 1, 2), Blocks.TNT.defaultBlockState());
        cells.put(new BlockPos(3, 1, 2), Blocks.GLASS.defaultBlockState());
        return Bodies.create(this, t.level()).blocks(new Colliders.Pose(new Vec3(-0.5, 0, -0.5)), cells).at(at).gravityScale(0).keep("test:drops").spawn();
    }

    @Test(sizeX = 32, sizeZ = 32, timeout = 1200)
    @Coroutine
    public void land(TestSite t) {
        if (t.eye() == null) return;
        var items = drop(t, t.at(0, 3, 4), 0.7);
        t.shot("ground", t.at(0, 2.2, 0.5), t.at(0, 0, 4));
        sleep(30);
        t.shot("lying", t.at(0, 2.2, 1.5), t.at(0, 0, 4));
        for (Entity e : items) t.expect(((ItemEntity) e).getItem().getItem() + " lies flat", lean(e.getId())).below(3);
    }

    @Test(sizeX = 32, sizeZ = 32, timeout = 2400)
    @Coroutine
    public void aboard(TestSite t) {
        if (t.eye() == null) return;
        RigidBody deck = deck(t, t.at(0, 4, 0));
        Vec3 c = deck.position();
        t.shot("before", c.add(0, 3, -6), c);
        sleep(20);
        var cargo = new ArrayList<>(drop(t, c.add(0, 2, 0), 0.7));
        var tnt = new PrimedTnt(t.level(), c.x - 2, c.y + 1.2, c.z - 2, null);
        tnt.setFuse(2000);
        tnt.setDeltaMovement(Vec3.ZERO);
        t.level().addFreshEntity(tnt);
        cargo.add(tnt);
        sleep(40);
        for (int phase = 0; phase < 3; phase++) {
            String name = phase == 0 ? "still" : phase == 1 ? "moving" : "stopped";
            Vec3[] was = new Vec3[cargo.size()];
            double worst = 0, low = 9;
            for (int i = 0; i < 80; i++) {
                if (phase == 1) deck.velocity(new Vec3(Math.sin(i * 0.08) * 3, Math.cos(i * 0.1) * 1.5, 0), new Vec3(0.12 * Math.cos(i * 0.08), 0.2, 0));
                if (phase == 2) deck.velocity(Vec3.ZERO, Vec3.ZERO);
                sleep(1);
                for (int k = 0; k < was.length; k++) {
                    Vec3 at = seen(cargo.get(k).getId(), deck.syncId());
                    if (at == null) continue;
                    if (was[k] != null && i > 5) worst = Math.max(worst, at.distanceTo(was[k]));
                    low = Math.min(low, at.y);
                    was[k] = at;
                }
            }
            t.expect(name + ": largest jump on screen in a tick", worst).below(0.06);
            t.expect(name + ": never sinks into the deck", low).above(0.97);
        }
        deck.teleport(deck.position(), new Quaterniond().rotationZ(Math.toRadians(14)).rotateY(0.5));
        sleep(30);
        Vec3 d = deck.position();
        t.shot("tilted", d.add(0, 3, -4.5), d);
        t.shot("tilted close", d.add(-1, 2.2, -2.5), d.add(-1, 1, 0));
        int heard = t.sounds().size();
        deck.pieces().get(0).set(new BlockPos(2, 2, 2), Blocks.REDSTONE_BLOCK.defaultBlockState());
        var trail = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            for (var e : t.level().getEntitiesOfClass(PrimedTnt.class, net.minecraft.world.phys.AABB.ofSize(deck.position(), 20, 20, 20)))
                if (e != tnt) trail.append(deck.pose().local(e.position().add(0, 0.49, 0))).append(e.onGround()).append(' ');
            sleep(1);
        }
        t.note("lit TNT", trail);
        t.shot("lit", d.add(0, 3, -4.5), d.add(1, 1, 1));
        t.expect("the fuse is heard", t.sounds().subList(heard, t.sounds().size()).toString().contains("tnt.primed"));
        for (var e : t.level().getEntitiesOfClass(PrimedTnt.class, net.minecraft.world.phys.AABB.ofSize(deck.position(), 20, 20, 20))) {
            if (e != tnt) {
                Vec3 at = deck.pose().local(e.position().add(0, 0.49, 0));   // 船歪着，会顺坡滑一点
                t.expect("lit TNT stays near where the block was", at.distanceTo(new Vec3(2, 1.5, 2))).below(1.2);
                t.expect("and on top of the deck", at.y).above(1.35);
            }
            e.discard();
        }
    }
}
