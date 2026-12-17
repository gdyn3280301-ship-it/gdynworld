package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.client.ClientModels;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderArmEvent;

/** Render-thread scope, only during the vanilla item draw of a replaced hand. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class FirstPersonArms {
    private FirstPersonArms() {}
    private static RenderHooks.ArmFrame hidden;
    private static long nextWarning;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    static void arm(RenderArmEvent event) {
        if (hidden != null && event.getPlayer() == hidden.player() && event.getArm() == hidden.arm())
            event.setCanceled(true);
    }

    public static RenderHooks.ArmFrame swap(RenderHooks.ArmFrame frame) {
        var previous = hidden;
        hidden = frame;
        return previous;
    }

    public static HumanoidArm physical(InteractionHand side, HumanoidArm dominant) {
        return side == InteractionHand.MAIN_HAND ? dominant : dominant.getOpposite();
    }

    public static boolean eligible(AbstractClientPlayer player, ItemStack rendered) {
        // Vanilla may draw both map hands through a single slot, including during equip transitions.
        return !player.isScoping() && !player.isInvisible() && !rendered.has(DataComponents.MAP_ID)
                && !player.getMainHandItem().has(DataComponents.MAP_ID)
                && !player.getOffhandItem().has(DataComponents.MAP_ID);
    }

    public static void transform(PoseStack pose, RenderHooks.Pose transform) {
        var offset = transform.offset();
        var angles = transform.degrees();
        pose.translate(offset.x, offset.y, offset.z);
        if (angles.x != 0) pose.mulPose(Axis.XP.rotationDegrees((float) angles.x));
        if (angles.y != 0) pose.mulPose(Axis.YP.rotationDegrees((float) angles.y));
        if (angles.z != 0) pose.mulPose(Axis.ZP.rotationDegrees((float) angles.z));
        pose.scale(transform.scale(), transform.scale(), transform.scale());
    }

    /** A missing resource must not suppress the original hand or its item. */
    public static boolean draw(RenderHooks.HandAppearance plan, PoseStack pose, MultiBufferSource buffers, int light) {
        if (plan.model() == null) return true;
        pose.pushPose();
        try {
            transform(pose, plan.pose());
            return ClientModels.draw(plan.model(), pose, buffers, light);
        } catch (RuntimeException | LinkageError error) {
            long now = System.nanoTime();
            if (nextWarning == 0 || now - nextWarning >= 0) {
                nextWarning = now + 5_000_000_000L;
                LogUtils.getLogger().warn("Could not draw first-person model {}", plan.model().id(), error);
            }
            return false;
        } finally {
            pose.popPose();
        }
    }
}
