package creation.aviation;

import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 物理螺旋桨飞机召唤器脚本：
 * <ul>
 *   <li>右键：在前方空地召唤一架完整可飞的真物理螺旋桨飞机（含旋转螺旋桨、机翼升力与三点起落架）；</li>
 *   <li>潜行右键：回收周围 16 格内已召唤的飞机。</li>
 * </ul>
 */
public final class PlaneSpawnerScript extends ItemScript {
    @Override
    public String id() {
        return "lordera_creation:plane_spawner";
    }

    @Before("use")
    public InteractionResult onUse(Level level, Player player, InteractionHand hand, ItemStack stack) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.SUCCESS;
        }
        if (sp.isShiftKeyDown()) {
            int n = DemoPlaneRuntime.removeNear(sl, sp.position());
            sp.displayClientMessage(Component.translatable(
                    n > 0 ? "message.lordera_creation.plane.removed" : "message.lordera_creation.plane.none_near", n), true);
            return InteractionResult.SUCCESS;
        }
        Vec3 look = sp.getLookAngle();
        Vec3 horiz = new Vec3(look.x, 0.0, look.z);
        if (horiz.lengthSqr() < 1e-4) horiz = new Vec3(0, 0, -1);
        else horiz = horiz.normalize();

        Vec3 spawnAt = sp.position().add(horiz.scale(6.5)).add(0.0, 2.0, 0.0);
        if (DemoPlaneRuntime.spawnPlane(sl, spawnAt, sp.getYRot())) {
            sl.playSound(null, spawnAt.x, spawnAt.y, spawnAt.z, SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.65F, 1.3F);
            sp.displayClientMessage(Component.translatable("message.lordera_creation.plane.spawned"), true);
        }
        return InteractionResult.SUCCESS;
    }
}
