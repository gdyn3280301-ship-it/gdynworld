package com.gaodynasty.gdynworld.api.script.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 客户端脚本的界面入口：按稳定 ID 注册按钮、替换内核的界面。
 * <ul>
 *   <li>{@link #button}：控制模式工具栏右上方的一排按钮（显示条件、点了做什么）；同 ID 再注册就替换；</li>
 *   <li>{@link #replaceScreen}：内核打开某个界面（{@code settings} 设置、{@code script_editor} 脚本挂载编辑……）时改用脚本给的；
 *       创造附属用这个接 LDLib2 的界面。</li>
 * </ul>
 * 文字用 {@code Component}（语言键）。
 */
public final class ClientUi {
    /** 一个按钮。 */
    public record Button(Component label, BooleanSupplier visible, Runnable onClick) {}

    private static final Map<String, Button> BUTTONS = new LinkedHashMap<>();
    private static final Map<String, Function<Screen, Screen>> SCREENS = new LinkedHashMap<>();
    private static final int HEIGHT = 12;

    private ClientUi() {}

    public static void button(String id, Component label, BooleanSupplier visible, Runnable onClick) {
        BUTTONS.put(BUTTON_OWNERS.tag(id), new Button(label, visible, onClick));
    }

    public static void removeButton(String id) {
        BUTTONS.remove(id);
    }

    /** 替换内核的界面（{@code parent} 是打开它之前的界面）。 */
    public static void replaceScreen(String screenId, Function<Screen, Screen> factory) {
        SCREENS.put(SCREEN_OWNERS.tag(screenId), factory);
    }

    /** 引擎用：打开一个界面，有脚本替换就用脚本的。 */
    public static Screen screen(String screenId, @Nullable Screen parent, Supplier<Screen> fallback) {
        var f = SCREENS.get(screenId);
        if (f != null) {
            try {
                Screen s = f.apply(parent);
                if (s != null) {
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        return fallback.get();
    }

    // ---- 面板（界面视图的排版） ----

    /** 一个面板的排版：拿到视图数据（服务端规则脚本填的；纯客户端的面板是空的），往 {@link Layout} 里一行行放。 */
    @FunctionalInterface
    public interface Panel {
        void layout(com.gaodynasty.gdynworld.api.script.ViewData data, Layout out);
    }

    private record PanelDef(Panel panel, boolean needsData) {}

    private static final Map<String, PanelDef> PANELS = new LinkedHashMap<>();

    /**
     * 登记一个面板（同 ID 再登记就替换）。引擎在对应的位置（{@code lordera:npc_detail} I 详情、{@code lordera:unit_stats} 单位面板、
     * {@code lordera:manual} 说明书……）按 ID 画它；{@code needsData} 时显示期间按间隔向服务端要这个视图的数据。
     */
    public static void panel(String viewId, boolean needsData, Panel panel) {
        PANELS.put(PANEL_OWNERS.tag(viewId), new PanelDef(panel, needsData));
    }

    /** 引擎用：这个视图有没有面板。 */
    public static boolean hasPanel(String viewId) {
        return PANELS.containsKey(viewId);
    }

    /** 引擎用：排一次版（数据按需取）。没有面板返回 false。 */
    public static boolean layoutPanel(String viewId, com.gaodynasty.gdynworld.api.script.ViewTarget target, Layout out) {
        PanelDef def = PANELS.get(viewId);
        if (def == null) {
            return false;
        }
        var data = def.needsData() ? ClientViews.get(viewId, target) : com.gaodynasty.gdynworld.api.script.ViewData.EMPTY;
        try {
            def.panel().layout(data, out);
        } catch (Throwable t) {
            com.mojang.logging.LogUtils.getLogger().warn("Panel {} failed", viewId, t);
            PANELS.remove(viewId);   // 出错的面板关掉，免得每帧刷错
        }
        return true;
    }

    // ---- 底部工具栏 ----

    /** 工具栏按钮放哪边。 */
    public enum Side { LEFT, RIGHT }

    /**
     * 一个可以绑到按钮、快捷键上的界面动作（引擎登记：俯视、单位窗口、背包、建筑列表、区块视图、说明书……）。
     * {@code on} 是「现在开着没有」（按钮按下去的样子），{@code key} 是它的快捷键（悬停时写在名字后面）。
     */
    public record Action(Runnable run, BooleanSupplier on, @Nullable net.minecraft.client.KeyMapping key) {}

    /**
     * 工具栏上的一个按钮。图标是引擎内置的像素图标 ID（{@code lordera:units} 这种，见脚本说明）或者一个物品。
     * 绑动作的按钮用动作的开关状态和快捷键；自己写点击的按钮用自己的。
     */
    public record Tool(String id, Side side, int order, String icon, ItemStack item, Component label,
                       @Nullable String action, @Nullable Runnable onClick, @Nullable BooleanSupplier on) {}

    private static final Map<String, Action> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, Tool> TOOLS = new LinkedHashMap<>();
    private static int toolsVersion;

    /** 引擎用：登记一个界面动作（同 ID 再登记就替换；脚本重载不清）。 */
    public static void registerAction(String id, Runnable run, BooleanSupplier on, @Nullable net.minecraft.client.KeyMapping key) {
        ACTIONS.put(id, new Action(run, on, key));
    }

    @Nullable
    public static Action action(String id) {
        return ACTIONS.get(id);
    }

    /** 执行一个界面动作（没有这个动作就什么都不做）。 */
    public static void run(String actionId) {
        Action a = ACTIONS.get(actionId);
        if (a != null) {
            a.run().run();
        }
    }

    /** 工具栏上加一个绑到界面动作的按钮，图标用内置像素图标 ID。 */
    public static void toolbar(String id, Side side, int order, String icon, Component label, String actionId) {
        TOOLS.put(TOOL_OWNERS.tag(id), new Tool(id, side, order, icon, ItemStack.EMPTY, label, actionId, null, null));
        toolsVersion++;
    }

    /** 工具栏上加一个自己写点击的按钮，图标是一个物品。 */
    public static void toolbar(String id, Side side, int order, ItemStack icon, Component label, Runnable onClick, BooleanSupplier on) {
        TOOLS.put(TOOL_OWNERS.tag(id), new Tool(id, side, order, "", icon.copy(), label, null, onClick, on));
        toolsVersion++;
    }

    public static void removeTool(String id) {
        if (TOOLS.remove(id) != null) {
            toolsVersion++;
        }
    }

    // ---- 单位面板的命令格 ----

    /** 命令格按钮在什么时候显示：选中 NPC 时，还是选中建筑时。 */
    public enum For { UNITS, BUILDINGS }

    /**
     * 单位面板命令格里的一个按钮（排在技能按钮前面）。和技能按钮一样是格子里的一项，但不放技能：只执行一个界面动作或者自己的点击，
     * 比如移动、停止、打开详情。悬停写快捷键。
     */
    public record Command(String id, For when, int order, String icon, ItemStack item, Component label,
                          @Nullable String action, @Nullable Runnable onClick, @Nullable BooleanSupplier on) {}

    private static final Map<String, Command> COMMANDS = new LinkedHashMap<>();

    /** 命令格里加一个绑到界面动作的按钮，图标用内置像素图标 ID。 */
    public static void command(String id, For when, int order, String icon, Component label, String actionId) {
        COMMANDS.put(COMMAND_OWNERS.tag(id), new Command(id, when, order, icon, ItemStack.EMPTY, label, actionId, null, null));
        toolsVersion++;
    }

    /** 命令格里加一个自己写点击的按钮，图标是一个物品。 */
    public static void command(String id, For when, int order, ItemStack icon, Component label, Runnable onClick, BooleanSupplier on) {
        COMMANDS.put(COMMAND_OWNERS.tag(id), new Command(id, when, order, "", icon.copy(), label, null, onClick, on));
        toolsVersion++;
    }

    public static void removeCommand(String id) {
        if (COMMANDS.remove(id) != null) {
            toolsVersion++;
        }
    }

    /** 引擎用：某种选择下的命令格按钮（按顺序）。 */
    public static java.util.List<Command> commands(For when) {
        var list = new java.util.ArrayList<Command>();
        for (Command c : COMMANDS.values()) {
            if (c.when() == when) {
                list.add(c);
            }
        }
        list.sort(java.util.Comparator.comparingInt(Command::order));
        return list;
    }

    /** 引擎用：工具栏按钮（按边、顺序排好）。 */
    public static java.util.List<Tool> tools() {
        var list = new java.util.ArrayList<>(TOOLS.values());
        list.sort(java.util.Comparator.comparing(Tool::side).thenComparingInt(Tool::order));
        return list;
    }

    /** 引擎用：工具栏变了没有（变了就重建）。 */
    public static int toolsVersion() {
        return toolsVersion;
    }

    // ---- 技能按钮的动效 ----

    private record Pulse(int color, long start, int millis) {}

    private static final Map<String, Pulse> PULSES = new java.util.HashMap<>();

    /**
     * 让技能按钮闪一下（一圈往外扩、渐隐的边）：{@code skillKey} 是技能的稳定 ID（「脚本名.技能名」），
     * 比如冷却好了、条件刚满足、被动刚触发时调。
     */
    public static void pulse(String skillKey, int color, int millis) {
        PULSES.put(skillKey, new Pulse(color, net.minecraft.Util.getMillis(), Math.max(50, millis)));
    }

    /** 引擎用：在按钮 (x, y, size) 上画这个技能的动效。 */
    public static void drawPulse(GuiGraphics g, String skillKey, int x, int y, int size) {
        Pulse p = PULSES.get(skillKey);
        if (p == null) {
            return;
        }
        float t = (net.minecraft.Util.getMillis() - p.start) / (float) p.millis;
        if (t >= 1) {
            PULSES.remove(skillKey);
            return;
        }
        int grow = Math.round(t * 4);
        int alpha = Math.round((1 - t) * 255);
        int c = (alpha << 24) | (p.color & 0xFFFFFF);
        g.renderOutline(x - grow, y - grow, size + grow * 2, size + grow * 2, c);
        g.fill(x + 1, y + 1, x + size - 1, y + size - 1, (Math.round((1 - t) * 0x50) << 24) | (p.color & 0xFFFFFF));
    }

    /** 引擎用：重新加载客户端脚本前清空。 */
    public static void clear() {
        BUTTONS.clear();
        SCREENS.clear();
        PULSES.clear();
        TOOLS.clear();
        COMMANDS.clear();
        PANELS.clear();
        ClientViews.clear();
        BUTTON_OWNERS.clear();
        SCREEN_OWNERS.clear();
        PANEL_OWNERS.clear();
        TOOL_OWNERS.clear();
        COMMAND_OWNERS.clear();
        toolsVersion++;
    }

    /** 引擎用：热重载只换了几个脚本时，撤掉被换掉的脚本登记的。 */
    public static void purge(java.util.function.Predicate<Class<?>> stale) {
        BUTTON_OWNERS.purge(stale, BUTTONS::remove);
        SCREEN_OWNERS.purge(stale, SCREENS::remove);
        PANEL_OWNERS.purge(stale, PANELS::remove);
        TOOL_OWNERS.purge(stale, TOOLS::remove);
        COMMAND_OWNERS.purge(stale, COMMANDS::remove);
        toolsVersion++;
    }

    private static final com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags<String> BUTTON_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey(), SCREEN_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey(), PANEL_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey(),
            TOOL_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey(), COMMAND_OWNERS = com.gaodynasty.gdynworld.internal.client.script.ScriptOwner.Tags.byKey();

    // ---- 控制模式里的按钮条（引擎画、引擎转发点击） ----

    /** 画在 {@code (right, bottom)} 往左往上的一排。 */
    public static void draw(GuiGraphics g, Font font, int right, int bottom, int mouseX, int mouseY) {
        int x = right;
        for (Button b : BUTTONS.values()) {
            if (!b.visible().getAsBoolean()) {
                continue;
            }
            int w = font.width(b.label()) + 8;
            x -= w + 2;
            boolean hot = mouseX >= x && mouseX < x + w && mouseY >= bottom - HEIGHT && mouseY < bottom;
            g.fill(x, bottom - HEIGHT, x + w, bottom, hot ? 0xE0505A6E : 0xC0303644);
            g.drawString(font, b.label(), x + 4, bottom - HEIGHT + 2, 0xFFE6E6E6, false);
        }
    }

    /** 点中了某个按钮就执行并返回 true。 */
    public static boolean click(Font font, int right, int bottom, double mouseX, double mouseY) {
        int x = right;
        for (Button b : BUTTONS.values()) {
            if (!b.visible().getAsBoolean()) {
                continue;
            }
            int w = font.width(b.label()) + 8;
            x -= w + 2;
            if (mouseX >= x && mouseX < x + w && mouseY >= bottom - HEIGHT && mouseY < bottom) {
                try {
                    b.onClick().run();
                } catch (Throwable ignored) {
                }
                Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                return true;
            }
        }
        return false;
    }
}
