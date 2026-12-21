package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

import java.util.LinkedHashMap;

/** Client thread. Use the same layout for measurement, drawing and pointer hit testing. */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class InlineView {
    private InlineView() {}

    private record Key(String source, Font font, int limit, int height) {}
    private static final LinkedHashMap<Key, InlineLayout> LAYOUTS = new LinkedHashMap<>(32,.75f,true);

    @SubscribeEvent
    static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> InlineText.invalidate());
    }

    static void clear() { LAYOUTS.clear(); }

    public static InlineLayout layout(String source, Font font, int limit, int lineHeight) {
        var key = new Key(source, font, limit, Math.max(font.lineHeight, lineHeight));
        var layout = LAYOUTS.computeIfAbsent(key, k ->
                InlineLayout.measure(InlineText.parse(k.source), k.limit, k.height, font::width, node -> {
                    var renderer = InlineText.renderer(node);
                    if (renderer == null) return 0;
                    try { return renderer.width(node.value(), k.height); }
                    catch (RuntimeException invalid) { return 0; }
                }));
        if (LAYOUTS.size() > 128) LAYOUTS.pollFirstEntry();
        return layout;
    }

    public static void draw(InlineLayout layout, GuiGraphics gui, Font font, int x, int y, int color) {
        int height = layout.lineHeight();
        for (var run : layout.runs()) {
            int left = x + run.x(), top = y + run.y();
            if (run.part() instanceof InlineText.Node node) {
                var renderer = InlineText.renderer(node);
                if (renderer == null) continue;
                gui.pose().pushPose();
                try { renderer.draw(node.value(), gui, font, left, top, run.width(), height); }
                finally { gui.pose().popPose(); }
            } else {
                gui.drawString(font, run.part().source(), left, top + (height - font.lineHeight) / 2, color);
            }
        }
    }

    /** Call after other drawing so tooltip layers are on top. Coordinates are GUI pixels. */
    public static void hover(InlineLayout layout, GuiGraphics gui, Font font, int x, int y, int mouseX, int mouseY) {
        var node = layout.nodeAt(mouseX - x, mouseY - y);
        if (node == null) return;
        var renderer = InlineText.renderer(node);
        if (renderer != null) renderer.hover(node.value(), gui, font, mouseX, mouseY);
    }
}
