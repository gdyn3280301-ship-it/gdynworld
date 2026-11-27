package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.npc.NpcStatDraw;
import com.gaodynasty.gdynworld.internal.client.ui.CommandButton;
import com.gaodynasty.gdynworld.internal.client.ui.UiCursor;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiIcons;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.ui.UiToolbar;
import com.gaodynasty.gdynworld.internal.client.ui.UiWindow;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Unit window of control mode (LDLib2 style; move, resize, collapse, close).
 * <ul>
 *   <li>Left well: one NPC → portrait (click = open its detail view), name, level, current
 *       action, stat bars; several → portrait grid with health bars (click one = select just it).</li>
 *   <li>A full-height gap between the two wells that you drag left/right.</li>
 *   <li>Right well: command buttons, reflowed to its width.</li>
 * </ul>
 * Hovering a portrait outlines that NPC in the world.
 */
final class CommandPanel implements ControlWindow {
    private static final int DEFAULT_WIDTH = 268;
    private static final int DEFAULT_CONTENT_HEIGHT = 54;
    private static final int GAP_ABOVE_TOOLBAR = 2;
    private static final int WELL_INSET = 2;
    private static final int PADDING = 5;
    private static final int SPLITTER = 4;

    private static final int BUTTON = 20;
    private static final int BUTTON_GAP = 2;
    private static final int MIN_RIGHT = BUTTON + PADDING * 2;
    private static final int MIN_LEFT = 90;

    private static final int PORTRAIT = 36;
    private static final int TILE_W = 17;
    private static final int TILE_H = 19;

    /** Width of the command well, remembered for the session. */
    private static int rightWidth = 3 * BUTTON + 2 * BUTTON_GAP + PADDING * 2;

    private record Hit(int x0, int y0, int x1, int y1, int npcId, boolean portrait) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private final UiWindow window;
    private final List<CommandButton> commands;
    private final List<Hit> hits = new ArrayList<>();
    private final IntConsumer onOpenView;
    private boolean draggingSplitter;
    private double splitterGrab;
    private int splitterStart;

    CommandPanel(int screenWidth, int screenHeight, Runnable onMove, Runnable onStop, Runnable onDig, Runnable onDetail,
                 IntConsumer onOpenView, BooleanSupplier moveArmed, BooleanSupplier digArmed) {
        this.onOpenView = onOpenView;
        int totalHeight = UiWindow.TITLE_HEIGHT + DEFAULT_CONTENT_HEIGHT + UiWindow.BORDER;
        window = new UiWindow("units", Component.empty(),
                (screenWidth - DEFAULT_WIDTH) / 2, screenHeight - UiToolbar.HEIGHT - GAP_ABOVE_TOOLBAR - totalHeight,
                DEFAULT_WIDTH, DEFAULT_CONTENT_HEIGHT, true, true, true, true);
        window.clampTo(screenWidth, screenHeight);
        commands = List.of(
                new CommandButton(0, 0, BUTTON, UiIcons.MOVE,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.move"),
                        ControlModeKeys.MOVE::getTranslatedKeyMessage, onMove, moveArmed),
                new CommandButton(0, 0, BUTTON, UiIcons.STOP,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.stop"),
                        ControlModeKeys.STOP::getTranslatedKeyMessage, onStop, () -> false),
                new CommandButton(0, 0, BUTTON, UiIcons.DIG,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.dig"),
                        () -> shortKey(ControlModeKeys.DESTROY_MODIFIER), onDig, digArmed),
                new CommandButton(0, 0, BUTTON, UiIcons.DETAIL,
                        Component.translatable("gui." + GdynWorld.MOD_ID + ".command.detail"),
                        ControlModeKeys.NPC_DETAIL::getTranslatedKeyMessage, onDetail, () -> false));
    }

    @Override
    public UiWindow window() {
        return window;
    }

    /** Short hotkey label for modifier keys ("Ctrl", "Alt", "Shft"); other keys as bound. */
    private static Component shortKey(net.minecraft.client.KeyMapping mapping) {
        String s = switch (mapping.getKey().getValue()) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_CONTROL, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL -> "Ctrl";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_ALT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_ALT -> "Alt";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_SHIFT, org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT -> "Shft";
            default -> null;
        };
        return s != null ? Component.literal(s) : mapping.getTranslatedKeyMessage();
    }

    boolean isInteracting() {
        return window.isInteracting() || draggingSplitter;
    }

    /** NPC whose portrait is under the cursor, or -1. */
    int hoveredNpcId(double mx, double my) {
        if (!window.isOpen()) {
            return -1;
        }
        for (Hit hit : hits) {
            if (hit.contains(mx, my)) {
                return hit.npcId;
            }
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (!window.isOpen()) {
            return window.contains(mx, my);
        }
        for (CommandButton b : commands) {
            if (b.mouseClicked(mx, my, button)) {
                return true;
            }
        }
        if (button == 0 && onSplitter(mx, my)) {
            draggingSplitter = true;
            splitterGrab = mx;
            splitterStart = rightWidth;
            return true;
        }
        if (button == 0) {
            for (Hit hit : hits) {
                if (hit.contains(mx, my) && Minecraft.getInstance().level != null
                        && Minecraft.getInstance().level.getEntity(hit.npcId) instanceof GdynNpc npc) {
                    if (hit.portrait) {
                        onOpenView.accept(npc.getId()); // big portrait: open this unit's detail view
                    } else {
                        ControlSelection.selectOnly(npc);
                    }
                    Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    return true;
                }
            }
        }
        return window.contains(mx, my);
    }

    @Override
    public boolean mouseDragged(double mx, double my) {
        if (draggingSplitter) {
            rightWidth = clampRight(splitterStart - (int) Math.round(mx - splitterGrab));
            return true;
        }
        return window.mouseDragged(mx, my);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        for (CommandButton b : commands) {
            b.mouseReleased(mx, my, button);
        }
        boolean was = draggingSplitter;
        draggingSplitter = false;
        return window.mouseReleased() || was;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        hits.clear();
        List<GdynNpc> npcs = ControlSelection.npcs();
        window.setTitle(npcs.size() <= 1
                ? Component.translatable("gui." + GdynWorld.MOD_ID + ".window.unit")
                : Component.translatable("gui." + GdynWorld.MOD_ID + ".window.units", npcs.size()));
        window.render(g, font, mouseX, mouseY);
        if (!window.isOpen()) {
            return;
        }

        int cx = window.contentX(), cy = window.contentY();
        int cw = window.contentWidth(), ch = window.contentHeight();
        int sx = splitterX();
        int wellTop = cy + WELL_INSET, wellBottom = cy + ch - WELL_INSET;

        // Two sunken wells side by side; the gap between them is the splitter.
        int leftX = cx + WELL_INSET;
        UiDraw.sunken(g, leftX, wellTop, sx - leftX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        int rightX = sx + SPLITTER;
        UiDraw.sunken(g, rightX, wellTop, cx + cw - WELL_INSET - rightX, wellBottom - wellTop, UiTheme.WELL, 1.0F);
        boolean hot = draggingSplitter || onSplitter(mouseX, mouseY);
        if (hot) {
            g.fill(sx + 1, wellTop + 2, sx + SPLITTER - 1, wellBottom - 2, UiTheme.BEVEL_LIGHT);
            UiCursor.request(UiCursor.Shape.RESIZE_H);
        }

        g.enableScissor(leftX + 1, wellTop + 1, sx - 1, wellBottom - 1);
        int areaX = leftX + PADDING;
        int areaW = sx - PADDING - areaX;
        if (npcs.isEmpty()) {
            Component none = Component.translatable("gui." + GdynWorld.MOD_ID + ".window.no_selection");
            g.drawString(font, none, areaX, wellTop + (wellBottom - wellTop - font.lineHeight) / 2 + 1, UiTheme.TEXT_SUBTLE, false);
        } else if (npcs.size() == 1) {
            single(g, font, npcs.get(0), areaX, wellTop, areaW);
        } else {
            group(g, font, npcs, areaX, wellTop, areaW, wellBottom - wellTop, mouseX, mouseY);
        }
        g.disableScissor();

        // Command buttons, reflowed in the right well; the ones that don't fit are hidden.
        int bx0 = rightX + PADDING - 1;
        int cols = Math.max(1, (cx + cw - WELL_INSET - rightX - PADDING * 2 + BUTTON_GAP + 2) / (BUTTON + BUTTON_GAP));
        for (int i = 0; i < commands.size(); i++) {
            CommandButton b = commands.get(i);
            int by = wellTop + PADDING - 1 + (i / cols) * (BUTTON + BUTTON_GAP);
            b.setPosition(bx0 + (i % cols) * (BUTTON + BUTTON_GAP), by);
            b.visible = by + BUTTON <= wellBottom - 1;
            b.render(g, mouseX, mouseY, partialTick);
        }
    }

    private int splitterX() {
        return window.contentX() + window.contentWidth() - WELL_INSET - clampRight(rightWidth) - SPLITTER;
    }

    private int clampRight(int width) {
        int max = window.contentWidth() - WELL_INSET * 2 - MIN_LEFT - SPLITTER;
        return Mth.clamp(width, MIN_RIGHT, Math.max(MIN_RIGHT, max));
    }

    private boolean onSplitter(double mx, double my) {
        int sx = splitterX();
        return window.isOpen() && mx >= sx - 1 && mx < sx + SPLITTER + 1
                && my >= window.contentY() && my < window.contentY() + window.contentHeight();
    }

    private void single(GuiGraphics g, Font font, GdynNpc npc, int areaX, int wellTop, int areaW) {
        int top = wellTop + PADDING;
        UiDraw.sunken(g, areaX - 1, top - 1, PORTRAIT + 2, PORTRAIT + 2, 1.0F);
        PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), areaX, top, PORTRAIT);
        hits.add(new Hit(areaX, top, areaX + PORTRAIT, top + PORTRAIT, npc.getId(), true));

        int infoX = areaX + PORTRAIT + 7;
        int infoW = areaX + areaW - infoX;
        if (infoW < 30) {
            return;
        }
        Component level = Component.translatable("gui." + GdynWorld.MOD_ID + ".npc.level", npc.npcLevel());
        int levelW = font.width(level);
        String name = font.plainSubstrByWidth(npc.getDisplayName().getString(), infoW - levelW - 6);
        g.drawString(font, name, infoX, top, UiTheme.TEXT, false);
        g.drawString(font, level, infoX + infoW - levelW, top, UiTheme.TEXT_SUBTLE, false);

        int actionColor = npc.activity() == NpcActivity.IDLE ? UiTheme.TEXT_SUBTLE : UiTheme.ACCENT_HOVER;
        g.drawString(font, font.plainSubstrByWidth(actionLine(npc).getString(), infoW), infoX, top + 10, actionColor, false);

        int row = top + 19;
        NpcStatDraw.row(g, font, UiIcons.HEART, infoX, row, infoW, npc.getHealth(), npc.getMaxHealth(), NpcStatDraw.COLOR_HEALTH, 1.0F);
        NpcStatDraw.row(g, font, UiIcons.FOOD, infoX, row + 8, infoW, npc.hunger(), GdynNpc.MAX_HUNGER, NpcStatDraw.COLOR_HUNGER, 1.0F);
        NpcStatDraw.row(g, font, UiIcons.MORALE, infoX, row + 16, infoW, npc.morale(), GdynNpc.MAX_MORALE, NpcStatDraw.COLOR_MORALE, 1.0F);
    }

    /** "Idle", or "Moving · 12 blocks left". */
    private static Component actionLine(GdynNpc npc) {
        NpcActivity activity = npc.activity();
        BlockPos target = npc.taskTarget();
        if (activity == NpcActivity.MOVING && target != null) {
            double dx = target.getX() + 0.5 - npc.getX();
            double dz = target.getZ() + 0.5 - npc.getZ();
            int left = Mth.ceil(Math.sqrt(dx * dx + dz * dz));
            return Component.translatable("gui." + GdynWorld.MOD_ID + ".activity.moving_detail", left);
        }
        return Component.translatable(activity.translationKey());
    }

    private void group(GuiGraphics g, Font font, List<GdynNpc> npcs, int areaX, int wellTop, int areaW, int wellH,
                       int mouseX, int mouseY) {
        int cols = Math.max(1, areaW / TILE_W);
        int rows = Math.max(1, (wellH - PADDING) / (TILE_H + 2));
        int capacity = cols * rows;
        int top = wellTop + PADDING - 1;
        boolean overflow = npcs.size() > capacity;
        int drawn = overflow ? capacity - 1 : npcs.size();
        for (int i = 0; i < drawn; i++) {
            int tx = areaX + (i % cols) * TILE_W;
            int ty = top + (i / cols) * (TILE_H + 2);
            GdynNpc npc = npcs.get(i);
            Hit hit = new Hit(tx, ty, tx + TILE_W, ty + TILE_H, npc.getId(), false);
            hits.add(hit);
            if (hit.contains(mouseX, mouseY)) {
                g.fill(tx, ty - 1, tx + TILE_W - 1, ty + TILE_H, 0x30FFFFFF);
            }
            PlayerFaceRenderer.draw(g, DefaultPlayerSkin.getDefaultTexture(), tx + 1, ty, 14);
            NpcStatDraw.bar(g, tx + 1, ty + 16, 14, 2, NpcStatDraw.healthRatio(npc), NpcStatDraw.COLOR_HEALTH, 1.0F);
            if (npc.activity() != NpcActivity.IDLE) {
                g.fill(tx + 12, ty, tx + 15, ty + 3, UiTheme.ACCENT_HOVER); // busy mark
            }
        }
        if (overflow) {
            int tx = areaX + (drawn % cols) * TILE_W;
            int ty = top + (drawn / cols) * (TILE_H + 2);
            String more = "+" + (npcs.size() - drawn);
            g.drawString(font, more, tx + (TILE_W - font.width(more)) / 2, ty + 4, UiTheme.TEXT_SUBTLE, false);
        }
    }
}
