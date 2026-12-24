package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.DroppedFile;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.api.hub.Hub;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.minecraft.commands.Commands;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** {@link Hub} 的界面。看过的页在关掉之前都留着，来回切不会丢内容；只有眼前的页在走。 */
public final class HubView extends View {
    private static @Nullable HubView current;
    private static String last = "";

    private record Opened(Hub.Entry entry, View view) {}

    private final UiState<String> at = state("");
    private final UiState<Integer> rev = state(0);
    private final Map<String, Opened> opened = new HashMap<>();
    private int version = -1;

    private HubView() {}

    public static void show(@Nullable String page) {
        if (Minecraft.getInstance().player == null) return;
        if (page != null) last = page;
        if (current != null && Ui.isOpen()) current.go(last);
        else Ui.open(new HubView());
    }

    public static boolean showing(String page) { return current != null && Ui.isOpen() && current.at.peek().equals(page); }

    @Override
    protected void onMount() {
        current = this;
        version = Hub.version();
        go(last);
    }

    @Override
    protected void onUnmount() {
        if (current == this) current = null;
        opened.values().forEach(o -> o.view().internalUnmount());
        opened.clear();
    }

    private void go(String id) {
        var pages = Hub.entries().stream().filter(e -> e.page() != null).toList();
        var entry = pages.stream().filter(e -> e.id().equals(id)).findFirst().orElse(pages.isEmpty() ? null : pages.getFirst());
        if (entry == null) return;
        Opened old = opened.get(entry.id());
        if (old == null || old.entry() != entry) {
            if (old != null) old.view().internalUnmount();
            View view = entry.page().get();
            opened.put(entry.id(), new Opened(entry, view));
            view.internalMount(this::close);
        }
        last = entry.id();
        at.set(entry.id());
        rev.update(v -> v + 1);
    }

    private @Nullable View page() {
        Opened o = opened.get(at.peek());
        return o == null ? null : o.view();
    }

    @Override
    protected void onTick() {
        if (version != Hub.version()) {   // 脚本重载过：换掉的页重新开，撤掉的收走
            version = Hub.version();
            opened.entrySet().removeIf(e -> {
                if (Hub.get(e.getKey()) != null) return false;
                e.getValue().view().internalUnmount();
                return true;
            });
            go(at.peek());
        }
        View page = page();
        if (page != null) page.internalTick();
    }

    @Override
    protected void onFilesDrop(List<DroppedFile> files) {
        View page = page();
        if (page != null) page.internalFilesDrop(files);
    }

    @Override
    protected boolean onBack() {
        View page = page();
        return page != null && page.internalBack();
    }

    @Override
    protected void build(Build ui) {
        ui.window(tr("gui.lordera_creation.hub.title")).width(900).height(540).build(() ->
                ui.row().widthPercent(100).grow().gap(10).style(s -> s.alignItems(Style.Align.STRETCH)).build(() -> {
                    ui.scroll().width(132).gap(2).style(s -> s.shrink(0f)).build(() -> {
                        rev.get();
                        for (Hub.Entry e : Hub.entries()) {
                            var row = ui.row().key(e.id()).id("hub-" + e.id()).cls("tree-row").widthPercent(100).height(28).gap(7).center().padding(8, 2)
                                    .onClick(() -> { if (e.open() != null) e.open().run(); else go(e.id()); });
                            if (e.id().equals(at.get())) row.cls("selected");
                            row.build(() -> {
                                ui.icon(e.icon()).muted();
                                ui.text(e.title()).grow().ellipsis();
                                if (e.open() != null) ui.icon("window").muted();
                            });
                        }
                    });
                    ui.column().key("page:" + at.get() + ":" + version).grow().build(() -> {
                        rev.get();
                        View page = page();
                        if (page != null) page.internalBuild(ui);
                    });
                }));
    }

    @EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Keys {
        private static final KeyMapping OPEN = new KeyMapping("key.lordera_creation.hub", GLFW.GLFW_KEY_F7, "key.categories.lordera_creation");

        @SubscribeEvent
        static void keys(RegisterKeyMappingsEvent event) { event.register(OPEN); }
    }

    @EventBusSubscriber(modid = CreationExpansion.MOD_ID, value = Dist.CLIENT)
    static final class Events {
        @SubscribeEvent
        static void tick(ClientTickEvent.Post event) { while (Keys.OPEN.consumeClick()) Hub.open(); }

        @SubscribeEvent
        static void commands(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(Commands.literal(CreationExpansion.MOD_ID).then(Commands.literal("hub").executes(c -> {
                Minecraft.getInstance().tell(Hub::open);   // 聊天框关掉以后再开
                return 1;
            })));
        }
    }
}
