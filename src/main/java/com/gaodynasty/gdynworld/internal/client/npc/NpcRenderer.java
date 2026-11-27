package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;

/**
 * Steve-looking NPC using the vanilla player model. Held items, head items and elytra come from
 * {@link HumanoidMobRenderer}; armor from the vanilla armor layer.
 */
public class NpcRenderer extends HumanoidMobRenderer<GdynNpc, NpcModel> {
    public NpcRenderer(EntityRendererProvider.Context context) {
        super(context, new NpcModel(context.bakeLayer(ModelLayers.PLAYER)), 0.5F);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
    }

    @Override
    public ResourceLocation getTextureLocation(GdynNpc entity) {
        return DefaultPlayerSkin.getDefaultTexture();
    }
}
