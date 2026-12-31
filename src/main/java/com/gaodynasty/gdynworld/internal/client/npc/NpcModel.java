package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.api.script.client.ClientAnimations;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/**
 * NPC 用原版玩家模型。动作全部由客户端脚本管（{@link ClientAnimations}）：这里每帧把骨骼放回中立姿势，算出状态
 * （{@code pose} 摆好的姿势、{@code guard} 持枪守卫、{@code obey} 听令待命、{@code walk}、{@code idle}），交给脚本按优先级一层层套。
 * 原版人形动作（走路摆臂、头跟着看、挥砍、拉弓）也是脚本的一层（{@link #vanillaMotion}，内置脚本 core:NpcAnimations 挂成最低的底层）。
 */
public class NpcModel extends PlayerModel<GdynNpc> {
    public interface Children {
        boolean gdynworld$hasChildren();
    }

    net.minecraft.resources.ResourceLocation instanceSkin;
    int instanceLod;
    private ModelPart[] all;
    private final ModelPart[] drawOrder;

    public NpcModel(ModelPart root, boolean slim) {
        super(root, slim);
        var ordered = new java.util.ArrayList<ModelPart>(12);
        super.headParts().forEach(ordered::add);
        super.bodyParts().forEach(ordered::add);
        drawOrder = ordered.toArray(ModelPart[]::new);
    }

    @Override
    public void renderToBuffer(com.mojang.blaze3d.vertex.PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer buffer,
                               int light, int overlay, int color) {
        if (instanceSkin != null && !young && getClass() == NpcModel.class
                && !com.gaodynasty.gdynworld.internal.client.physics.LimbCapture.on
                && com.gaodynasty.gdynworld.internal.client.fx.NpcInstances.offer(this, drawOrder,
                        instanceSkin, instanceLod, pose, buffer, light, overlay, color)) return;
        if (!(buffer instanceof NpcVertices.Target)
                || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.npcVertexBatch()
                || !com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread() || !NpcVertices.available(buffer)) {
            drawParts(pose,buffer,light,overlay,color);
            return;
        }
        var batch = NpcVertices.borrow(buffer);
        boolean complete=false;
        try {
            drawParts(pose,batch,light,overlay,color);
            complete=true;
        } finally {
            batch.finish(complete);
        }
    }

    private void drawParts(com.mojang.blaze3d.vertex.PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer buffer,
                           int light, int overlay, int color) {
        if (young || getClass() != NpcModel.class
                || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.fastNpcModels()
                || !com.gaodynasty.gdynworld.internal.client.RenderMode.custom()
                || com.gaodynasty.gdynworld.internal.client.physics.LimbCapture.on) {
            super.renderToBuffer(pose, buffer, light, overlay, color);
            return;
        }
        // Same order as AgeableListModel. skipDraw suppresses the cube, never its child sockets.
        for (ModelPart part : drawOrder) {
            if (part.skipDraw && (Object) part instanceof Children info && !info.gdynworld$hasChildren()) continue;
            part.render(pose, buffer, light, overlay, color);
        }
    }

    @Override
    public void setupAnim(GdynNpc npc, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        // 原版人形动作要用的手势（脚本的原版动作层读这些）
        boolean drawingBow = npc.isUsingItem() && npc.getUseItem().getItem() instanceof net.minecraft.world.item.BowItem;
        rightArmPose = drawingBow ? ArmPose.BOW_AND_ARROW : npc.getMainHandItem().isEmpty() ? ArmPose.EMPTY : ArmPose.ITEM;
        leftArmPose = drawingBow || npc.getOffhandItem().isEmpty() ? ArmPose.EMPTY : ArmPose.ITEM;
        boolean obey = npc.obeying() && npc.activity() == NpcActivity.IDLE;
        crouching = obey;
        riding = npc.displayPose == 1; // 住户显示：坐着（原版骑乘的姿势）
        if (npc.displayPose != 0) {
            limbSwingAmount = 0; // 摆好的姿势不走路
        }
        attackTime = getAttackAnim(npc, ageInTicks);
        String state = npc.displayPose != 0 ? "pose"
                : npc.phase().endsWith("guarding") && attackTime <= 0.0F ? "guard"
                : obey ? "obey" : walking(npc, limbSwingAmount) ? "walk" : "idle";
        // 中立姿势，然后交给脚本
        for (ModelPart p : parts()) {
            p.resetPose();
        }
        ClientAnimations.apply(this, new ClientAnimations.Frame(npc, state, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch),
                npc.renderLod != 0);   // 渲染 LOD：远了只套底层
        // 外层皮肤跟着动
        hat.copyFrom(head);
        jacket.copyFrom(body);
        leftSleeve.copyFrom(leftArm);
        rightSleeve.copyFrom(rightArm);
        leftPants.copyFrom(leftLeg);
        rightPants.copyFrom(rightLeg);
    }

    /** 走路 / 空闲带滞回：拐弯、减速时摆幅在门槛上下抖，不滞回的话空闲动画会一会儿盖手臂一会儿放开，看着一突一突的。 */
    private static boolean walking(GdynNpc npc, float amount) {
        if (amount > 0.08F) {
            npc.animWalking = true;
        } else if (amount < 0.02F) {
            npc.animWalking = false;
        }
        return npc.animWalking;
    }

    private float getAttackAnim(GdynNpc npc, float ageInTicks) {
        return npc.getAttackAnim(ageInTicks - (float) Math.floor(ageInTicks));
    }

    private ModelPart[] parts() {
        if (all == null) {
            all = new ModelPart[] {head, body, rightArm, leftArm, rightLeg, leftLeg};
        }
        return all;
    }

    /** 原版人形动作（走路摆臂、空闲时手臂轻摆、头跟着看、挥砍、拉弓、蹲、坐）：给脚本的原版动作层用。 */
    public void vanillaMotion(ClientAnimations.Frame f) {
        super.setupAnim(f.npc(), f.limbSwing(), f.limbSwingAmount(), f.ageInTicks(), f.netHeadYaw(), f.headPitch());
    }

    /** 持枪守卫姿势：武器在前面扣住，手像盾牌一样举起，轻微呼吸。给脚本的守卫层用。 */
    public void guardHold(float time) {
        float breathe = Mth.sin(time * 0.1F) * 0.03F;
        rightArm.xRot = -0.95F + breathe;
        rightArm.yRot = -0.1F;
        leftArm.xRot = -1.15F + breathe;
        leftArm.yRot = 0.45F;
    }
}
