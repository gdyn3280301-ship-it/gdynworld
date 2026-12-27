package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import com.gaodynasty.gdynworld.internal.slot.SlotMob;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.resources.ResourceLocation;

/** The common HumanoidAttachments layer draws the scripted model independently of the base body. */
public final class SlotMobRenderer extends HumanoidMobRenderer<SlotMob,HumanoidModel<SlotMob>> {
    private static final ResourceLocation FALLBACK=ResourceLocation.withDefaultNamespace("textures/entity/zombie/zombie.png");
    public SlotMobRenderer(EntityRendererProvider.Context ctx) {
        super(ctx,new HumanoidModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE)),.4f);
    }
    @Override public ResourceLocation getTextureLocation(SlotMob entity) { return FALLBACK; }
    @Override protected RenderType getRenderType(SlotMob entity,boolean visible,boolean translucent,boolean glowing) {
        var row=entity.binding();
        if(row.contains("modelId") && ClientPlayerModels.attached(entity,row.getString("modelId"))) return null;
        return super.getRenderType(entity,visible,translucent,glowing);
    }
}
