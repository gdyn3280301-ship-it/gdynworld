package com.gaodynasty.gdynworld.internal.client.uikit;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiLink;
import com.gaodynasty.gdynworld.api.ui.UiSession.Reason;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.gaodynasty.gdynworld.internal.uikit.net.SessionPackets;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** 客户端这边的界面会话：按界面 ID 找脚本登记的界面打开，界面和会话同开同关。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
public final class ClientSessions {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PER_TICK = 4;
    private static final Map<String, Function<UiLink, View>> VIEWS = new HashMap<>();
    private static final ScriptOwner.Tags<String> OWNERS = ScriptOwner.Tags.byKey();
    private static final Map<Integer, SessionLink> OPEN = new LinkedHashMap<>();

    private ClientSessions() {}

    public static void register(String view, Function<UiLink, View> make) { VIEWS.put(OWNERS.tag(view), make); }

    public static void purge(Predicate<Class<?>> stale) { OWNERS.purge(stale, VIEWS::remove); }

    public static void open(SessionPackets.Open p) {
        var make = VIEWS.get(p.view());
        if (make == null) {
            LOGGER.warn("No client view registered for UI session {}", p.view());
            tell(p.id(), Reason.NO_VIEW);
            return;
        }
        var link = new SessionLink(p, PacketDistributor::sendToServer,
                () -> Ui.toast(Component.translatable("ui.gdynworld.session.too_long"), Ui.ToastKind.WARN));
        View view;
        try {
            view = java.util.Objects.requireNonNull(make.apply(link), "view");
        } catch (RuntimeException | LinkageError e) {
            LOGGER.error("Could not build the view of UI session {}", p.view(), e);
            tell(p.id(), Reason.ERROR);
            return;
        }
        OPEN.put(link.id(), link);
        link.closer = view::internalClose;
        view.internalOnGone(() -> {
            OPEN.remove(link.id());
            if (link.end()) tell(link.id(), Reason.NORMAL);
        });
        Ui.open(view);
    }

    private static void tell(int id, Reason reason) {
        if (Minecraft.getInstance().getConnection() != null) PacketDistributor.sendToServer(new SessionPackets.Close(id, reason));
    }

    public static void delta(SessionPackets.Delta p) {
        var link = OPEN.get(p.id());
        if (link != null) link.delta(p);
    }

    public static void closed(SessionPackets.Close p) {
        var link = OPEN.remove(p.id());
        if (link == null || !link.end()) return;
        link.closer.run();
    }

    public static int count() { return OPEN.size(); }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        int left = PER_TICK;
        for (var link : List.copyOf(OPEN.values())) left = link.tick(left);
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        for (var link : List.copyOf(OPEN.values())) {
            link.end();
            link.closer.run();
        }
        OPEN.clear();
    }
}
