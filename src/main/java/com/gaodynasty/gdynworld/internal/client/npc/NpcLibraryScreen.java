package com.gaodynasty.gdynworld.internal.client.npc;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.client.uikit.window.FloatingPanel;
import com.gaodynasty.gdynworld.internal.npc.library.NpcLibrary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * NPC 复制库的窗口（OP）：左边分类，右边这个分类里的记录。
 * <ul>
 *   <li>点记录选中，拖到左边的分类上就移过去；下面的输入框加「改名」给记录或分类改名，「新分类」建分类。</li>
 *   <li>「记录选中」（控制模式）把选中的 NPC 记进当前分类；复制法杖右键 NPC 记进「未分类」。</li>
 *   <li>「放出」：控制模式里关掉窗口、再点地面放（按住 Shift 可以连着放，右键取消）；法杖打开的放在看着的地方。</li>
 * </ul>
 */
public class NpcLibraryScreen extends Screen {
    private static final int W = 330;
    private static final int H = 210;
    private static final int ROW = 13;
    private static final int PAD = 4;
    private static final int LEFT_W = 100;

    /** 服务端发来的列表（打开窗口时要一次，每次操作后服务端再发）。 */
    private static List<NpcLibrary.Category> categories = List.of();

    /** 控制模式里等着点地面放出的记录（null = 没在放）。 */
    public record Placing(String category, String name, int count) {}

    @Nullable
    public static Placing placing;

    @Nullable
    private final Screen parent;
    @Nullable
    private Runnable closer;
    /** 控制模式里选中的 NPC（法杖打开时没有）。 */
    private final Supplier<List<Integer>> selection;
    /** 控制模式：放出时交给控制界面（关窗口、等点地面）。null = 法杖界面，直接放在看着的地方。 */
    @Nullable
    private final Consumer<Placing> place;
    private FloatingPanel window;
    private EditBox input;
    private String category = NpcLibrary.UNSORTED;
    @Nullable
    private String selected;
    private int count = 1;
    private int scrollLeft, scrollRight;
    /** 拖着的记录（按下以后移动过一点才算拖）。 */
    @Nullable
    private String dragging;
    private double pressX, pressY;
    private boolean dragMoved;
    /** 上一帧的点击区域：x0, y0, x1, y1, 种类, 下标。 */
    private final List<int[]> hits = new ArrayList<>();

    private static final int K_CATEGORY = 0, K_RECORD = 1, K_RECORD_SEL = 2, K_SPAWN = 3, K_LESS = 4, K_MORE = 5, K_RENAME = 6,
            K_DELETE = 7, K_NEW_CAT = 8, K_DELETE_CAT = 9;

    public NpcLibraryScreen(@Nullable Screen parent, Supplier<List<Integer>> selection, @Nullable Consumer<Placing> place) {
        super(Component.translatable("npc_library." + GdynWorld.MOD_ID + ".title"));
        this.parent = parent;
        this.selection = selection;
        this.place = place;
    }

    /** 嵌在控制界面里时：关的时候回到控制界面。 */
    public void closeWith(Runnable onClose) {
        this.closer = onClose;
    }

    /** 收到服务端的列表。 */
    public static void receive(List<NpcLibrary.Category> list) {
        categories = List.copyOf(list);
    }

    static void send(NpcLibrary.Action action, String category, String name, String arg, List<Integer> npcs, @Nullable Vec3 pos, int count) {
        PacketDistributor.sendToServer(new NpcLibrary.Request(action, category, name, arg, npcs, pos, count));
    }

    /** 控制模式里点了地面：放出等着的记录。 */
    public static void placeAt(Vec3 pos) {
        if (placing != null) {
            send(NpcLibrary.Action.SPAWN, placing.category(), placing.name(), "", List.of(), pos, placing.count());
        }
    }

    @Override
    protected void init() {
        window = new FloatingPanel("npc_library", title, (width - W) / 2, (height - H) / 2 - FloatingPanel.TITLE_HEIGHT, W, H,
                false, false, true, true);
        window.setVisible(true);
        window.clampTo(width, height);
        input = new EditBox(font, 0, 0, 120, 12, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".name_hint"));
        input.setMaxLength(48);
        input.setBordered(true);
        addRenderableWidget(input);
        send(NpcLibrary.Action.LIST, "", "", "", List.of(), null, 0);
    }

    @Override
    public void onClose() {
        if (closer != null) {
            closer.run();
        } else {
            Minecraft.getInstance().setScreen(parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
    }

    @Nullable
    private NpcLibrary.Category current() {
        for (NpcLibrary.Category c : categories) {
            if (c.name().equals(category)) {
                return c;
            }
        }
        return categories.isEmpty() ? null : categories.get(0);
    }

    private Component categoryName(String c) {
        return c.equals(NpcLibrary.UNSORTED) ? Component.translatable("npc_library." + GdynWorld.MOD_ID + ".unsorted") : Component.literal(c);
    }

    private int chip(GuiGraphics g, Component label, int x, int y, boolean enabled, int mouseX, int mouseY, int kind) {
        int w = font.width(label) + 8;
        boolean hot = enabled && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + 12;
        UiDraw.button(g, x, y, w, 12, hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, false);
        g.drawString(font, label, x + 4, y + 2, enabled ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
        if (enabled) {
            hits.add(new int[] {x, y, x + w, y + 12, kind, 0});
        }
        return x + w + 2;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(g);
        window.render(g, font, mouseX, mouseY);
        if (!window.isVisible()) {
            onClose();
            return;
        }
        hits.clear();
        NpcLibrary.Category cur = current();
        if (cur != null) {
            category = cur.name();
        }
        int x = window.contentX() + PAD, y = window.contentY() + PAD;
        int w = window.contentWidth() - PAD * 2, h = window.contentHeight() - PAD * 2;
        int listBottom = y + h - 34;
        // 左边：分类
        UiDraw.sunken(g, x, y, LEFT_W, listBottom - y, UiTheme.WELL, 1.0F);
        g.enableScissor(x + 1, y + 1, x + LEFT_W - 1, listBottom - 1);
        int cy = y + 2 - scrollLeft;
        for (int i = 0; i < categories.size(); i++) {
            NpcLibrary.Category c = categories.get(i);
            boolean on = c.name().equals(category);
            boolean hot = mouseX >= x && mouseX < x + LEFT_W && mouseY >= cy && mouseY < cy + ROW;
            if (on || (dragging != null && dragMoved && hot)) {
                g.fill(x + 1, cy, x + LEFT_W - 1, cy + ROW, on ? UiTheme.SELECTION_FILL : 0x40FFFFFF);
            }
            String label = categoryName(c.name()).getString() + " (" + c.entries().size() + ")";
            g.drawString(font, font.plainSubstrByWidth(label, LEFT_W - 8), x + 4, cy + 3, on ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
            hits.add(new int[] {x, Math.max(cy, y), x + LEFT_W, Math.min(cy + ROW, listBottom), K_CATEGORY, i});
            cy += ROW;
        }
        g.disableScissor();
        // 右边：这个分类里的记录
        int rx = x + LEFT_W + 4, rw = w - LEFT_W - 4;
        UiDraw.sunken(g, rx, y, rw, listBottom - y, UiTheme.WELL, 1.0F);
        g.enableScissor(rx + 1, y + 1, rx + rw - 1, listBottom - 1);
        int ry = y + 2 - scrollRight;
        List<NpcLibrary.Entry> entries = cur != null ? cur.entries() : List.of();
        if (entries.isEmpty()) {
            g.drawString(font, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".empty"), rx + 5, ry + 3, UiTheme.TEXT_SUBTLE, false);
        }
        for (int i = 0; i < entries.size(); i++) {
            NpcLibrary.Entry e = entries.get(i);
            boolean on = e.name().equals(selected);
            if (on) {
                g.fill(rx + 1, ry, rx + rw - 1, ry + ROW + 4, UiTheme.SELECTION_FILL);
            }
            if (!e.icon().isEmpty()) {
                g.pose().pushPose();
                g.pose().translate(rx + 3, ry + 1, 0);
                g.pose().scale(0.95F, 0.95F, 1);
                g.renderItem(e.icon(), 0, 0);
                g.pose().popPose();
            }
            g.drawString(font, font.plainSubstrByWidth(e.name(), rw - 28), rx + 22, ry + 5, UiTheme.TEXT, false);
            hits.add(new int[] {rx, Math.max(ry, y), rx + rw, Math.min(ry + ROW + 4, listBottom), K_RECORD_SEL, i});
            ry += ROW + 4;
        }
        g.disableScissor();
        // 下面两行：操作
        int by = listBottom + 3;
        boolean has = selected != null && entries.stream().anyMatch(e -> e.name().equals(selected));
        int bx = x;
        if (place != null) {
            bx = chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".record_selected"), bx, by, !selection.get().isEmpty(), mouseX, mouseY, K_RECORD);
        }
        bx = chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".spawn", count), bx, by, has, mouseX, mouseY, K_SPAWN);
        bx = chip(g, Component.literal("-"), bx, by, count > 1, mouseX, mouseY, K_LESS);
        bx = chip(g, Component.literal("+"), bx, by, count < 64, mouseX, mouseY, K_MORE);
        chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".delete"), bx, by, has, mouseX, mouseY, K_DELETE);
        int by2 = by + 16;
        input.setX(x + 1);
        input.setY(by2);
        input.setWidth(110);
        int ex = x + 116;
        boolean typed = !input.getValue().isBlank();
        ex = chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".rename"), ex, by2, typed && has, mouseX, mouseY, K_RENAME);
        ex = chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".new_category"), ex, by2, typed, mouseX, mouseY, K_NEW_CAT);
        boolean custom = !category.equals(NpcLibrary.UNSORTED);
        chip(g, Component.translatable("npc_library." + GdynWorld.MOD_ID + ".delete_category"), ex, by2, custom && entries.isEmpty(), mouseX, mouseY, K_DELETE_CAT);
        super.render(g, mouseX, mouseY, partialTick);
        if (dragging != null && dragMoved) {
            g.drawString(font, dragging, mouseX + 8, mouseY + 4, UiTheme.ACCENT_HOVER, true);
        }
    }

    @Nullable
    private int[] hitAt(double mx, double my) {
        for (int[] hit : hits) {
            if (mx >= hit[0] && mx < hit[2] && my >= hit[1] && my < hit[3]) {
                return hit;
            }
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (window.mouseClicked(mx, my, button)) {
            return true;
        }
        if (input.mouseClicked(mx, my, button)) {
            setFocused(input);
            return true;
        }
        input.setFocused(false);
        if (button != 0) {
            return false;
        }
        int[] hit = hitAt(mx, my);
        if (hit == null) {
            return false;
        }
        NpcLibrary.Category cur = current();
        List<NpcLibrary.Entry> entries = cur != null ? cur.entries() : List.of();
        switch (hit[4]) {
            case K_CATEGORY -> {
                category = categories.get(hit[5]).name();
                selected = null;
                scrollRight = 0;
            }
            case K_RECORD_SEL -> {
                selected = entries.get(hit[5]).name();
                dragging = selected;
                dragMoved = false;
                pressX = mx;
                pressY = my;
                return true;
            }
            case K_RECORD -> send(NpcLibrary.Action.RECORD, category, "", "", selection.get(), null, 0);
            case K_SPAWN -> {
                if (place != null) {
                    placing = new Placing(category, selected, count);
                    place.accept(placing);   // 控制模式：关掉窗口，等点地面
                } else {
                    send(NpcLibrary.Action.SPAWN, category, selected, "", List.of(), null, count);
                }
            }
            case K_LESS -> count = Math.max(1, count - (hasShiftDown() ? 10 : 1));
            case K_MORE -> count = Math.min(64, count + (hasShiftDown() ? 10 : 1));
            case K_DELETE -> {
                send(NpcLibrary.Action.DELETE, category, selected, "", List.of(), null, 0);
                selected = null;
            }
            case K_RENAME -> {
                send(NpcLibrary.Action.RENAME, category, selected, input.getValue(), List.of(), null, 0);
                selected = input.getValue().strip();
                input.setValue("");
            }
            case K_NEW_CAT -> {
                send(NpcLibrary.Action.NEW_CATEGORY, "", "", input.getValue(), List.of(), null, 0);
                input.setValue("");
            }
            case K_DELETE_CAT -> {
                send(NpcLibrary.Action.DELETE_CATEGORY, category, "", "", List.of(), null, 0);
                category = NpcLibrary.UNSORTED;
            }
            default -> {
            }
        }
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (dragging != null) {
            if (Math.abs(mx - pressX) + Math.abs(my - pressY) > 4) {
                dragMoved = true;
            }
            return true;
        }
        return window.mouseDragged(mx, my) || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (dragging != null) {
            int[] hit = dragMoved ? hitAt(mx, my) : null;
            if (hit != null && hit[4] == K_CATEGORY) {
                String to = categories.get(hit[5]).name();
                if (!to.equals(category)) {
                    send(NpcLibrary.Action.MOVE, category, dragging, to, List.of(), null, 0);   // 拖到别的分类
                    selected = null;
                }
            }
            dragging = null;
            dragMoved = false;
            return true;
        }
        window.mouseReleased();
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int step = (int) Math.signum(sy) * ROW * 2;
        if (mx < window.contentX() + PAD + LEFT_W) {
            scrollLeft = Math.max(0, Math.min(Math.max(0, categories.size() * ROW - 60), scrollLeft - step));
        } else {
            NpcLibrary.Category cur = current();
            int n = cur != null ? cur.entries().size() : 0;
            scrollRight = Math.max(0, Math.min(Math.max(0, n * (ROW + 4) - 60), scrollRight - step));
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (input.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                input.setFocused(false);
                return true;
            }
            return input.keyPressed(key, scan, modifiers);
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return input.isFocused() ? input.charTyped(c, modifiers) : super.charTyped(c, modifiers);
    }
}
