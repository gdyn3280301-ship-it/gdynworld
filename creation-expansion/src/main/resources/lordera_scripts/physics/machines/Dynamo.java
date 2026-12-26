package creation.physics.machines;

import com.gaodynasty.gdynworld.api.physics.BodyPlan;
import com.gaodynasty.gdynworld.api.physics.BodyScript;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import physics.parts.AnchorPart;
import physics.parts.BearingPart;
import physics.parts.GeneratorPart;
import physics.parts.HullPart;

import java.util.ArrayList;
import java.util.List;

/**
 * 发电机：右键推一把飞轮，潜行右键换负载（断路、轻载、重载、短路）。接的负载越重，飞轮停得越快；断路时几乎不拖。
 * 再给它通电（最后一档）就是电动机。
 */
public class Dynamo extends BodyScript {
    final HullPart base = new HullPart(new Vec3(0, 1.4, -0.6), new Vec3(2.2, 2.8, 0.5), 8);
    final AnchorPart anchor = new AnchorPart();
    final BearingPart wheel = new BearingPart(new Vec3(0, 1.5, 0), new Vec3(0, 0, 1), wheel(), 6, Blocks.COPPER_BLOCK.defaultBlockState());
    final GeneratorPart coil = new GeneratorPart(wheel);

    /** 立着的轮子，留一根把手看得出在转。 */
    private static Colliders.Shape wheel() {
        double h = Math.sqrt(0.5);
        List<Colliders.Box> all = new ArrayList<>(Colliders.cylinder(1, 0.35).moved(new Colliders.Pose(Vec3.ZERO, new Quaterniond(h, 0, 0, h))).boxes());
        all.add(new Colliders.Box(new Colliders.Pose(new Vec3(0.7, 0, 0.3)), new Vec3(0.2, 0.2, 0.3)));
        return new Colliders.Shape(all);
    }

    @Override public void plan(BodyPlan plan) {
        plan.look(Blocks.POLISHED_DEEPSLATE.defaultBlockState());
    }

    @Override public void onAttach(RigidBody body) {
        read(body);
        body.onTouch(this, t -> {
            if (t.player().isShiftKeyDown()) {
                body.data().putInt("load", (coil.load().ordinal() + 1) % GeneratorPart.Load.values().length);
                read(body);
                say(t.player());
            } else if (wheel.rotor() != null) coil.kick(12);
        });
    }

    private void read(RigidBody body) {
        coil.load(GeneratorPart.Load.values()[Math.clamp(body.data().getInt("load"), 0, GeneratorPart.Load.values().length - 1)]);
    }

    private void say(Player p) {
        p.displayClientMessage(Component.translatable("message.demo.dynamo", Component.translatable("message.demo.dynamo." + coil.load().name().toLowerCase(java.util.Locale.ROOT)),
                String.format("%.1f", coil.speed()), String.format("%.2f", coil.current()), String.format("%.1f", coil.power()), String.format("%.1f", coil.heat())), true);
    }

    @Update(interval = 10)
    public void show(RigidBody body) {
        read(body);
        if (Math.abs(coil.speed()) < 0.2) return;
        for (Player p : body.level().players()) if (p.distanceToSqr(body.position()) < 25) say(p);
    }
}
