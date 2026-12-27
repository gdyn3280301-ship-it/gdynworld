package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Subscription;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import java.util.function.Predicate;

/** A true result replaces the vanilla hand and stack for this draw only. False adds a pass. */
public final class ClientHands {
    private ClientHands() {}
    public static Subscription draw(InteractionHand hand, Predicate<RenderHandEvent> renderer) {
        return VanillaEvents.on(RenderHandEvent.class,event->{
            if(event.getHand()!=hand) return;
            var stack=event.getPoseStack();
            stack.pushPose();
            try { if(renderer.test(event)) event.setCanceled(true); }
            finally { stack.popPose(); }
        });
    }
}
