package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.render.InlineLayout;
import com.gaodynasty.gdynworld.api.render.InlineView;

import com.gaodynasty.lordera.creation.CreationExpansion;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
public final class InlinePreview extends Screen {
    private final Component content;
    private InlineLayout shown;
    private int shownX, shownY;

    private InlinePreview(Component content) {
        super(Component.translatable("gui.lordera_creation.inline.title"));
        this.content = content;
    }

    @SubscribeEvent
    static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID)
                .then(Commands.literal("richtext")
                        .executes(ctx -> open(Component.translatable("gui.lordera_creation.inline.sample")))
                        .then(Commands.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> open(Component.literal(StringArgumentType.getString(ctx, "text")))))));
    }

    private static int open(Component content) {
        var client = Minecraft.getInstance();
        client.tell(() -> client.setScreen(new InlinePreview(content)));
        return 1;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        super.render(gui, mouseX, mouseY, partialTick);
        int limit = Math.min(232, width - 40);
        var layout = InlineView.layout(content.getString(), font, limit, 16);
        int x = (width - limit) / 2, y = Math.max(30, (height - (int) layout.height()) / 2 + 8);
        gui.fill(x - 10, y - 25, x + limit + 10, y + (int) layout.height() + 9, 0xee151d29);
        gui.drawString(font, title, x, y - 16, 0xff89e3ca);
        InlineView.draw(layout, gui, x, y, 0xfff1f4f7, mouseX, mouseY);
        InlineView.hover(layout, gui, font, x, y, mouseX, mouseY);
        shown = layout;
        shownX = x;
        shownY = y;
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && shown != null && InlineView.click(shown, (float) mouseX - shownX, (float) mouseY - shownY, null)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
