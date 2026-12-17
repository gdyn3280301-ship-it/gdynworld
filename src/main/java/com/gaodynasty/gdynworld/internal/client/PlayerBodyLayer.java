package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.api.script.client.ClientPlayerModels;
import com.gaodynasty.gdynworld.internal.client.asset.GlbNodes;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;

@net.neoforged.fml.common.EventBusSubscriber(modid = "gdynworld", value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class PlayerBodyLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final org.joml.Matrix4f base = new org.joml.Matrix4f();
    private static int capturing;

    @net.neoforged.bus.api.SubscribeEvent
    static void frame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        GlbNodes.end();
        com.gaodynasty.gdynworld.api.script.client.ClientBones.nextFrame();
    }

    @net.neoforged.bus.api.SubscribeEvent
    static void before(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre event) {
        GlbNodes.end();
        capturing = 0;
        if (com.gaodynasty.gdynworld.api.script.client.ClientBones.wanted(event.getEntity())) {
            base.set(event.getPoseStack().last().pose());
            capturing = event.getEntity().getId();
        }
    }

    @net.neoforged.bus.api.SubscribeEvent
    static void after(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post event) {
        GlbNodes.end();
    }

    PlayerBodyLayer(PlayerRenderer parent) { super(parent); }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                       float swing, float amount, float partialTick, float age, float yaw, float pitch) {
        if (capturing != 0 && capturing == player.getId()) {
            com.gaodynasty.gdynworld.api.script.client.ClientBones.capture(player, base, pose.last().pose(),
                    getParentModel(), player.getPosition(partialTick));
        }
        ClientPlayerModels.drawParts(player, getParentModel(), pose, buffers, light);
        ClientPlayerModels.render(player, getParentModel(), pose, buffers, light, partialTick);
    }
}
