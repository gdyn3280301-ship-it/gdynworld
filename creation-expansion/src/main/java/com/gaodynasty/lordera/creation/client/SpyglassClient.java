package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.client.ClientView;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.CreationExpansion;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.jetbrains.annotations.Nullable;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class SpyglassClient {
    private static final ResourceLocation STATUS_LAYER =
            ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "npc_status");
    private static final int WIDTH = 126;
    private static final int HEIGHT = 58;
    private static final int PADDING = 6;
    private static final double INSPECT_RANGE = 64.0;

    private static GdynNpc observed;

    private SpyglassClient() {}

    @SubscribeEvent
    static void registerLayer(RegisterGuiLayersEvent event) {
        event.registerAbove(VanillaGuiLayers.CROSSHAIR, STATUS_LAYER, SpyglassClient::renderStatus);
    }

    @SubscribeEvent
    static void useSpyglass(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || mc.player == null || mc.screen != null || ClientView.controlling()
                || !mc.player.getItemInHand(event.getHand()).is(CreationExpansion.SPYGLASS.get())) {
            return;
        }
        event.setSwingHand(false);
        event.setCanceled(true);
        CreationWorkbench.open(lookedAt(mc.player));
    }

    @SubscribeEvent
    static void updateObservedNpc(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        observed = player != null && canInspect(mc, player) ? lookedAt(player) : null;
    }

    private static boolean canInspect(Minecraft mc, Player player) {
        if (mc.screen != null || mc.options.hideGui || ClientView.controlling()) {
            return false;
        }
        var glass = CreationExpansion.SPYGLASS.get();
        return player.getMainHandItem().is(glass)
                || player.getOffhandItem().is(glass)
                || player.getItemBySlot(EquipmentSlot.HEAD).is(glass);
    }

    @Nullable
    private static GdynNpc lookedAt(Player player) {
        var eye = player.getEyePosition();
        var offset = player.getViewVector(1.0F).scale(INSPECT_RANGE);
        var end = eye.add(offset);
        var block = player.level().clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (block.getType() != HitResult.Type.MISS) {
            end = block.getLocation();
            offset = end.subtract(eye);
        }
        var area = player.getBoundingBox().expandTowards(offset).inflate(1.0);
        var hit = ProjectileUtil.getEntityHitResult(player, eye, end, area,
                entity -> entity instanceof GdynNpc npc && npc.isAlive(), eye.distanceToSqr(end));
        return hit == null ? null : (GdynNpc) hit.getEntity();
    }

    private static void renderStatus(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        var npc = observed;
        if (mc.player == null || npc == null || npc.level() != mc.level || !npc.isAlive() || !canInspect(mc, mc.player)) {
            return;
        }
        int x = graphics.guiWidth() - WIDTH - 8;
        int y = (graphics.guiHeight() - HEIGHT) / 2;
        graphics.fill(x, y, x + WIDTH, y + HEIGHT, 0xE8212029);
        graphics.fill(x, y, x + 2, y + HEIGHT, 0xFF80BBEF);
        int contentWidth = WIDTH - PADDING * 2;
        var name = Language.getInstance().getVisualOrder(mc.font.substrByWidth(npc.getDisplayName(), contentWidth));
        graphics.drawString(mc.font, name,
                x + PADDING, y + PADDING, 0xFFF1EEF8, false);
        int row = y + 19;
        row += NpcStatDraw.rows(graphics, mc.font, npc, x + PADDING, row, contentWidth, 10, 3) * 10;
        Component backpack = Component.translatable("gui.lordera_creation.npc.backpack", npc.backpackUsed(), npc.backpackSize());
        graphics.drawString(mc.font, backpack, x + PADDING, row, 0xFFB8B4C6, false);
    }
}
