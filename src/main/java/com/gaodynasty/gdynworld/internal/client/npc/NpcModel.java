package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * Vanilla player model plus work animations, driven by the synced {@link NpcActivity}:
 * exaggerated digging swings that depend on the tool (pickaxe overhead chop, axe diagonal swing,
 * shovel scoop, bare-hand punch) and a reach-and-place motion while building.
 * Each NPC's cycle is offset by its id so a crew doesn't move in lockstep.
 */
public class NpcModel extends PlayerModel<GdynNpc> {
    private static final float DIG_PERIOD = 12.0F;
    private static final float PLACE_PERIOD = 14.0F;

    public NpcModel(ModelPart root) {
        super(root, false);
    }

    @Override
    public void setupAnim(GdynNpc npc, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        super.setupAnim(npc, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        float time = ageInTicks + (npc.getId() % 7) * 1.7F;
        switch (npc.activity()) {
            case DIGGING -> dig(npc.getMainHandItem(), time);
            case BUILDING -> place(time);
            default -> {
                return;
            }
        }
        // Keep the outer skin layer glued to the moved parts.
        leftSleeve.copyFrom(leftArm);
        rightSleeve.copyFrom(rightArm);
        jacket.copyFrom(body);
    }

    /** 0→1 wind-up, then a fast strike back to 0: shaped like a real swing, not a sine. */
    private static float strike(float time, float period) {
        float t = (time % period) / period;
        return t < 0.7F ? Mth.sin(t / 0.7F * Mth.HALF_PI) : 1.0F - (t - 0.7F) / 0.3F;
    }

    private void dig(ItemStack tool, float time) {
        float s = strike(time, DIG_PERIOD); // 1 = arm raised, 0 = hit
        if (tool.is(ItemTags.PICKAXES)) {
            // Big overhead chop with a forward lean on the hit.
            rightArm.xRot = Mth.lerp(s, -0.35F, -3.0F);
            rightArm.zRot = 0.05F;
            leftArm.xRot = Mth.lerp(s, -0.6F, -1.2F);
            body.xRot = Mth.lerp(s, 0.35F, -0.05F);
        } else if (tool.is(ItemTags.AXES)) {
            // Diagonal swing across the body with a twist.
            rightArm.xRot = Mth.lerp(s, -0.5F, -2.6F);
            rightArm.zRot = Mth.lerp(s, -0.35F, 0.9F);
            leftArm.xRot = Mth.lerp(s, -0.7F, -0.9F);
            body.yRot = Mth.lerp(s, -0.45F, 0.3F);
        } else if (tool.is(ItemTags.SHOVELS) || tool.is(ItemTags.HOES)) {
            // Two-handed scoop: push down and forward, lift back.
            float lift = Mth.lerp(s, -0.4F, -1.3F);
            rightArm.xRot = lift;
            leftArm.xRot = lift + 0.1F;
            rightArm.yRot = -0.25F;
            leftArm.yRot = 0.25F;
            body.xRot = Mth.lerp(s, 0.45F, 0.1F);
        } else {
            // Bare hand / other item: quick punches.
            float p = strike(time, DIG_PERIOD * 0.6F);
            rightArm.xRot = Mth.lerp(p, -1.65F, -0.9F);
            rightArm.yRot = Mth.lerp(p, -0.15F, 0.25F);
            body.yRot = Mth.lerp(p, -0.12F, 0.12F);
        }
    }

    private void place(float time) {
        float t = (time % PLACE_PERIOD) / PLACE_PERIOD;
        float reach = Mth.sin(t * Mth.TWO_PI) * 0.5F + 0.5F;
        rightArm.xRot = Mth.lerp(reach, -0.6F, -1.5F);
        rightArm.yRot = -0.2F;
        leftArm.xRot = -0.35F;
        body.xRot = Mth.lerp(reach, 0.0F, 0.25F);
    }
}
