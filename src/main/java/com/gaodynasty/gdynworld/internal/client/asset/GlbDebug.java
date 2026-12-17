package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import java.util.*;

/** Client-local inspection only. Never changes the synchronized model or secondary view budget. */
@EventBusSubscriber(modid=GdynWorld.MOD_ID,value=Dist.CLIENT)
final class GlbDebug {
    private static final String KEY="debug.gdynworld.glb.";
    private static UUID selected;
    private static int force=-1;
    private static final Map<String,Row> rows=new LinkedHashMap<>();

    static final class Row {
        int requested, actual;
        String path,clip;
        double phase,rate;
        boolean skin;
        long seen;
        int forced() { return force; }
    }
    static Row begin(LivingEntity entity,String id) {
        if(selected==null || entity==null || !selected.equals(entity.getUUID())) return null;
        Row row=rows.computeIfAbsent(id,k->new Row());
        row.seen=net.minecraft.Util.getMillis();
        row.actual=-1;
        row.path="loading";
        row.clip=null;
        row.skin=false;
        return row;
    }
    static void reset() { rows.clear(); selected=null; force=-1; }

    @SubscribeEvent
    static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("glbdebug")
            .then(Commands.literal("self").executes(c->select(Minecraft.getInstance().player)))
            .then(Commands.literal("target").executes(c->select(
                    Minecraft.getInstance().crosshairPickEntity instanceof LivingEntity e ? e : null)))
            .then(Commands.literal("off").executes(c->{reset(); return 1;}))
            .then(Commands.literal("lod")
                .then(Commands.literal("auto").executes(c->force(-1)))
                .then(Commands.argument("level",IntegerArgumentType.integer(0,2))
                    .executes(c->force(IntegerArgumentType.getInteger(c,"level"))))));
    }
    private static int select(LivingEntity entity) {
        if(entity==null) {
            Minecraft.getInstance().gui.getChat().addMessage(Component.translatable(KEY+"target"));
            return 0;
        }
        reset();
        selected=entity.getUUID();
        return 1;
    }
    private static int force(int tier) {
        if(selected==null && select(Minecraft.getInstance().player)==0) return 0;
        force=tier;
        return 1;
    }

    @SubscribeEvent
    static void hud(RenderGuiEvent.Post event) {
        if(selected==null) return;
        var mc=Minecraft.getInstance();
        if(mc.level==null) { reset(); return; }
        if(mc.options.hideGui) return;
        long now=net.minecraft.Util.getMillis();
        rows.values().removeIf(r->now-r.seen>500);
        var gui=event.getGuiGraphics();
        int y=8;
        gui.drawString(mc.font,Component.translatable(KEY+"title",selected.toString().substring(0,8),
                force<0?Component.translatable(KEY+"auto"):force),6,y,0x88ddff);
        if(rows.isEmpty()) gui.drawString(mc.font,Component.translatable(KEY+"empty"),6,y+11,0xffffff);
        for(var entry:rows.entrySet()) {
            var r=entry.getValue();
            if(y+24>=gui.guiHeight()) break;
            gui.drawString(mc.font,Component.translatable(KEY+"model",entry.getKey(),r.requested,
                    r.actual<0?"–":r.actual,Component.translatable(KEY+r.path)),6,y+=11,0xffffff);
            if(r.actual>=0 && !r.path.equals("texture"))
                gui.drawString(mc.font,Component.translatable(KEY+"clip",
                        Component.translatable(KEY+(r.skin?"skin":"rigid")),r.clip==null?"–":r.clip,
                        Math.round(r.phase*100)/100.0,Math.round(r.rate*100)/100.0),6,y+=11,0xdddddd);
        }
    }
}
