package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.render.InlineView;
import com.gaodynasty.gdynworld.api.render.InlineText;

import com.gaodynasty.gdynworld.internal.script.ClientScriptLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@EventBusSubscriber(modid="lordera_creation", value=Dist.CLIENT)
public final class InlineCheck {
    private static boolean started;
    private static int tooltips;

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    @SubscribeEvent
    static void tooltip(RenderTooltipEvent.Pre event) {
        if (started && event.getItemStack().is(Items.APPLE) && event.getItemStack().getCount()==12) tooltips++;
    }

    @SubscribeEvent
    static void start(ClientTickEvent.Post event) throws Exception {
        var mc = Minecraft.getInstance();
        if (!Boolean.getBoolean("lordera.inlineCheck") || started ||
                !(mc.screen instanceof TitleScreen) || mc.getOverlay()!=null) return;
        started = true;
        var loader = new ClientScriptLoader();
        var batch = loader.load(Map.of(),true,true);
        check(batch.errors()==0 && batch.scripts()!=null,"ECJ compilation");
        var scripts = batch.scripts().stream().map(ClientScriptLoader.Loaded::script)
                .filter(s -> s.getClass().getName().startsWith("creation.InlineMarkers$")).toList();
        check(scripts.size()==3,"Missing built-in scripts "+scripts);
        for (var script : scripts) {
            script.engineBindParts();
            script.engineInit();
        }
        String sample = "[item:wheat][item:minecraft:apple*12][icon:minecraft:textures/item/diamond.png]";
        var parts = InlineText.parse(sample);
        check(parts.size()==3 && parts.stream().allMatch(InlineText.Node.class::isInstance),"items and icon "+parts);
        check(parts==InlineText.parse(sample),"parse cache");
        try { parts.clear(); throw new AssertionError("Mutable parse result"); }
        catch (UnsupportedOperationException expected) {}
        for (String raw : List.of("[item:bad:none]","[item:missing]","[item:a*0]","[item:apple*-1]",
                "[item:apple*2147483648]","[item:BAD]","[icon:missing.png]","[other:x]","[item:apple")) {
            check(InlineText.parse(raw).equals(List.of(new InlineText.Text(raw))),raw);
        }
        check(InlineText.parse("[[item:wheat]] [[ ]]").equals(List.of(new InlineText.Text("[item:wheat] [ ]"))),"escapes");
        var a = new InlineText.Scope();
        var b = new InlineText.Scope();
        a.literal("@", "A");
        b.literal("@", "B");
        b.parser("{", "}", s -> { throw new IllegalArgumentException(); });
        check(InlineText.parse("@{x}").equals(List.of(new InlineText.Text("A{x}"))),"priority and exception");
        a.close();
        check(InlineText.parse("@").equals(List.of(new InlineText.Text("B"))),"next owner");
        var layout = InlineView.layout(sample, mc.font, 32, 16);
        check(layout.width()==32 && layout.height()==32 && layout.nodeAt(15,15)==layout.runs().getFirst().part()
                && layout.nodeAt(16,0)==layout.runs().get(1).part() && layout.nodeAt(16,16)==null,"wrap and boundaries");
        check(InlineView.layout(sample, mc.font, 32, 16)==layout,"layout cache");
        var mixed = InlineView.layout("A[item:wheat]\nB",mc.font,16,16);
        check(mixed.height()==48 && mixed.nodeAt(0,16)!=null,"mixed lines");
        mc.setScreen(new Screen(Component.empty()) {
            boolean done;
            @Override public void render(GuiGraphics gui, int mx, int my, float delta) {
                if (done) return;
                done=true;
                InlineView.draw(layout,gui,font,10,10,-1);
                InlineView.hover(layout,gui,font,10,10,11,27);
                InlineView.hover(layout,gui,font,10,10,27,11);
                check(tooltips==1,"native item tooltip count "+tooltips);
                var items = scripts.stream().filter(s -> s.getClass().getSimpleName().equals("ItemTags")).findFirst().orElseThrow();
                items.engineClose();
                check(InlineText.parse(sample).size()==2 && InlineText.parse(sample).getLast() instanceof InlineText.Node,
                        "Item unload removed icon rule");
                items.engineInit();
                check(InlineText.parse(sample).size()==3,"Reactivation");
                for (var script : scripts) script.engineClose();
                check(InlineText.parse(sample).equals(List.of(new InlineText.Text(sample))),"script cleanup");
                check(InlineView.layout(sample,font,32,16).nodeAt(0,0)==null,"stale hot zone");
                check(InlineText.parse("@").equals(List.of(new InlineText.Text("B"))),"unrelated owner lost");
                b.close();
                System.out.println("INLINE_SMOKE parse layout render tooltip unload passed");
                try { Files.writeString(Path.of("passed"),"ok"); }
                catch (java.io.IOException ex) { throw new AssertionError(ex); }
                mc.stop();
            }
        });
    }
}
