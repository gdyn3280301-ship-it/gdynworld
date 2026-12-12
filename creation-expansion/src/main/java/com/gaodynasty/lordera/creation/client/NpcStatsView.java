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
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import dev.vfyjxf.taffy.style.AlignItems;
import dev.vfyjxf.taffy.style.FlexDirection;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class NpcStatsView extends View {
    private static final String ID = "lordera_creation:npc_editor";

    private GdynNpc npc;
    private final Label title = new Label(), status = new Label(), location = new Label();
    private final ScrollerView form = new ScrollerView();
    private final Map<String, TextField> fields = new LinkedHashMap<>();
    private final Map<String, Boolean> flags = new LinkedHashMap<>();
    private final Map<String, Button> switches = new LinkedHashMap<>();
    private final Button apply = button("apply", this::apply);
    private final Button refresh = button("refresh", this::refresh);
    private ViewData baseline, latest;
    private String pending;
    private long deadline;
    private boolean quickPending;

    NpcStatsView() {
        super("gui.lordera_creation.editor.stats");
        setCanRemove(false);
        layout(l -> l.paddingAll(8).gapAll(5).flexDirection(FlexDirection.COLUMN));
        title.layout(l -> l.flex(1));
        status.layout(l -> l.flex(1));
        form.layout(l -> l.flex(1));
        form.style(s -> s.background(new ColorRectTexture(0xFF18191D)));
        section("identity");
        field("name");
        toggle("name_visible");
        field("scale");
        for (String key : new String[]{"glowing","silent","no_gravity","no_ai","invulnerable"}) toggle(key);
        section("combat");
        for (String key : new String[]{"hp","max_hp","attack","armor","toughness","speed","follow_range","knockback_res"}) field(key);
        var quick = row();
        for (String key : new String[]{"heal_full","clear_target","claim_owner"}) {
            var action = button(key, () -> send(key));
            action.layout(l -> l.flex(1));
            quickButtons.add(action);
            quick.addChild(action);
        }
        form.addScrollViewChildren(quick, location);
        addChildren(row(title), form, row(status, refresh, apply));
        addEventListener(UIEvents.TICK, e -> tick());
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        status.setValue(text("waiting"));
        updateTitle(npc.getHealth(), npc.getMaxHealth());
        updateAccess();
        if (getViewContainer() != null) getViewContainer().selectView(this);
    }

    void showInspector(InspectorView inspector) {
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> {
            for (String key : fields.keySet()) {
                var label = new Label().setValue(text(key).copy().withStyle(ChatFormatting.GOLD));
                var value = new Label();
                value.addEventListener(UIEvents.TICK, e -> {
                    String current = baseline == null ? "" : value(baseline, key);
                    if (value.getValue() == null || !current.equals(value.getValue().getString())) value.setValue(Component.literal(current));
                });
                content.addChildren(label, value);
            }
        })));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }

    private static Button button(String key, Runnable action) {
        var b = new Button().setText(text(key)).setOnClick(e -> action.run());
        b.layout(l -> l.height(18).width(80));
        return b;
    }

    private static UIElement row(UIElement... items) {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(22).flexShrink(0)
                .paddingHorizontal(4).gapAll(5).alignItems(AlignItems.CENTER)).addChildren(items);
    }

    private void section(String key) {
        form.addScrollViewChild(row(new Label().setValue(text(key).copy().withStyle(ChatFormatting.GOLD)))
                .style(s -> s.background(new ColorRectTexture(0xFF373129))));
    }

    private void control(String key, UIElement widget) {
        var label = new Label().setValue(text(key));
        label.layout(l -> l.flex(1));
        widget.layout(l -> l.widthPercent(52).height(17));
        form.addScrollViewChild(row(label, widget));
    }

    private void field(String key) {
        var input = new TextField().setTextValidator(s -> s.codePointCount(0, s.length()) <= (key.equals("name") ? 64 : 24)
                && s.chars().noneMatch(Character::isISOControl));
        fields.put(key, input);
        control(key, input);
    }

    private void toggle(String key) {
        var b = button("off", () -> {
            if (editable()) setFlag(key, !flags.get(key));
        });
        switches.put(key, b);
        control(key, b);
    }

    private void setFlag(String key, boolean value) {
        flags.put(key, value);
        switches.get(key).setText(text(value ? "on" : "off").copy()
                .withStyle(value ? ChatFormatting.GOLD : ChatFormatting.GRAY));
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void updateAccess() {
        form.setDisplay(baseline != null);
        fields.values().forEach(f -> f.setActive(editable()));
        switches.values().forEach(b -> b.setActive(editable()));
        apply.setActive(editable());
        refresh.setActive(pending == null);
        quickButtons.forEach(b -> b.setActive(editable()));
    }

    private final java.util.List<Button> quickButtons = new java.util.ArrayList<>();

    private void tick() {
        if (npc == null) return;
        var mc = Minecraft.getInstance();
        if (npc.isRemoved() || !npc.isAlive() || mc.level != npc.level() || mc.player == null
                || mc.player.distanceToSqr(npc) > 64 * 64) {
            npc = null;
            baseline = latest = null;
            pending = null;
            title.setValue(Component.empty());
            status.setValue(Component.translatable("gui.lordera_creation.tree.target_gone"));
            updateAccess();
            return;
        }
        if (pending != null && Util.getMillis() > deadline) {
            pending = null;
            status.setValue(text("failed"));
            updateAccess();
        }
        var container = getViewContainer();
        if (pending == null && (container == null || !container.isViewSelected(this))) return;
        var data = ClientViews.get(ID, ViewTarget.of(npc));
        if (latest == data || !npc.getStringUUID().equals(data.text("npc"))) return;
        latest = data;
        if (data.flag("denied")) {
            baseline = null;
            pending = null;
            status.setValue(text("denied"));
            updateAccess();
            return;
        }
        updateTitle(data.number("hp"), data.number("effective_max"));
        location.setValue(text("location", data.text("owner_key"), Math.round(data.number("pos_x")),
                Math.round(data.number("pos_y")), Math.round(data.number("pos_z"))).copy().withStyle(ChatFormatting.GRAY));
        if (baseline == null || data.flag("readonly") != baseline.flag("readonly")) {
            load("ready");
        } else if (pending != null && pending.equals(data.text("saved"))) {
            if (quickPending) {
                mergeLiveValues();
                pending = null;
                status.setValue(text("saved"));
                updateAccess();
            } else load("saved");
        } else if (pending == null) mergeLiveValues();
    }

    private void updateTitle(double hp, double max) {
        var name = Minecraft.getInstance().font.plainSubstrByWidth(npc.getDisplayName().getString(), 120);
        title.setValue(text("title", name, number(Math.round(hp * 100) / 100.0),
                number(Math.round(max * 100) / 100.0)).copy().withStyle(ChatFormatting.GOLD));
    }

    // Keep local drafts while refreshing untouched stats (especially health during combat).
    private void mergeLiveValues() {
        fields.forEach((key, input) -> {
            String old = value(baseline, key), next = value(latest, key);
            if (!old.equals(next) && input.getValue().equals(old)) input.setValue(next, false);
        });
        switches.keySet().forEach(key -> {
            if (flags.get(key) == baseline.flag(key) && latest.flag(key) != baseline.flag(key))
                setFlag(key, latest.flag(key));
        });
        baseline = latest;
    }

    private static String number(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }

    private static String value(ViewData data, String key) {
        if (key.equals("name")) return data.text(key);
        return key.equals("hp") ? Float.toString((float) data.number(key)) : number(data.number(key));
    }

    private void load(String message) {
        baseline = latest;
        pending = null;
        fields.forEach((key, input) -> input.setValue(value(baseline, key), false));
        switches.keySet().forEach(key -> setFlag(key, baseline.flag(key)));
        status.setValue(text(baseline.flag("readonly") ? "readonly" : message));
        updateAccess();
    }

    private void refresh() {
        if (pending != null) return;
        if (latest != null && !latest.flag("denied")) load("ready");
        ClientViews.get(ID, ViewTarget.of(npc));
        ClientViews.act(ID, "");
    }

    private void apply() {
        if (!editable()) return;
        StringBuilder changes = new StringBuilder();
        for (var entry : fields.entrySet()) {
            String key = entry.getKey(), raw = entry.getValue().getValue();
            if (raw.equals(value(baseline, key))) continue;
            if (!key.equals("name")) {
                try {
                    double n = Double.parseDouble(raw);
                    if (!Double.isFinite(n)) throw new NumberFormatException();
                    raw = Double.toString(n);
                } catch (NumberFormatException bad) {
                    status.setValue(text("invalid", text(key)));
                    return;
                }
            }
            changes.append(key).append('=').append(raw).append('\n');
        }
        flags.forEach((key, enabled) -> {
            if (enabled != baseline.flag(key)) changes.append(key).append('=').append(enabled ? 1 : 0).append('\n');
        });
        if (changes.isEmpty()) status.setValue(text("unchanged"));
        else send(null, changes.toString());
    }

    private void send(String action) { send(action, ""); }

    private void send(String action, String fields) {
        if (!editable()) return;
        quickPending = action != null;
        pending = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        deadline = Util.getMillis() + 10000;
        status.setValue(text("waiting"));
        updateAccess();
        ClientViews.get(ID, ViewTarget.of(npc));
        String prefix = ":" + pending + ":";
        if (action != null) {
            ClientViews.act(ID, "quick_action" + prefix + npc.getStringUUID() + "/" + action);
            return;
        }
        ClientViews.act(ID, "begin_stats" + prefix + npc.getStringUUID() + "/");
        while (fields.length() > 96) {
            int end = Character.isHighSurrogate(fields.charAt(95)) ? 95 : 96;
            ClientViews.act(ID, "more_stats" + prefix + fields.substring(0, end));
            fields = fields.substring(end);
        }
        ClientViews.act(ID, "apply_stats" + prefix + fields);
    }
}
