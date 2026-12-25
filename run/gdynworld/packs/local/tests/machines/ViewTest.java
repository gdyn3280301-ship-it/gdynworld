package machines;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.internal.client.physics.ClientTilt;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 可选的「上船视角跟随倾斜」。只在 --view 时有客户端。 */
public class ViewTest extends ScriptTest {
    private record Seen(Vec3 up, Vec3 look, Vec3 camera, Vec3 cameraLook) {}

    private static Seen seen() {
        var mc = Minecraft.getInstance();
        return mc.submit(() -> {
            var c = mc.gameRenderer.getMainCamera();
            return new Seen(ClientTilt.up(), mc.player.getViewVector(1), new Vec3(c.getUpVector()), new Vec3(c.getLookVector()));
        }).join();
    }

    /** 甲板往一边歪 20 度，朝四个方向站着：画面的上就是甲板的上，看着的地方在甲板上不变。 */
    @Test(sizeX = 16, sizeZ = 16, values = {0, 1, 2, 3, 4})
    @Coroutine
    public void leans(TestSite t, double way) {
        var eye = t.eye();
        if (eye == null) return;
        int was = GdynClientConfig.shipView();
        boolean on = way < 4;
        GdynClientConfig.setShipView(on ? 100 : 0);
        try {
            RigidBody deck = Bodies.create(this, t.level(), Colliders.box(9, 1, 9)).at(t.at(0, 4, 0)).mass(5000).gravityScale(0).look(Blocks.SPRUCE_PLANKS.defaultBlockState()).spawn();
            eye.setGameMode(GameType.SURVIVAL);
            Vec3 stand = t.at(0, 4.5, 0), look = Vec3.directionFromRotation(0, (float) way * 90);
            eye.teleportTo(t.level(), stand.x, stand.y, stand.z, (float) way * 90, 0);
            sleep(20);
            for (int i = 0; i < 20; i++) {
                deck.velocity(Vec3.ZERO, new Vec3(0, 0, Math.toRadians(20)));
                sleep(1);
            }
            for (int i = 0; i < 25; i++) {
                deck.velocity(Vec3.ZERO, Vec3.ZERO);
                sleep(1);
            }
            Seen s = seen();
            Vec3 up = deck.pose().rotate(new Vec3(0, 1, 0));
            t.note("deck up", up);
            t.note("seen", s);
            if (on) {
                t.expect("knows the deck's up", s.up.dot(up)).above(0.9995);
                t.expect("up on screen", s.camera.dot(up)).above(0.998);
                t.expect("still looks at the same spot on deck", s.look.dot(deck.pose().rotate(look))).above(0.998);
                t.expect("crosshair is true", s.cameraLook.dot(s.look)).above(0.9999);
            } else {
                t.expect("horizon stays level", s.camera.y).above(0.9999);
            }
            deck.close();
            sleep(40);
            t.expect("level again", seen().up.y).above(0.9999);
        } finally {
            GdynClientConfig.setShipView(was);
            eye.setGameMode(GameType.SPECTATOR);
        }
    }

    /** 坐上去以后画面紧跟服务端，不再攒两刻；走起来还是匀的。 */
    @Test(sizeX = 16, sizeZ = 96, values = {0, 1})
    @Coroutine
    public void keepsUp(TestSite t, double sit) {
        var eye = t.eye();
        if (eye == null) return;
        RigidBody car = Bodies.create(this, t.level(), Colliders.box(3, 1, 3)).at(t.at(0, 4, -40)).mass(50).gravityScale(0).look(Blocks.IRON_BLOCK.defaultBlockState()).spawn();
        eye.setGameMode(GameType.SURVIVAL);
        Vec3 top = car.position().add(0, 0.5, 0);
        eye.teleportTo(t.level(), top.x, top.y, top.z, 0, 0);
        try {
            sleep(10);
            if (sit > 0) com.gaodynasty.gdynworld.api.physics.Seats.sit(eye, car, new Vec3(0, 0.6, 0));
            sleep(45);
            double lag = 0;
            int shown0 = car.syncId();
            // 走得匀不匀在客户端自己的刻上看，从服务端取样会跟它的刻对不齐
            var seen = java.util.Collections.synchronizedList(new java.util.ArrayList<Double>());
            java.util.function.Consumer<net.neoforged.neoforge.client.event.ClientTickEvent.Post> each = e -> {
                var pose = com.gaodynasty.gdynworld.api.script.client.ClientPhysics.pose(shown0, 1);
                if (pose != null) seen.add(pose.position().z);
            };
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ClientTickEvent.Post.class, each);
            for (int i = 0; i < 60; i++) {
                car.velocity(new Vec3(0, 0, 10), Vec3.ZERO);
                sleep(1);
                int id = car.syncId();
                var mc = Minecraft.getInstance();
                double shown = mc.submit(() -> com.gaodynasty.gdynworld.api.script.client.ClientPhysics.pose(id, 1).position().z).join();
                if (i == 24) seen.clear();
                if (i >= 25) lag += (car.position().z - shown) / 0.5 / 35;
            }
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.unregister(each);
            double rough = 0, back = 0;
            for (int i = 1; i < seen.size(); i++) {
                rough = Math.max(rough, Math.abs(seen.get(i) - seen.get(i - 1) - 0.5));
                back = Math.min(back, seen.get(i) - seen.get(i - 1));
            }
            t.note("ticks behind", lag);
            t.note("roughest step", rough);
            t.expect("never pulled back", back).above(-0.001);
            t.expect("moves evenly", rough).below(0.2);
            if (sit > 0) t.expect("driver sees it two ticks sooner", lag).below(2.2);
            else t.expect("others still smoothed", lag).between(1.3, 4);
        } finally {
            eye.stopRiding();
            eye.setGameMode(GameType.SPECTATOR);
        }
    }
}
