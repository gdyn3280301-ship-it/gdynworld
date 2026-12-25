package com.gaodynasty.lordera.creation.sound;

import com.gaodynasty.gdynworld.internal.client.control.ViewProjector;
import com.gaodynasty.gdynworld.internal.client.sound.Acoustics;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import com.gaodynasty.gdynworld.internal.client.sound.Samples;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

import java.util.Locale;

/** 声音调试画面：每个声音在哪、听起来在哪、闷成多少，左边是总数、总线和正在响的。{@code /lordera_creation sound debug} 开关。 */
@EventBusSubscriber(modid = "lordera_creation", value = Dist.CLIENT)
public final class SoundDebug {
    private static boolean on;

    private SoundDebug() {}

    public static boolean on() { return on; }

    public static void toggle() { on = !on; }

    @SubscribeEvent
    static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera_creation").then(net.minecraft.commands.Commands.literal("sound").executes(c -> {
            Minecraft.getInstance().tell(SoundEditor::open);
            return 1;
        }).then(net.minecraft.commands.Commands.literal("debug").executes(c -> {
            toggle();
            return 1;
        }))));
    }

    private static String t(String key, Object... args) { return I18n.get("gui.lordera_creation.sound." + key, args); }

    private static String f(double v) { return String.format(Locale.ROOT, "%.2f", v); }

    @SubscribeEvent
    static void draw(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!on || mc.level == null) return;
        GuiGraphics g = event.getGuiGraphics();
        int w = g.guiWidth(), h = g.guiHeight();
        for (var v : Acoustics.voices()) {
            if (v.flat()) continue;
            double[] at = ViewProjector.toScreen(v.at(), w, h);
            int c = v.around() ? 0xFFFFC040 : v.loss() > 0.9 ? 0xFFFF7060 : 0xFF70E090;
            if (at != null) {
                g.fill((int) at[0] - 2, (int) at[1] - 2, (int) at[0] + 2, (int) at[1] + 2, c);
                g.drawString(mc.font, v.id().substring(v.id().indexOf(':') + 1), (int) at[0] + 5, (int) at[1] - 8, c);
                g.drawString(mc.font, t("debug.voice", f(v.gain()), f(v.high()), f(v.loss())), (int) at[0] + 5, (int) at[1] + 2, 0xFFB0B0B0);
            }
            double[] heard = v.around() ? ViewProjector.toScreen(v.heard(), w, h) : null;
            if (heard != null) {
                g.renderOutline((int) heard[0] - 4, (int) heard[1] - 4, 8, 8, c);
                g.drawString(mc.font, t("debug.around"), (int) heard[0] + 6, (int) heard[1] - 4, c);
            }
        }
        int y = 24, x = 4, wide = 210;
        int[] n = Mixer.counts();
        float[] room = Acoustics.room();
        y = line(g, t("debug.count", n[0], n[1], n[2]), x, y, wide, 0xFFFFFFFF);
        y = line(g, t("debug.room", f(room[0]), f(room[1]), Math.round(Mixer.top())), x, y, wide, 0xFFC0C0C0);
        for (var b : Mixer.buses()) {
            if (b.voices == 0 && b.gain() > 0.99F && b.high() > 0.99F) continue;
            y = line(g, t("debug.bus", b.name, b.voices, f(b.gain()), f(b.high())), x, y, wide, b.gain() < 0.99F ? 0xFFFFC040 : 0xFFA0C0FF);
        }
        int left = 14;
        for (var e : Mixer.events()) {
            if (left-- == 0) break;
            y = line(g, (e.real() ? "● " : "○ ") + e.id.substring(e.id.indexOf(':') + 1) + "  " + Math.round(e.distance) + "m  " + f(e.audible), x, y, wide, e.real() ? 0xFFE0E0E0 : 0xFF808080);
        }
        for (var e : Samples.errors().entrySet()) y = line(g, e.getKey() + ": " + e.getValue(), x, y, 320, 0xFFFF7060);
    }

    private static int line(GuiGraphics g, String s, int x, int y, int w, int color) {
        g.fill(x - 2, y - 1, x + w, y + 9, 0x90000000);
        g.drawString(Minecraft.getInstance().font, s, x, y, color, false);
        return y + 10;
    }
}
