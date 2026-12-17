package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.lowdragmc.lowdraglib2.configurator.IConfigurable;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.view.InspectorView;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 创造附属 · NPC 装备与背包页签。
 * 点击进入该页签时自动请求打开 CNPC 风格一体化原生容器界面（{@link NpcInventoryScreen}），
 * 页签内仅保留极简重开按钮、一键复制快捷操作以及当前装备/背包/掉落摘要。
 */
final class NpcInventoryView extends View {
    private static final String ID = "lordera_creation:npc_inventory";
    private static final String[] SLOT_KEYS = {"head", "chest", "legs", "feet", "mainhand", "offhand"};

    private GdynNpc npc;
    private final Label title = new Label(), status = new Label(), bagLabel = new Label(), dropsLabel = new Label();
    private final ScrollerView summary = new ScrollerView();
    private final Map<String, Label> equipLabels = new LinkedHashMap<>();
    private final List<Button> actionButtons = new ArrayList<>();
    private final Button refresh = editorButton("refresh", this::refresh);

    private ViewData baseline, latest;
    private String pending;
    private long deadline;
    private boolean autoOpenRequested;

    NpcInventoryView() {
        super("gui.lordera_creation.editor.inventory");
        setCanRemove(false);
        layout(l -> l.paddingAll(8).gapAll(6).flexDirection(FlexDirection.COLUMN));
        title.layout(l -> l.flex(1));
        status.layout(l -> l.flex(1));
        summary.layout(l -> l.flex(1));
        summary.style(s -> s.background(new ColorRectTexture(0xFF18191D)));

        section("section.chest_ui");
        Button openUnifiedBtn = invButton("open_unified", this::openUnifiedInventory);
        openUnifiedBtn.layout(l -> l.flex(1).height(24));
        actionButtons.add(openUnifiedBtn);
        summary.addScrollViewChild(row(openUnifiedBtn));

        section("section.quick");
        UIElement quickRow = row();
        for (String action : new String[]{"copy_mainhand", "copy_armor", "copy_all", "clear_equip"}) {
            Button b = invButton(action, () -> sendQuick(action));
            b.layout(l -> l.flex(1));
            actionButtons.add(b);
            quickRow.addChild(b);
        }
        summary.addScrollViewChild(quickRow);

        section("section_equip");
        for (String key : SLOT_KEYS) {
            Label nameLbl = new Label().setValue(invText(key).copy().withStyle(ChatFormatting.GRAY));
            nameLbl.layout(l -> l.width(56));
            Label valLbl = new Label().setValue(Component.literal("-").withStyle(ChatFormatting.DARK_GRAY));
            valLbl.layout(l -> l.flex(1));
            equipLabels.put(key, valLbl);
            summary.addScrollViewChild(row(nameLbl, valLbl));
        }

        section("section.bag");
        bagLabel.layout(l -> l.paddingHorizontal(4));
        summary.addScrollViewChild(bagLabel);

        section("section.drops");
        dropsLabel.layout(l -> l.paddingHorizontal(4));
        summary.addScrollViewChild(dropsLabel);

        addChildren(row(title), summary, row(status, refresh));
        addEventListener(UIEvents.TICK, e -> tick());
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        autoOpenRequested = false;
        status.setValue(editorText("waiting"));
        title.setValue(editorText("title", target.getDisplayName(), Math.round(target.getHealth()), Math.round(target.getMaxHealth())));
        updateAccess();
    }

    void showInspector(InspectorView inspector) {
        autoOpenRequested = true;
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> {
            for (String key : SLOT_KEYS) {
                content.addChild(new Label().setValue(invText(key).copy().withStyle(ChatFormatting.GOLD)));
                Label val = new Label();
                val.addEventListener(UIEvents.TICK, e -> {
                    String cur = baseline == null ? "" : baseline.text(key);
                    if (cur.isEmpty()) cur = "-";
                    if (val.getValue() == null || !cur.equals(val.getValue().getString())) {
                        val.setValue(Component.literal(cur));
                    }
                });
                content.addChild(val);
            }
        })));
        tryAutoOpen();
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void updateAccess() {
        summary.setDisplay(baseline != null);
        actionButtons.forEach(b -> b.setActive(editable()));
        refresh.setActive(pending == null);
    }

    private void tick() {
        if (npc == null) return;
        if (!npc.isAlive()) {
            baseline = null;
            autoOpenRequested = false;
            status.setValue(Component.translatable("gui.lordera_creation.tree.target_gone").withStyle(ChatFormatting.RED));
            updateAccess();
            return;
        }
        ViewData data = ClientViews.get(ID, ViewTarget.of(npc));
        if (data == null || !npc.getUUID().toString().equals(data.text("npc"))) {
            if (pending != null && Util.getMillis() > deadline) {
                pending = null;
                status.setValue(editorText("failed").copy().withStyle(ChatFormatting.RED));
                updateAccess();
            }
            return;
        }
        if (data.flag("denied")) {
            baseline = null;
            autoOpenRequested = false;
            status.setValue(editorText("denied").copy().withStyle(ChatFormatting.RED));
            updateAccess();
            return;
        }
        latest = data;
        title.setValue(editorText("title", npc.getDisplayName(), Math.round(data.number("hp")), Math.round(data.number("effective_max"))));
        if (pending != null) {
            if (pending.equals(data.text("saved"))) {
                pending = null;
                loadFrom(data);
                status.setValue(editorText("saved").copy().withStyle(ChatFormatting.GREEN));
                updateAccess();
                return;
            }
            if (Util.getMillis() > deadline) {
                pending = null;
                status.setValue(editorText("failed").copy().withStyle(ChatFormatting.RED));
                updateAccess();
            }
            return;
        }
        if (baseline == null) {
            loadFrom(data);
            status.setValue(editorText(data.flag("readonly") ? "readonly" : "ready"));
            updateAccess();
        }
        tryAutoOpen();
    }

    private void tryAutoOpen() {
        if (!autoOpenRequested || npc == null || !npc.isAlive()) return;
        if (baseline == null) return;
        if (baseline.flag("readonly")) {
            autoOpenRequested = false;
            return;
        }
        var container = getViewContainer();
        if (container == null || !container.isViewSelected(this)) {
            autoOpenRequested = false;
            return;
        }
        if (Minecraft.getInstance().screen instanceof NpcInventoryScreen) {
            autoOpenRequested = false;
            return;
        }
        autoOpenRequested = false;
        openUnifiedInventory();
    }

    private void loadFrom(ViewData data) {
        baseline = data;
        for (String key : SLOT_KEYS) {
            String v = data.text(key);
            equipLabels.get(key).setValue(v.isEmpty()
                    ? Component.literal("-").withStyle(ChatFormatting.DARK_GRAY)
                    : Component.literal(v).withStyle(ChatFormatting.WHITE));
        }
        String bag = data.text("bag_summary");
        bagLabel.setValue(bag.isEmpty() ? invText("bag_empty").copy().withStyle(ChatFormatting.GRAY)
                : Component.literal(bag).withStyle(ChatFormatting.AQUA));
        String drops = data.text("drops_summary");
        dropsLabel.setValue(drops.isEmpty() ? invText("drops_empty").copy().withStyle(ChatFormatting.GRAY)
                : Component.literal(drops).withStyle(ChatFormatting.GOLD));
    }

    private void openUnifiedInventory() {
        if (!editable() || npc == null) return;
        ClientViews.act(ID, "quick_inv:" + token() + ":" + npc.getUUID() + "/open_inventory");
    }

    private void refresh() {
        if (latest != null) {
            loadFrom(latest);
            status.setValue(editorText(latest.flag("readonly") ? "readonly" : "ready"));
            updateAccess();
        }
    }

    private void sendQuick(String action) {
        if (!editable() || npc == null) return;
        String token = token();
        pending = token;
        deadline = Util.getMillis() + 3000;
        status.setValue(editorText("waiting"));
        updateAccess();
        ClientViews.act(ID, "quick_inv:" + token + ":" + npc.getUUID() + "/" + action);
    }

    private static String token() {
        return Long.toHexString(UUID.randomUUID().getMostSignificantBits() ^ Util.getNanos())
                .replaceAll("[^0-9a-f]", "0").concat("0000000000000000").substring(0, 16);
    }

    private void section(String key) {
        summary.addScrollViewChild(row(new Label().setValue(invText(key).copy().withStyle(ChatFormatting.GOLD)))
                .style(s -> s.background(new ColorRectTexture(0xFF373129))));
    }

    private static UIElement row(UIElement... items) {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(22).flexShrink(0)
                .paddingHorizontal(4).gapAll(5).alignItems(AlignItems.CENTER)).addChildren(items);
    }

    private static Button editorButton(String key, Runnable action) {
        Button b = new Button().setText(editorText(key)).setOnClick(e -> action.run());
        b.layout(l -> l.height(18).width(80));
        return b;
    }

    private static Button invButton(String key, Runnable action) {
        Button b = new Button().setText(invText(key)).setOnClick(e -> action.run());
        b.layout(l -> l.height(18));
        return b;
    }

    private static Component editorText(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }

    private static Component invText(String key) {
        return Component.translatable("gui.lordera_creation.inv." + key);
    }
}
