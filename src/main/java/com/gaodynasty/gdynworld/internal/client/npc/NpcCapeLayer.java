package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

/**
 * NPC 的披风（{@code NpcLook.cape}）：照原版玩家披风层（{@code CapeLayer}）画人形模型自带的披风块，贴图按 ID 取（内置直接读，外置下载好以后）。
 * 原版按玩家单独记的披风滞后位置算飘动；NPC 没有那几个字段，用这一刻的位移代替（走得越快、披风扬得越高），走路时随步子上下摆。
 */
final class NpcCapeLayer extends RenderLayer<GdynNpc, NpcModel> {
    NpcCapeLayer(RenderLayerParent<GdynNpc, NpcModel> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, GdynNpc npc, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        String id = npc.capeId();
        if (id.isEmpty() || npc.isInvisible() || npc.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return;
        }
        ResourceLocation tex = ClientAssets.texture(id);
        if (tex == null) {
            return;   // 外置的还在下载
        }
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 0.125F);
        double dx = (npc.xo - npc.getX()) * 2.5, dy = (npc.yo - npc.getY()) * 2.5, dz = (npc.zo - npc.getZ()) * 2.5;
        float body = Mth.rotLerp(partialTick, npc.yBodyRotO, npc.yBodyRot);
        double sin = Mth.sin(body * Mth.DEG_TO_RAD), cos = -Mth.cos(body * Mth.DEG_TO_RAD);
        float lift = Mth.clamp((float) dy * 10.0F, -6.0F, 32.0F);
        float back = Mth.clamp((float) (dx * sin + dz * cos) * 100.0F, 0.0F, 150.0F);
        float side = Mth.clamp((float) (dx * cos - dz * sin) * 100.0F, -20.0F, 20.0F);
        lift += Mth.sin(limbSwing * 0.6662F) * 32.0F * Math.min(1.0F, limbSwingAmount) * 0.25F;
        if (npc.isCrouching()) {
            lift += 25.0F;
            pose.translate(0.0F, 0.142F, -0.0178F);
        }
        pose.mulPose(Axis.XP.rotationDegrees(6.0F + back / 2.0F + lift));
        pose.mulPose(Axis.ZP.rotationDegrees(side / 2.0F));
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - side / 2.0F));
        getParentModel().renderCloak(pose, buffers.getBuffer(RenderType.entitySolid(tex)), light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
