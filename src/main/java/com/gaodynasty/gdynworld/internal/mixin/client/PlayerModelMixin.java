package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.script.client.ClientAnimations;
import com.gaodynasty.gdynworld.api.script.client.GlbArmPose;
import net.minecraft.client.player.AbstractClientPlayer;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 原版玩家模型摆完姿势以后，套服务端给这个实体放的动作动画（{@code NpcAnimation.play}）。没在放什么只多一次查表。
 * NPC 的模型自己套（含默认姿势和程序动画），这里跳过。
 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin<T extends LivingEntity> {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void gdynworld$actions(T entity, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch,
                                   CallbackInfo ci) {
        if (!(entity instanceof GdynNpc)) {
            ClientAnimations.applyActions((PlayerModel<?>) (Object) this, entity, ageInTicks);
            if (entity instanceof AbstractClientPlayer player)
                GlbArmPose.apply((PlayerModel<?>) (Object) this, player, netHeadYaw, headPitch);
        }
    }
}
