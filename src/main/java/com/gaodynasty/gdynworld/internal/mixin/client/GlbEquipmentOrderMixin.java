package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.script.client.GlbEquipment;
import com.gaodynasty.gdynworld.internal.client.PlayerBodyLayer;
import com.gaodynasty.gdynworld.internal.client.asset.GlbLayerOrder;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import java.util.List;

@Mixin(LivingEntityRenderer.class)
public abstract class GlbEquipmentOrderMixin {
    @Unique private GlbLayerOrder<RenderLayer<?, ?>> gdynworld$equipmentOrder;

    @ModifyExpressionValue(method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;layers:Ljava/util/List;"))
    private List<RenderLayer<?, ?>> gdynworld$prepareEquipment(List<RenderLayer<?, ?>> layers, LivingEntity entity) {
        if (!GlbEquipment.prepare(entity)) return layers;
        if (gdynworld$equipmentOrder == null) gdynworld$equipmentOrder = new GlbLayerOrder<>();
        return gdynworld$equipmentOrder.beforeEquipment(layers, PlayerBodyLayer.class, ItemInHandLayer.class, CapeLayer.class);
    }
}
