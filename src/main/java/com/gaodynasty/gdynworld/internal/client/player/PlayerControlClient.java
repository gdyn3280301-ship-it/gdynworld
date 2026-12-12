package com.gaodynasty.gdynworld.internal.client.player;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.player.PlayerControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;

import java.util.List;

/**
 * 行为树占着玩家的部位时断掉对应输入（原版每刻读完键盘后的 {@link MovementInputUpdateEvent} 里改，原版移动和物理照常）：
 * <ul>
 *   <li>腿：键盘移动、跳、潜行都不算；有路线就按路线算出前后左右的输入（镜头不动，只换算到玩家朝向），要上台阶就跳。</li>
 *   <li>手：挖、放、攻击、使用物品、中键选取都不触发。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class PlayerControlClient {
    private static boolean legs, hands;
    private static List<Vec3> path = List.of();
    private static float speed = 1;
    private static int index;

    private PlayerControlClient() {}

    public static void receive(PlayerControl.Payload p) {
        legs = p.legs();
        hands = p.hands();
        if (!p.path().equals(path)) {
            path = p.path();
            index = 0;
        }
        speed = p.speed();
    }

    public static boolean legs() {
        return legs;
    }

    public static boolean hands() {
        return hands;
    }

    public static List<Vec3> path() {
        return path;
    }

    public static int pathIndex() {
        return index;
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        legs = hands = false;
        path = List.of();
    }

    @SubscribeEvent
    static void onInteract(InputEvent.InteractionKeyMappingTriggered event) {
        if (hands) {
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    static void onMovementInput(MovementInputUpdateEvent event) {
        if (!legs) {
            return;
        }
        Input in = event.getInput();
        in.up = in.down = in.left = in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        if (!(event.getEntity() instanceof LocalPlayer player) || path.isEmpty()) {
            return;
        }
        Vec3 pos = player.position();
        // 走到了这个点（水平半格内、高度差不大）或者下一个点更近：往后挪
        while (index < path.size()) {
            Vec3 w = path.get(index);
            double dx = w.x - pos.x, dz = w.z - pos.z;
            boolean reached = dx * dx + dz * dz < 0.16 && Math.abs(w.y - pos.y) < 1.2;
            boolean skip = index + 1 < path.size() && path.get(index + 1).distanceToSqr(pos) < w.distanceToSqr(pos) && Math.abs(path.get(index + 1).y - pos.y) < 1.2;
            if (!reached && !skip) {
                break;
            }
            index++;
        }
        if (index >= path.size()) {
            player.setSprinting(false);
            return;
        }
        Vec3 w = path.get(index);
        double dx = w.x - pos.x, dz = w.z - pos.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len > 1e-4) {
            dx /= len;
            dz /= len;
            double yaw = Math.toRadians(player.getYRot());
            double sin = Math.sin(yaw), cos = Math.cos(yaw);
            // 原版把 (左, 前) 按朝向转成世界方向：x = 左·cos − 前·sin，z = 前·cos + 左·sin；这里反过来解
            float forward = (float) (-dx * sin + dz * cos);
            float left = (float) (dx * cos + dz * sin);
            float slow = len < 0.6 ? (float) Math.max(0.3, len / 0.6) : 1;   // 快到了放慢，不冲过头
            in.forwardImpulse = forward * slow;
            in.leftImpulse = left * slow;
            in.up = forward > 0.3F;
            in.down = forward < -0.3F;
            in.left = left > 0.3F;
            in.right = left < -0.3F;
        }
        boolean higher = w.y > pos.y + 0.5;
        if (player.isInWater() || player.isInLava()) {
            in.jumping = w.y > pos.y - 0.2;   // 水里：要往上就游
        } else if (player.onGround() && (higher && len < 1.6 || player.horizontalCollision)) {
            in.jumping = true;
        }
        player.setSprinting(speed > 1 && in.forwardImpulse > 0.8F && !player.isInWater());
    }
}
