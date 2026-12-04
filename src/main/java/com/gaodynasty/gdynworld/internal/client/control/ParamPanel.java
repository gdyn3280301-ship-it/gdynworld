package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ui.UiDraw;
import com.gaodynasty.gdynworld.internal.client.ui.UiTheme;
import com.gaodynasty.gdynworld.internal.script.ScriptNet;
import com.gaodynasty.gdynworld.internal.script.ScriptParams;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 单位面板左边的脚本参数（像游戏引擎的属性面板）：滑动条、开关、选项、按钮。
 * 只画服务端发来的那几项（看着的单位才有），拖动时先改本地值，最多每 100ms 发一次，松手再发一次。
 */
final class ParamPanel {
    private static final int ROW = 12;
    private static final int SLIDER_ROW = 17;
    private static final int HEADER = 11;
    private static final long SEND_EVERY_MS = 100;
    /** 发出去以后等服务端确认的时间；过了还没变就用服务端的值。 */
    private static final long PENDING_MS = 1500;
    private static final UUID NONE = new UUID(0, 0);

    private record Row(int x0, int y0, int x1, int y1, ScriptParams.State state, int trackX, int trackW) {
        boolean contains(double mx, double my) {
            return mx >= x0 && mx < x1 && my >= y0 && my < y1;
        }
    }

    private record Pending(double value, long at) {}

    private final List<Row> rows = new ArrayList<>();
    private final Map<String, Pending> pending = new HashMap<>();
    private int npcId = -1;
    private UUID building = NONE;
    @Nullable
    private Row dragging;
    private double dragValue;
    private long lastSend;
    private boolean dirty;
    @Nullable
    private Component tooltip;
    private int tipX, tipY;

    /** 这一帧没画参数（选的不是单个单位）：清掉点击区域。 */
    void clear() {
        rows.clear();
        header = null;
        tooltip = null;
    }

    /**
     * 固定到左栏的字段（按参数键，记在本次运行的客户端里）。有固定的字段时左栏默认只显示它们，点标题切到「全部」集中编辑这个单位所有挂载实例的参数。
     */
    private static final java.util.Set<String> PINNED = new java.util.LinkedHashSet<>();
    private static boolean showAll;
    @Nullable
    private int[] header;

    private static String pinKey(ScriptParams.State s) {
        return s.key();
    }

    private static boolean filtering(List<ScriptParams.State> all) {
        return !showAll && all.stream().anyMatch(s -> PINNED.contains(pinKey(s)));
    }

    private static List<ScriptParams.State> shown(List<ScriptParams.State> all) {
        return filtering(all) ? all.stream().filter(s -> PINNED.contains(pinKey(s))).toList() : all;
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    /** 这些参数占多高（没有参数就是 0）。 */
    static int height(List<ScriptParams.State> states) {
        if (states.isEmpty()) {
            return 0;
        }
        int h = HEADER;
        for (ScriptParams.State s : states) {
            h += s.kind() == 0 ? SLIDER_ROW : ROW + (s.kind() == 3 ? 2 : 0);
        }
        return h;
    }

    static List<ScriptParams.State> forNpc(int id) {
        return shown(ScriptNet.clientNpcParams(id));
    }

    static List<ScriptParams.State> forBuilding(UUID id) {
        var b = ScriptNet.clientBuildings().get(id);
        return b != null ? shown(b.params()) : List.of();
    }

    /** 画参数，返回画到的底边。 */
    int draw(GuiGraphics g, Font font, List<ScriptParams.State> states, int npcId, @Nullable UUID building,
             int x, int y, int w, int mouseX, int mouseY, int clipTop, int clipBottom) {
        if (npcId != this.npcId || !java.util.Objects.equals(building != null ? building : NONE, this.building)) {
            pending.clear();
            dragging = null;
            this.npcId = npcId;
            this.building = building != null ? building : NONE;
        }
        rows.clear();
        tooltip = null;
        if (states.isEmpty()) {
            return y;
        }
        g.fill(x, y + 3, x + w, y + 4, UiTheme.WELL_DARK);
        g.fill(x, y + 4, x + w, y + 5, UiTheme.WELL_LIGHT);
        String title = Component.translatable("gui." + GdynWorld.MOD_ID + ".params").getString()
                + (!PINNED.isEmpty() ? " " + Component.translatable(showAll ? "gui." + GdynWorld.MOD_ID + ".params.all"
                        : "gui." + GdynWorld.MOD_ID + ".params.pinned").getString() : "");
        int tw = font.width(title) + 6;
        header = new int[] {x + 4, y, x + 4 + tw, y + 9};
        g.fill(x + 4, y, x + 4 + tw, y + 9, UiTheme.WELL);
        g.drawString(font, title, x + 7, y, UiTheme.TEXT_SUBTLE, false);
        y += HEADER;
        long now = Util.getMillis();
        for (ScriptParams.State s : states) {
            int h = s.kind() == 0 ? SLIDER_ROW : ROW + (s.kind() == 3 ? 2 : 0);
            boolean visible = y + h >= clipTop && y <= clipBottom;
            boolean enabled = s.state() == 0;
            double value = shownValue(s, now);
            Row row;
            if (s.kind() == 3) {
                row = new Row(x, y, x + w, y + ROW, s, 0, 0);
                if (visible) {
                    boolean hot = enabled && row.contains(mouseX, mouseY);
                    UiDraw.button(g, x, y, w, ROW, hot ? UiTheme.BUTTON_HOVER : UiTheme.BUTTON, false);
                    String label = font.plainSubstrByWidth(Component.translatable(s.label()).getString(), w - 6);
                    int tx = Math.round(UiDraw.faceCenter(x, w, false) - font.width(label) / 2.0F);
                    int ty = Math.round(UiDraw.faceCenter(y, ROW, false) - 3.5F);
                    g.drawString(font, label, tx, ty, enabled ? UiTheme.TEXT : UiTheme.TEXT_SUBTLE, false);
                    if (!enabled) {
                        g.fill(x, y, x + w, y + ROW, 0x80303030);
                    }
                }
            } else {
                String valueText = valueText(s, value);
                int valueW = font.width(valueText);
                String label = font.plainSubstrByWidth(Component.translatable(s.label()).getString(),
                        w - (s.kind() == 0 ? valueW : s.kind() == 1 ? 10 : valueW + 12) - 4);
                int labelColor = enabled ? UiTheme.TEXT : 0xFF6E6A78;
                if (s.kind() == 0) {
                    row = new Row(x, y, x + w, y + SLIDER_ROW, s, x + 2, w - 4);
                    if (visible) {
                        g.drawString(font, label, x, y, labelColor, false);
                        g.drawString(font, valueText, x + w - valueW, y, enabled ? UiTheme.ACCENT_HOVER : 0xFF6E6A78, false);
                        double range = s.max() - s.min();
                        float ratio = range <= 0 ? 0 : (float) Mth.clamp((value - s.min()) / range, 0, 1);
                        int ty = y + 11;
                        UiDraw.sunken(g, x, ty, w, 4, UiTheme.WELL_DARK, 1.0F);
                        int fill = Math.round((w - 2) * ratio);
                        if (fill > 0) {
                            g.fill(x + 1, ty + 1, x + 1 + fill, ty + 3, enabled ? UiTheme.ACCENT : 0xFF55525E);
                        }
                        int knobX = x + 1 + fill;
                        boolean hot = enabled && (dragging != null && dragging.state.key().equals(s.key()) || row.contains(mouseX, mouseY));
                        g.fill(knobX - 1, ty - 1, knobX + 2, ty + 5, enabled ? (hot ? UiTheme.TEXT_ON_ACCENT : UiTheme.TEXT) : 0xFF6E6A78);
                    }
                } else if (s.kind() == 1) {
                    row = new Row(x, y, x + w, y + ROW, s, 0, 0);
                    if (visible) {
                        g.drawString(font, label, x, y + 2, labelColor, false);
                        int bx = x + w - 9;
                        UiDraw.sunken(g, bx, y + 1, 9, 9, UiTheme.WELL_DARK, 1.0F);
                        if (value != 0) {
                            g.fill(bx + 2, y + 3, bx + 7, y + 8, enabled ? UiTheme.ACCENT_HOVER : 0xFF6E6A78);
                        } else if (enabled && row.contains(mouseX, mouseY)) {
                            g.fill(bx + 2, y + 3, bx + 7, y + 8, 0x40FFFFFF);
                        }
                    }
                } else {
                    row = new Row(x, y, x + w, y + ROW, s, 0, 0);
                    if (visible) {
                        g.drawString(font, label, x, y + 2, labelColor, false);
                        int bw = valueW + 10;
                        int bx = x + w - bw;
                        boolean hot = enabled && row.contains(mouseX, mouseY);
                        UiDraw.sunken(g, bx, y, bw, ROW - 1, hot ? UiTheme.BUTTON_HOVER : UiTheme.SLOT, 1.0F);
                        g.drawString(font, "‹", bx + 1, y + 2, UiTheme.TEXT_SUBTLE, false);
                        g.drawString(font, "›", bx + bw - 4, y + 2, UiTheme.TEXT_SUBTLE, false);
                        g.drawString(font, valueText, bx + 5, y + 2, enabled ? UiTheme.TEXT : 0xFF6E6A78, false);
                    }
                }
            }
            if (visible && row.contains(mouseX, mouseY) && mouseY >= clipTop && mouseY <= clipBottom) {
                if (!enabled && !s.reason().isEmpty()) {
                    tooltip = Component.translatable(s.reason());
                    tipX = mouseX;
                    tipY = mouseY;
                }
            }
            if (visible && PINNED.contains(pinKey(s))) {
                g.fill(x - 2, y + 1, x - 1, y + h - 2, 0xFFFFD23F);   // 已固定：左边一道黄线
            }
            rows.add(row);
            y += h;
        }
        flush(false);
        return y;
    }

    /** 灰掉的控件的原因（在剪切区外画，不然会被切掉）。 */
    void drawTooltip(GuiGraphics g, Font font) {
        if (tooltip != null) {
            g.renderTooltip(font, tooltip, tipX, tipY);
        }
    }

    private double shownValue(ScriptParams.State s, long now) {
        if (dragging != null && dragging.state.key().equals(s.key())) {
            return dragValue;
        }
        Pending p = pending.get(s.key());
        if (p != null) {
            if (Math.abs(p.value - s.value()) < 1.0E-9 || now - p.at > PENDING_MS) {
                pending.remove(s.key()); // 服务端确认了（或者没改成）
            } else {
                return p.value;
            }
        }
        return s.value();
    }

    private static String valueText(ScriptParams.State s, double v) {
        if (s.kind() == 1) {
            return "";
        }
        if (s.kind() == 2) {
            return Component.translatableWithFallback(s.label() + "." + s.text(), s.text()).getString();
        }
        if (s.step() >= 1 && Math.abs(s.step() - Math.rint(s.step())) < 1.0E-9) {
            return Long.toString(Math.round(v));
        }
        int digits = Mth.clamp((int) Math.ceil(-Math.log10(s.step()) - 1.0E-9), 1, 4);
        return String.format(java.util.Locale.ROOT, "%." + digits + "f", v);
    }

    private static double snap(ScriptParams.State s, double v) {
        v = Mth.clamp(v, s.min(), s.max());
        v = s.min() + Math.round((v - s.min()) / s.step()) * s.step();
        return Math.min(s.max(), v);
    }

    // ---- 鼠标 ----

    boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && header != null && mx >= header[0] && mx < header[2] && my >= header[1] && my < header[3]) {
            showAll = !showAll;   // 标题：在「全部」和「已固定」之间切换
            click();
            return true;
        }
        for (Row r : rows) {
            if (!r.contains(mx, my)) {
                continue;
            }
            ScriptParams.State s = r.state;
            if (button == 2 || button == 1 && net.minecraft.client.gui.screens.Screen.hasControlDown()) {
                if (!PINNED.remove(pinKey(s))) {   // 中键（或 Ctrl+右键）：固定到左栏 / 取消固定
                    PINNED.add(pinKey(s));
                }
                click();
                return true;
            }
            if (s.state() != 0) {
                return true; // 灰的：吞掉点击，不选到别的
            }
            long now = Util.getMillis();
            switch (s.kind()) {
                case 0 -> {
                    if (button != 0) {
                        return true;
                    }
                    dragging = r;
                    dragValue = snap(s, valueAt(r, mx));
                    dirty = true;
                    flush(true);
                }
                case 1 -> {
                    if (button != 0) {
                        return true;
                    }
                    double v = shownValue(s, now) != 0 ? 0 : 1;
                    pending.put(s.key(), new Pending(v, now));
                    send(s.key(), v, false);
                }
                case 2 -> {
                    // 左键下一个，右键上一个；服务端按枚举个数取模。
                    double v = s.value() + (button == 1 ? -1 : 1);
                    send(s.key(), v, false);
                }
                default -> {
                    if (button != 0) {
                        return true;
                    }
                    send(s.key(), 0, true);
                }
            }
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            return true;
        }
        return false;
    }

    boolean mouseDragged(double mx, double my) {
        if (dragging == null) {
            return false;
        }
        double v = snap(dragging.state, valueAt(dragging, mx));
        if (v != dragValue) {
            dragValue = v;
            dirty = true;
        }
        flush(false);
        return true;
    }

    boolean mouseReleased() {
        if (dragging == null) {
            return false;
        }
        dirty = true;
        flush(true);
        pending.put(dragging.state.key(), new Pending(dragValue, Util.getMillis()));
        dragging = null;
        return true;
    }

    boolean isDragging() {
        return dragging != null;
    }

    private static double valueAt(Row r, double mx) {
        double ratio = r.trackW <= 0 ? 0 : Mth.clamp((mx - r.trackX) / r.trackW, 0, 1);
        return r.state.min() + ratio * (r.state.max() - r.state.min());
    }

    /** 拖动时的值最多每 100ms 发一次（{@code force}：现在就发）。 */
    private void flush(boolean force) {
        if (dragging == null || !dirty) {
            return;
        }
        long now = Util.getMillis();
        if (force || now - lastSend >= SEND_EVERY_MS) {
            send(dragging.state.key(), dragValue, false);
            lastSend = now;
            dirty = false;
        }
    }

    private void send(String key, double value, boolean press) {
        PacketDistributor.sendToServer(new ScriptNet.ParamPayload(npcId, building, key, value, press));
    }
}
