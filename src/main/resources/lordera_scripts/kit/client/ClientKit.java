package core.kit.client;

import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.WorldDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Use ClientKit.View only inside a ClientScript. The server strips the nested client code. */
public final class ClientKit {
    private ClientKit() {}

    public abstract static class View extends ClientScript {
        public static BlockHitResult aimedBlock() {
            var mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) return null;
            return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
        }

        public static BlockPos aimedOrAhead(double blocks, BlockPos fallback) {
            var hit = aimedBlock();
            if (hit != null) return hit.getBlockPos();
            var player = Minecraft.getInstance().player;
            if (player == null) return fallback;
            Vec3 aim = player.getEyePosition().add(player.getLookAngle().scale(blocks));
            return BlockPos.containing(aim);
        }

        /** World-space block coordinates. Call inside the current world draw callback. */
        public static void drawBox(WorldDraw draw, BlockPos pos, int argb) {
            draw.lineBox(new AABB(pos).inflate(0.002), argb);
        }

        public static void selection(WorldDraw draw, AABB box, int fill, int edge, boolean xray) {
            if ((fill >>> 24) != 0) draw.fillBox(box, fill);
            if (xray) draw.xrayLineBox(box, edge);
            else draw.lineBox(box, edge);
        }
    }
}
