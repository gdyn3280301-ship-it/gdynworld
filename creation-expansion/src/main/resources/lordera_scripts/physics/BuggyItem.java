package creation.physics;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;

/** 四轮悬挂越野车物品：右键地面放下整辆物理越野车，潜行右键越野车可回收。 */
public final class BuggyItem extends KitItem {
    @Override public String id() {
        return NS + "physics_buggy";
    }

    @Override public void configure(ScriptItem def) {
        def.texture("lordera_creation:item/physics_buggy").stackSize(1);
    }

    @Override protected void use(ServerPlayer p, boolean sneak) {
        Spot hit = look(p, 24);
        if (hit == null) {
            msg(p, "buggy.no_ground");
            return;
        }
        if (hit.body() != null && Buggy.TAG.equals(hit.body().tag())) {
            if (sneak) {
                hit.body().close();
                msg(p, "buggy.removed");
            } else {
                msg(p, "buggy.empty_hand_sit");
            }
            return;
        }
        double yawRad = Math.toRadians(-p.getYRot());
        Quaterniond rot = new Quaterniond().rotateY(yawRad);
        Vec3 pos = hit.world().add(0, 1.1, 0);
        RigidBody car = Bodies.assemble(p.serverLevel(), Buggy.TAG, pos, rot);
        if (car != null) {
            p.serverLevel().playSound(null, pos.x, pos.y, pos.z, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.7f, 1.2f);
            msg(p, "buggy.placed");
        }
    }

    private static void msg(ServerPlayer p, String key) {
        p.displayClientMessage(Component.translatable("message.lordera_creation." + key), true);
    }
}
