package com.gaodynasty.gdynworld.internal.client.ui;

import com.gaodynasty.gdynworld.internal.npc.NpcRename;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** 命名牌改 NPC 名字的输入框（原版控件）。回车确认，Esc 取消；取消不消耗命名牌。 */
public final class NpcRenameScreen extends Screen {
    private final int npc;
    private final String initial;
    private final int hand;
    private EditBox box;

    private NpcRenameScreen(int npc, String initial, int hand) {
        super(Component.translatable("gui.gdynworld.rename.title"));
        this.npc = npc;
        this.initial = initial;
        this.hand = hand;
    }

    public static void open(int npc, String name, int hand) {
        Minecraft.getInstance().setScreen(new NpcRenameScreen(npc, name, hand));
    }

    @Override
    protected void init() {
        int x = width / 2 - 100;
        int y = height / 2 - 20;
        box = new EditBox(font, x, y, 200, 20, title);
        box.setMaxLength(NpcRename.MAX_LENGTH);
        box.setValue(initial);
        box.setResponder(v -> updateDone());
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(Component.translatable("gui.gdynworld.rename.done"), b -> confirm())
                .bounds(x, y + 28, 98, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.gdynworld.rename.cancel"), b -> onClose())
                .bounds(x + 102, y + 28, 98, 20).build());
        updateDone();
    }

    private Button done() {
        return (Button) children().get(1);
    }

    private void updateDone() {
        if (children().size() > 1) {
            done().active = !box.getValue().trim().isEmpty();
        }
    }

    private void confirm() {
        String name = box.getValue().trim();
        if (!name.isEmpty()) {
            PacketDistributor.sendToServer(new NpcRename.Submit(npc, name, hand));
        }
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            confirm();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, height / 2 - 40, 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
