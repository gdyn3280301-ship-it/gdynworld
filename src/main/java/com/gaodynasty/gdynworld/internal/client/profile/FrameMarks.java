package com.gaodynasty.gdynworld.internal.client.profile;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.profile.Sampler;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/** 告诉采样器每一帧到哪了。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
final class FrameMarks {
    /** 现在这份采样是「卡顿记录」开的。 */
    private static boolean mine;

    private FrameMarks() {}

    /** 「卡顿记录」：在世界里就一直留着最近 30 秒。别人（命令、AI）正在采就不抢，采完再接上。 */
    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        boolean want = GdynClientConfig.hitchLog() && Minecraft.getInstance().level != null;
        if (want && !Sampler.running()) {
            Sampler.start(30);
            mine = true;
        } else if (!want && mine) {
            mine = false;
            Sampler.stop();
        }
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Post event) {
        Sampler.drawn();
    }
}
