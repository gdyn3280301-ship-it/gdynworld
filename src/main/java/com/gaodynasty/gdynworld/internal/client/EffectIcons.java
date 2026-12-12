package com.gaodynasty.gdynworld.internal.client;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.client.script.ScriptText;
import com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots;
import com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/**
 * 效果空位在客户端的样子：名字用脚本语言表，图标按绑定的脚本画（物品、内置或外置贴图，没有就画色块）。
 * 原版按注册名找图标贴图，空位没有自己的贴图，所以效果栏和背包里的图标都由这里接管。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class EffectIcons {
    private EffectIcons() {}

    @SubscribeEvent
    static void onSetup(FMLClientSetupEvent event) {
        SlotEffect.namer = ScriptText::scriptName;
    }

    @SubscribeEvent
    static void onExtensions(RegisterClientExtensionsEvent event) {
        IClientMobEffectExtensions ext = new IClientMobEffectExtensions() {
            @Override
            public boolean renderInventoryIcon(MobEffectInstance instance, EffectRenderingInventoryScreen<?> screen, GuiGraphics g, int x, int y, int blitOffset) {
                draw(g, instance, x + 6, y + 7, 1F);
                return true;
            }

            @Override
            public boolean renderGuiIcon(MobEffectInstance instance, Gui gui, GuiGraphics g, int x, int y, float z, float alpha) {
                draw(g, instance, x + 3, y + 3, alpha);
                return true;
            }
        };
        event.registerMobEffect(ext, EffectSlots.all().toArray(MobEffect[]::new));
    }

    /** 18×18 的图标。 */
    private static void draw(GuiGraphics g, MobEffectInstance instance, int x, int y, float alpha) {
        if (!(instance.getEffect().value() instanceof SlotEffect slot)) {
            return;
        }
        String icon = slot.icon();
        ResourceLocation rl = icon.isEmpty() ? null : ResourceLocation.tryParse(icon);
        if (rl != null && !rl.getPath().contains("/") && BuiltInRegistries.ITEM.containsKey(rl)) {
            g.renderItem(new ItemStack(BuiltInRegistries.ITEM.get(rl)), x + 1, y + 1);
            return;
        }
        ResourceLocation tex = rl == null ? null : ClientAssets.texture(icon);
        if (tex != null) {
            RenderSystem.enableBlend();
            g.setColor(1F, 1F, 1F, alpha);
            g.blit(tex, x, y, 0, 0, 18, 18, 18, 18);
            g.setColor(1F, 1F, 1F, 1F);
            return;
        }
        int a = Math.round(alpha * 255) << 24;
        int color = slot.getColor() & 0xFFFFFF;
        g.fill(x + 3, y + 3, x + 15, y + 15, a | 0x202020);
        g.fill(x + 4, y + 4, x + 14, y + 14, a | color);
    }

    /** 断开（连的是别人的服务器）：清掉绑定，下一个服务器会重发。 */
    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
    static final class Logout {
        @SubscribeEvent
        static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            if (net.minecraft.client.Minecraft.getInstance().getSingleplayerServer() == null) {
                EffectSlots.clientLoggedOut();
            }
        }
    }
}
