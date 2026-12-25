package com.gaodynasty.gdynworld.internal.client.notice;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Notices.Level;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 右上角的小窗和全部消息。每一类事一行，普通的几秒就收起来，出错的留久一点。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class NoticeBoard {
    public record Line(int id, String source, Level level, Component text, String time) {}

    private static final class Row {
        final String source;
        Level level = Level.INFO;
        Component text = Component.empty();
        float progress = -1, shown;
        long began, touched;

        Row(String source) { this.source = source; }
    }

    private static final int KEEP = 300, WIDTH = 178, ROWS = 5;
    /** 很快就做完的不闪一下。 */
    private static final long LATE = 300, FADE = 400, STUCK = 60_000;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private static final Map<String, Row> ROWS_BY_SOURCE = new LinkedHashMap<>();
    private static final ArrayDeque<Line> LINES = new ArrayDeque<>();
    private static int counter;
    /** 上次画在哪，点它就打开全部。 */
    private static int left, top, bottom;

    public static final KeyMapping KEY = new KeyMapping("key." + GdynWorld.MOD_ID + ".notices", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F9, "key.categories." + GdynWorld.MOD_ID);

    private NoticeBoard() {}

    private static long now() { return net.minecraft.Util.getMillis(); }

    public static void say(String source, Level level, Component text) {
        if (level == Level.BUSY) {
            busy(source, text, -1);
            return;
        }
        LINES.addFirst(new Line(++counter, source, level, text, LocalTime.now().format(TIME)));
        while (LINES.size() > KEEP) LINES.removeLast();
        Row r = ROWS_BY_SOURCE.computeIfAbsent(source, Row::new);
        long now = now();
        // 一连串里有出错的，小窗留着出错的那条
        if (r.level.ordinal() > level.ordinal() && now - r.touched < 1000 && r.level != Level.BUSY) return;
        r.level = level;
        r.text = text;
        r.progress = -1;
        r.began = r.touched = now;
    }

    public static void busy(String source, Component text, float progress) {
        Row r = ROWS_BY_SOURCE.computeIfAbsent(source, Row::new);
        long now = now();
        if (r.level != Level.BUSY) {
            r.level = Level.BUSY;
            r.began = now;
            r.shown = 0;
        }
        r.text = text;
        r.progress = progress;
        r.touched = now;
    }

    public static void done(String source) {
        Row r = ROWS_BY_SOURCE.get(source);
        if (r != null && r.level == Level.BUSY) ROWS_BY_SOURCE.remove(source);
    }

    public static List<Line> lines() { return List.copyOf(LINES); }
    public static int counter() { return counter; }

    static void clear() {
        LINES.clear();
        ROWS_BY_SOURCE.clear();
        counter++;
    }

    public static void open() {
        Minecraft.getInstance().tell(() -> Ui.open(new NoticesView()));   // 聊天框关掉以后再开
    }

    private static long lasts(Level level) {
        return switch (level) {
            case BUSY -> STUCK;
            case BAD -> 12_000;
            case WARN -> 8_000;
            default -> 4_000;
        };
    }

    static int color(Level level) {
        return switch (level) {
            case BUSY -> 0x7DB4FF;
            case GOOD -> 0x7FD89A;
            case WARN -> 0xF2C462;
            case BAD -> 0xFF7A70;
            default -> 0xB8BCC6;
        };
    }

    private static void draw(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        long now = now();
        ROWS_BY_SOURCE.values().removeIf(r -> now - r.touched > lasts(r.level));
        left = Integer.MAX_VALUE;
        if (ROWS_BY_SOURCE.isEmpty() || Ui.isOpen(NoticesView.class)) return;
        boolean all = mc.screen == null || mc.screen instanceof ChatScreen;   // 别的界面开着时只留还在做的，少挡一点
        List<Row> rows = new ArrayList<>();
        for (Row r : ROWS_BY_SOURCE.values()) if (rows.size() < ROWS && (all || r.level == Level.BUSY) && (r.level != Level.BUSY || now - r.began > LATE)) rows.add(r);
        if (rows.isEmpty()) return;
        Font font = mc.font;
        int x = g.guiWidth() - WIDTH - 4, y = 4;
        if (mc.screen == null && mc.player != null) {   // 药水图标在右上角，让开
            boolean good = false, harm = false;
            for (var e : mc.player.getActiveEffects()) if (e.showIcon()) { if (e.getEffect().value().isBeneficial()) good = true; else harm = true; }
            y += harm ? 52 : good ? 26 : 0;
        }
        left = x;
        top = y;
        g.pose().pushPose();
        g.pose().translate(0, 0, 500);
        for (Row r : rows) {
            boolean bar = r.level == Level.BUSY;
            int h = bar ? 27 : 23;
            float alpha = Math.clamp((lasts(r.level) - (now - r.touched)) / (float) FADE, 0.05F, 1F);
            int a = Math.round(255 * alpha) << 24, color = color(r.level);
            g.fill(x, y, x + WIDTH, y + h, Math.round(176 * alpha) << 24 | 0x14151A);
            g.fill(x, y, x + 2, y + h, a | color);
            Component source = Component.translatable(r.source);
            g.drawString(font, source, x + 7, y + 3, a | 0x9A9EAA, false);
            if (r.level == Level.BAD) {
                Component hint = Component.translatable("notice.gdynworld.more", KEY.getTranslatedKeyMessage());
                int w = font.width(hint);
                if (w + font.width(source) + 16 < WIDTH) g.drawString(font, hint, x + WIDTH - 5 - w, y + 3, a | 0x9A9EAA, false);
            }
            String text = ChatFormatting.stripFormatting(r.text.getString()).replace('\n', ' ');
            if (font.width(text) > WIDTH - 12) text = font.plainSubstrByWidth(text, WIDTH - 12 - font.width("…")) + "…";
            g.drawString(font, text, x + 7, y + 13, a | 0xECEDF1, false);
            if (bar) {
                int x0 = x + 7, x1 = x + WIDTH - 5, y0 = y + 24;
                g.fill(x0, y0, x1, y0 + 1, 0x40FFFFFF);
                if (r.progress >= 0) {
                    r.shown += (Math.clamp(r.progress, 0F, 1F) - r.shown) * 0.15F;
                    g.fill(x0, y0, x0 + Math.round((x1 - x0) * r.shown), y0 + 1, a | color);
                } else {
                    int w = (x1 - x0) / 4, at = Math.round((float) (Math.sin(now / 400.0) * 0.5 + 0.5) * (x1 - x0 - w));
                    g.fill(x0 + at, y0, x0 + at + w, y0 + 1, a | color);
                }
            }
            y += h + 2;
        }
        bottom = y;
        g.pose().popPose();
    }

    @SubscribeEvent
    static void hud(RenderGuiEvent.Post event) {
        if (Minecraft.getInstance().screen == null) draw(event.getGuiGraphics());
    }

    @SubscribeEvent
    static void menu(ScreenEvent.Render.Post event) {
        // 主菜单里只显示正在换资源，别的都是进了世界才有的事
        if (Minecraft.getInstance().level != null || com.gaodynasty.gdynworld.internal.client.reload.QuietReload.running()) draw(event.getGuiGraphics());
    }

    /** 开着聊天栏点小窗，打开全部。 */
    @SubscribeEvent
    static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof ChatScreen) || event.getButton() != 0) return;
        if (event.getMouseX() >= left && event.getMouseY() >= top && event.getMouseY() < bottom) {
            Minecraft.getInstance().setScreen(null);
            open();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        while (KEY.consumeClick()) open();
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Setup {
        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) { event.register(KEY); }
    }
}
