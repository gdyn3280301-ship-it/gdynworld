package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.physics.LimbCapture;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** 拆模型时要知道现在画的是哪一节；平时只看一个开关。 */
@Mixin(ModelPart.class)
public abstract class ModelPartMixin implements com.gaodynasty.gdynworld.internal.client.npc.NpcModel.Children {
    @Shadow @Final private java.util.Map<String, ModelPart> children;

    @Override public boolean gdynworld$hasChildren() { return !children.isEmpty(); }

    @Shadow @Final private List<ModelPart.Cube> cubes;

    @Inject(method = "compile", at = @At("HEAD"))
    private void gdynworld$enter(PoseStack.Pose pose, VertexConsumer to, int light, int overlay, int color, CallbackInfo ci) {
        if (LimbCapture.on && !cubes.isEmpty()) LimbCapture.enter(this, pose);
    }

    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", at = @At("RETURN"))
    private void gdynworld$leave(PoseStack pose, VertexConsumer to, int light, int overlay, int color, CallbackInfo ci) {
        if (LimbCapture.on) LimbCapture.leave(this);
    }
}
