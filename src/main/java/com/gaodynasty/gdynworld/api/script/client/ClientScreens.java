package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.UiScreen;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import java.util.function.*;

/** Hooks are scoped with own(...). Return the original screen to decline a replacement. */
public final class ClientScreens {
    private ClientScreens() {}

    public static Screen view(View view) { return new UiScreen(view,null); }

    public static <S extends Screen> Subscription replace(Class<S> type,Function<S,Screen> factory) {
        return VanillaEvents.on(ScreenEvent.Opening.class,event->{
            var screen=event.getNewScreen();
            if (type.isInstance(screen)) {
                var next=factory.apply(type.cast(screen));
                if (next!=null && next!=screen) event.setNewScreen(next);
            }
        });
    }

    @FunctionalInterface public interface SlotOverlay {
        void draw(net.minecraft.client.gui.GuiGraphics graphics,net.minecraft.world.inventory.Slot slot,int x,int y);
    }

    /** Active vanilla slots in absolute GUI pixels. Keeps vanilla input, drag and stack handling. */
    public static Subscription slots(Predicate<net.minecraft.world.inventory.AbstractContainerMenu> filter,SlotOverlay draw) {
        return overlay(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class,(screen,e)->{
            net.minecraft.world.inventory.AbstractContainerMenu menu=screen.getMenu();
            if(!filter.test(menu)) return;
            for(var slot:menu.slots) if(slot.isActive())
                draw.draw(e.getGuiGraphics(),slot,screen.getGuiLeft()+slot.x,screen.getGuiTop()+slot.y);
        });
    }

    /** Fired on every init, including resize. Use event.addListener to add a widget. */
    public static <S extends Screen> Subscription init(Class<S> type,BiConsumer<S,ScreenEvent.Init.Post> body) {
        return VanillaEvents.on(ScreenEvent.Init.Post.class,e->{
            if(type.isInstance(e.getScreen())) body.accept(type.cast(e.getScreen()),e);
        });
    }

    /** Draw before the screen. Return true to replace the complete native render pass. */
    public static <S extends Screen> Subscription render(Class<S> type,BiPredicate<S,ScreenEvent.Render.Pre> body) {
        return VanillaEvents.on(ScreenEvent.Render.Pre.class,e->{
            if(!type.isInstance(e.getScreen())) return;
            var pose=e.getGuiGraphics().pose();
            pose.pushPose();
            try { if(body.test(type.cast(e.getScreen()),e)) e.setCanceled(true); }
            finally { pose.popPose(); }
        });
    }

    public static <S extends Screen> Subscription overlay(Class<S> type,BiConsumer<S,ScreenEvent.Render.Post> body) {
        return VanillaEvents.on(ScreenEvent.Render.Post.class,e->{
            if(type.isInstance(e.getScreen())) {
                var pose=e.getGuiGraphics().pose();
                pose.pushPose();
                try { body.accept(type.cast(e.getScreen()),e); }
                finally { pose.popPose(); }
            }
        });
    }
}
