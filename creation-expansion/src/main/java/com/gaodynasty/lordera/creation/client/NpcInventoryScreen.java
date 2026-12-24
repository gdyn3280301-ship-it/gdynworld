package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.lordera.creation.inventory.NpcInventoryMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * CNPC 风格一体化 NPC 装备 / 背包 / 死亡掉落原生容器界面。
 * 纯代码绘制暗色现代面板、槽位凹槽、分区标题以及左侧实时 3D NPC 预览。
 */
public final class NpcInventoryScreen extends AbstractContainerScreen<NpcInventoryMenu> {
    private static final String[] EQUIP_SLOT_KEYS = {
            "gui.lordera_creation.inv.head",
            "gui.lordera_creation.inv.chest",
            "gui.lordera_creation.inv.legs",
            "gui.lordera_creation.inv.feet",
            "gui.lordera_creation.inv.mainhand",
            "gui.lordera_creation.inv.offhand"
    };

    private static final int BG_PANEL = 0xF4181A20;
    private static final int BG_HEADER = 0xFF22252F;
    private static final int BG_CARD = 0xFF13151A;
    private static final int BORDER_OUTER = 0xFF3E4352;
    private static final int BORDER_INNER = 0xFF292D38;
    private static final int ACCENT_GOLD = 0xFFD9AA52;
    private static final int TEXT_TITLE = 0xFFF2F0EA;
    private static final int TEXT_SECTION = 0xFFE3B964;
    private static final int TEXT_MUTED = 0xFF83899A;
    private static final int TEXT_HINT = 0xFF474C5C;

    private static final int SLOT_BG = 0xFF1E212A;
    private static final int SLOT_TOP_SHADOW = 0xFF0D0E13;
    private static final int SLOT_BOTTOM_LIGHT = 0xFF363B4A;
    private static final int SLOT_LOCKED_BG = 0xFF131419;
    private static final int SLOT_LOCKED_BORDER = 0xFF22252F;

    public NpcInventoryScreen(NpcInventoryMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = NpcInventoryMenu.PANEL_WIDTH;
        this.imageHeight = NpcInventoryMenu.PANEL_HEIGHT;
    }

    @Override
    protected void init() {
        super.init();
        int closeX = leftPos + imageWidth - 18;
        int closeY = topPos + 3;
        addRenderableWidget(Button.builder(Component.translatable("gui.lordera_creation.editor.close"), b -> onClose())
                .bounds(closeX, closeY, 14, 14)
                .build());
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        super.render(gui, mouseX, mouseY, partialTick);
        renderTooltip(gui, mouseX, mouseY);
        renderEmptySlotTooltip(gui, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics gui, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int w = imageWidth;
        int h = imageHeight;

        // 外阴影与主面板背景
        gui.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0x66000000);
        gui.fill(x, y, x + w, y + h, BG_PANEL);
        drawOutline(gui, x, y, w, h, BORDER_OUTER);

        // 顶栏
        gui.fill(x + 1, y + 1, x + w - 1, y + 20, BG_HEADER);
        gui.fill(x + 1, y + 1, x + 3, y + 20, ACCENT_GOLD);
        gui.fill(x + 1, y + 20, x + w - 1, y + 21, BORDER_OUTER);

        // 左侧装备与预览卡片
        drawCard(gui, x + 7, y + 23, 118, 119);
        // 右上 NPC 背包卡片
        drawCard(gui, x + 129, y + 23, 113, 69);
        // 右下自定义死亡掉落卡片
        drawCard(gui, x + 129, y + 94, 113, 48);

        // 上下分隔线
        gui.fill(x + 8, y + 144, x + w - 8, y + 145, BORDER_INNER);

        // 底部玩家物品栏卡片
        drawCard(gui, x + 39, y + 146, 170, 89);

        // 实时 3D NPC 实体预览框
        int px = x + NpcInventoryMenu.PREVIEW_X;
        int py = y + NpcInventoryMenu.PREVIEW_Y;
        int pw = NpcInventoryMenu.PREVIEW_W;
        int ph = NpcInventoryMenu.PREVIEW_H;
        gui.fillGradient(px, py, px + pw, py + ph, 0xFF0E1016, 0xFF1B1F2B);
        drawOutline(gui, px, py, pw, ph, BORDER_OUTER);

        GdynNpc npc = menu.getNpc();
        if (npc != null && npc.isAlive()) {
            float maxDim = Math.max(npc.getBbHeight(), npc.getBbWidth() * 1.4f);
            int scale = Math.clamp(Math.round(28f * (1.8f / Math.max(0.5f, maxDim))), 10, 36);
            InventoryScreen.renderEntityInInventoryFollowsMouse(
                    gui,
                    px + 2, py + 2,
                    px + pw - 2, py + ph - 2,
                    scale, 0.0625f,
                    mouseX, mouseY,
                    npc
            );
            renderNpcStatusBar(gui, x + 11, y + 112, 110, npc);
        }

        // 所有槽位凹槽
        for (int i = 0; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            int sx = x + slot.x - 1;
            int sy = y + slot.y - 1;
            boolean isBackpack = i >= NpcInventoryMenu.BACKPACK_START && i < NpcInventoryMenu.BACKPACK_END;
            if (isBackpack && !menu.isBackpackSlotUnlocked(i)) {
                drawLockedSlot(gui, sx, sy);
            } else {
                drawSlotBox(gui, sx, sy);
                if (i < NpcInventoryMenu.EQUIP_END && !slot.hasItem()) {
                    drawEquipHint(gui, sx, sy, i);
                }
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics gui, int mouseX, int mouseY) {
        // 顶栏标题
        Component escHint = Component.translatable("gui.lordera_creation.inv.esc_hint");
        int escW = font.width(escHint);
        int maxTitleWidth = imageWidth - 22 - escW - 9 - 6;
        var clippedTitle = Language.getInstance().getVisualOrder(font.substrByWidth(title, maxTitleWidth));
        gui.drawString(font, clippedTitle, 9, 7, TEXT_TITLE, false);

        // 右上角 ESC 提示
        gui.drawString(font, escHint, imageWidth - 22 - escW, 7, TEXT_MUTED, false);

        // 分区标题
        gui.drawString(font, Component.translatable("gui.lordera_creation.inv.section_equip"), 11, 25, TEXT_SECTION, false);

        Component bpTitle = Component.translatable("gui.lordera_creation.inv.section_backpack");
        gui.drawString(font, bpTitle, 133, 25, TEXT_SECTION, false);

        String bpCount = countUsedBackpack() + "/" + menu.getActiveBackpackSlots();
        gui.drawString(font, bpCount, 240 - font.width(bpCount), 25, TEXT_MUTED, false);

        gui.drawString(font, Component.translatable("gui.lordera_creation.inv.section_drops"), 133, 95, TEXT_SECTION, false);
        gui.drawString(font, playerInventoryTitle, 44, 148, TEXT_SECTION, false);
    }

    private void renderNpcStatusBar(GuiGraphics gui, int x, int y, int width, GdynNpc npc) {
        float hp = Math.max(0f, npc.getHealth());
        float maxHp = Math.max(1f, npc.getMaxHealth());
        float ratio = Math.clamp(hp / maxHp, 0f, 1f);

        String hpText = "HP " + Math.round(hp) + "/" + Math.round(maxHp);
        gui.drawString(font, hpText, x, y, TEXT_TITLE, false);

        int barY = y + 11;
        int barH = 5;
        gui.fill(x, barY, x + width, barY + barH, 0xFF0E1015);
        int fillW = Math.round((width - 2) * ratio);
        if (fillW > 0) {
            int barColor = ratio > 0.5f ? 0xFF4CAF6A : (ratio > 0.25f ? 0xFFE0A83E : 0xFFD9534F);
            gui.fill(x + 1, barY + 1, x + 1 + fillW, barY + barH - 1, barColor);
        }
        drawOutline(gui, x, barY, width, barH, BORDER_INNER);
    }

    private void renderEmptySlotTooltip(GuiGraphics gui, int mouseX, int mouseY) {
        if (hoveredSlot == null || hoveredSlot.hasItem() || !menu.getCarried().isEmpty()) {
            return;
        }
        int idx = hoveredSlot.index;
        if (idx >= NpcInventoryMenu.EQUIP_START && idx < NpcInventoryMenu.EQUIP_END) {
            gui.renderTooltip(font, Component.translatable(EQUIP_SLOT_KEYS[idx]), mouseX, mouseY);
        } else if (idx >= NpcInventoryMenu.BACKPACK_START && idx < NpcInventoryMenu.BACKPACK_END
                && !menu.isBackpackSlotUnlocked(idx)) {
            gui.renderTooltip(font, Component.translatable("gui.lordera_creation.inv.slot_locked"), mouseX, mouseY);
        }
    }

    private int countUsedBackpack() {
        int used = 0;
        int end = NpcInventoryMenu.BACKPACK_START + menu.getActiveBackpackSlots();
        for (int i = NpcInventoryMenu.BACKPACK_START; i < end && i < menu.slots.size(); i++) {
            if (menu.slots.get(i).hasItem()) used++;
        }
        return used;
    }

    private void drawEquipHint(GuiGraphics gui, int sx, int sy, int equipIdx) {
        String label = Component.translatable(EQUIP_SLOT_KEYS[equipIdx]).getString();
        if (label.isEmpty()) return;
        String ch = label.substring(0, label.offsetByCodePoints(0, 1));
        int tw = font.width(ch);
        gui.drawString(font, ch, sx + (18 - tw) / 2, sy + 5, TEXT_HINT, false);
    }

    private static void drawCard(GuiGraphics gui, int x, int y, int w, int h) {
        gui.fill(x, y, x + w, y + h, BG_CARD);
        drawOutline(gui, x, y, w, h, BORDER_INNER);
    }

    private static void drawSlotBox(GuiGraphics gui, int x, int y) {
        gui.fill(x, y, x + 18, y + 18, SLOT_BG);
        gui.fill(x, y, x + 18, y + 1, SLOT_TOP_SHADOW);
        gui.fill(x, y, x + 1, y + 18, SLOT_TOP_SHADOW);
        gui.fill(x + 1, y + 17, x + 18, y + 18, SLOT_BOTTOM_LIGHT);
        gui.fill(x + 17, y + 1, x + 18, y + 18, SLOT_BOTTOM_LIGHT);
    }

    private void drawLockedSlot(GuiGraphics gui, int x, int y) {
        gui.fill(x, y, x + 18, y + 18, SLOT_LOCKED_BG);
        drawOutline(gui, x, y, 18, 18, SLOT_LOCKED_BORDER);
        int tw = font.width("×");
        gui.drawString(font, "×", x + (18 - tw) / 2, y + 5, 0xFF313542, false);
    }

    private static void drawOutline(GuiGraphics gui, int x, int y, int w, int h, int color) {
        gui.fill(x, y, x + w, y + 1, color);
        gui.fill(x, y + h - 1, x + w, y + h, color);
        gui.fill(x, y, x + 1, y + h, color);
        gui.fill(x + w - 1, y, x + w, y + h, color);
    }
}
