package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import com.gaodynasty.gdynworld.internal.physics.SableBodies;
import com.gaodynasty.gdynworld.internal.physics.builtin.BuiltinBackend;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/** 按服务端设置选后端，开服时定下来，中途不换。选的没装就用内置的，并告诉管理员。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class Backends {
    private static final Backend BUILTIN = new BuiltinBackend(), SABLE = new SableBodies();
    private static Backend current = BUILTIN;
    private static String missing = "";

    private Backends() {}

    public static Backend of(ServerLevel level) {
        return current;
    }

    public static Backend current() {
        return current;
    }

    static void use(Backend backend) {
        current = backend;
    }

    public static void require(Backend backend, Bodies.Feature feature) {
        if (!backend.supports(feature)) throw new UnsupportedOperationException("Physics backend " + backend.id() + " does not support " + feature);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void starting(ServerAboutToStartEvent event) {
        String want = System.getProperty("lordera.physics", GdynServerConfig.physicsBackend());
        missing = "";
        current = BUILTIN;
        if (want.equals("sable") && SABLE.installed()) current = SABLE;
        else if (!want.equals("builtin")) {
            missing = want;
            LogUtils.getLogger().error("Physics backend '{}' is not available, using the built-in engine", want);
        }
        LogUtils.getLogger().info("Physics backend: {}", current.id());
    }

    @SubscribeEvent
    static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!missing.isEmpty() && event.getEntity() instanceof ServerPlayer p && p.hasPermissions(2))
            p.sendSystemMessage(Component.translatable("message.gdynworld.physics.missing", missing).withStyle(ChatFormatting.RED));
    }
}
