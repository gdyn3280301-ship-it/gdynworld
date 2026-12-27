package com.gaodynasty.gdynworld.internal.client.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.client.MenuScript;
import com.gaodynasty.gdynworld.internal.script.MenuScriptLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import java.util.*;

@EventBusSubscriber(modid=GdynWorld.MOD_ID,value=Dist.CLIENT)
public final class MenuScripts {
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private static List<MenuScript> active;
    private static boolean opening;

    private static void close(MenuScript script) {
        try { script.close(); }
        catch(Throwable ex) { LOG.error("Closing menu script",ex); }
        finally { script.engineCloseOwned(); }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    static void open(ScreenEvent.Opening event) {
        if(opening || Minecraft.getInstance().level!=null) return;
        opening=true;
        try {
            if(active==null && event.getNewScreen() instanceof TitleScreen) {
                active=new ArrayList<>();
                for(var script:MenuScriptLoader.load()) {
                    try {
                        script.init();
                        script.own(com.gaodynasty.gdynworld.api.script.client.ClientScreens.overlay(
                                net.minecraft.client.gui.screens.Screen.class,(screen,draw)->script.render(
                                screen,draw.getGuiGraphics(),draw.getMouseX(),draw.getMouseY(),draw.getPartialTick())));
                        active.add(script);
                    }
                    catch(Throwable ex) { close(script); LOG.error("Initializing menu script",ex); }
                }
            }
            if(active==null) return;
            for(var script:active) {
                var original=event.getNewScreen();
                if(original==null) break;
                try {
                    var replacement=script.opening(original);
                    if(replacement!=null && replacement!=original) event.setNewScreen(replacement);
                } catch(RuntimeException | LinkageError ex) { LOG.error("Scripted menu replacement failed",ex); }
            }
        } catch(Throwable ex) { LOG.error("Opening scripted menu",ex); }
        finally { opening=false; }
    }

    @SubscribeEvent static void tick(ClientTickEvent.Post event) {
        if(active==null || Minecraft.getInstance().level!=null) return;
        for(var it=active.iterator();it.hasNext();) {
            var script=it.next();
            try { script.tick(); }
            catch(Throwable ex) { it.remove(); close(script); LOG.error("Menu script stopped",ex); }
        }
    }

    @SubscribeEvent static void login(ClientPlayerNetworkEvent.LoggingIn event) { clear(); }
    @SubscribeEvent static void shutdown(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }
    private static void clear() {
        var old=active;
        active=null;
        if(old==null) return;
        for(var script:old) close(script);
        com.gaodynasty.gdynworld.internal.co.Signals.purge(c->old.stream().anyMatch(s->s.getClass().getClassLoader()==c.getClassLoader()));
    }
}
