package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** NPC 数值与状态编辑页签（自有 UIKit 实现）。 */
final class NpcStatsView {
    private static final String ID = "lordera_creation:npc_editor";
    private static final String[] FLAG_KEYS = {"name_visible", "glowing", "silent", "no_gravity", "no_ai", "invulnerable"};
    private static final String[] COMBAT_KEYS = {"hp", "max_hp", "attack", "armor", "toughness", "speed", "follow_range", "knockback_res"};
    private static final String[] QUICK_KEYS = {"heal_full", "clear_target", "claim_owner"};

    private final Runnable onChanged;
    private GdynNpc npc;
    private ViewData baseline, latest;
    private String pending;
    private long deadline;
    private boolean quickPending;
    private Component titleText = Component.empty();
    private Component statusText = text("waiting");
    private Component locationText = Component.empty();

    private final Map<String, UiState<String>> fields = new LinkedHashMap<>();
    private final Map<String, UiState<Boolean>> flags = new LinkedHashMap<>();

    NpcStatsView(Runnable onChanged) {
        this.onChanged = onChanged;
        fields.put("name", new UiState<>(""));
        fields.put("scale", new UiState<>("1"));
        for (String k : COMBAT_KEYS) fields.put(k, new UiState<>(""));
        for (String k : FLAG_KEYS) flags.put(k, new UiState<>(false));
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        statusText = text("waiting");
        if (target != null) updateTitle(target.getHealth(), target.getMaxHealth());
        notifyChanged();
    }

    void tick(boolean selected) {
        if (npc == null) return;
        var mc = Minecraft.getInstance();
        if (npc.isRemoved() || !npc.isAlive() || mc.level != npc.level() || mc.player == null
                || mc.player.distanceToSqr(npc) > 64 * 64) {
            npc = null;
            baseline = latest = null;
            pending = null;
            titleText = Component.empty();
            statusText = Component.translatable("gui.lordera_creation.tree.target_gone");
            notifyChanged();
            return;
        }
        if (pending != null && Util.getMillis() > deadline) {
            pending = null;
            statusText = text("failed");
            notifyChanged();
        }
        if (pending == null && !selected) return;
        var data = ClientViews.get(ID, ViewTarget.of(npc));
        if (latest == data || !npc.getStringUUID().equals(data.text("npc"))) return;
        latest = data;
        if (data.flag("denied")) {
            baseline = null;
            pending = null;
            statusText = text("denied");
            notifyChanged();
            return;
        }
        updateTitle(data.number("hp"), data.number("effective_max"));
        locationText = text("location", data.text("owner_key"), Math.round(data.number("pos_x")),
                Math.round(data.number("pos_y")), Math.round(data.number("pos_z")));
        if (baseline == null || data.flag("readonly") != baseline.flag("readonly")) {
            load("ready");
        } else if (pending != null && pending.equals(data.text("saved"))) {
            if (quickPending) {
                mergeLiveValues();
                pending = null;
                statusText = text("saved");
                notifyChanged();
            } else {
                load("saved");
            }
        } else if (pending == null) {
            mergeLiveValues();
        }
    }

    void buildMain(Build ui) {
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            ui.text(titleText).fontSize(13);
            if (baseline != null) {
                boolean canEdit = editable();
                ui.scroll().widthPercent(100).grow().gap(4).padding(4).build(() -> {
                    ui.text(text("identity")).fontSize(12);
                    fieldRow(ui, "name", canEdit);
                    flagRow(ui, "name_visible", canEdit);
                    fieldRow(ui, "scale", canEdit);
                    for (int i = 1; i < FLAG_KEYS.length; i++) flagRow(ui, FLAG_KEYS[i], canEdit);

                    ui.divider();
                    ui.text(text("combat")).fontSize(12);
                    for (String k : COMBAT_KEYS) fieldRow(ui, k, canEdit);

                    ui.divider();
                    ui.row().widthPercent(100).gap(6).build(() -> {
                        for (String key : QUICK_KEYS) {
                            ui.button(text(key), () -> send(key)).grow().enabled(canEdit);
                        }
                    });
                    if (!locationText.getString().isEmpty()) {
                        ui.text(locationText).muted().fontSize(11);
                    }
                });
            } else {
                ui.spacer();
            }
            ui.row().widthPercent(100).gap(6).center().build(() -> {
                ui.text(statusText).muted().grow().ellipsis();
                ui.button(text("refresh"), this::refresh).enabled(pending == null);
                ui.button(text("apply"), this::apply).primary().enabled(editable());
            });
        });
    }

    void buildInspector(Build ui) {
        ui.scroll().widthPercent(100).grow().gap(4).padding(8).build(() -> {
            for (String key : fields.keySet()) {
                String cur = baseline == null ? "" : value(baseline, key);
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.text(text(key)).muted().width(76).ellipsis();
                    ui.text(cur).grow().ellipsis();
                });
            }
        });
    }

    private void fieldRow(Build ui, String key, boolean canEdit) {
        ui.row().key("f:" + key).widthPercent(100).gap(6).center().build(() -> {
            ui.text(text(key)).width(96).ellipsis();
            ui.textField(fields.get(key)).grow().enabled(canEdit);
        });
    }

    private void flagRow(Build ui, String key, boolean canEdit) {
        ui.row().key("b:" + key).widthPercent(100).gap(6).center().build(() -> {
            ui.text(text(key)).grow().ellipsis();
            ui.toggle(flags.get(key)).enabled(canEdit);
        });
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void updateTitle(double hp, double max) {
        String name = npc.getDisplayName().getString();
        titleText = text("title", name, number(Math.round(hp * 100) / 100.0),
                number(Math.round(max * 100) / 100.0));
    }

    private void mergeLiveValues() {
        fields.forEach((key, st) -> {
            String old = value(baseline, key), next = value(latest, key);
            if (!old.equals(next) && old.equals(st.peek())) st.set(next);
        });
        flags.forEach((key, st) -> {
            if (Boolean.TRUE.equals(st.peek()) == baseline.flag(key) && latest.flag(key) != baseline.flag(key)) {
                st.set(latest.flag(key));
            }
        });
        baseline = latest;
        notifyChanged();
    }

    private void load(String message) {
        baseline = latest;
        pending = null;
        fields.forEach((key, st) -> st.set(value(baseline, key)));
        flags.forEach((key, st) -> st.set(baseline.flag(key)));
        statusText = text(baseline.flag("readonly") ? "readonly" : message);
        notifyChanged();
    }

    private void refresh() {
        if (pending != null || npc == null) return;
        if (latest != null && !latest.flag("denied")) load("ready");
        ClientViews.get(ID, ViewTarget.of(npc));
        ClientViews.act(ID, "");
    }

    private void apply() {
        if (!editable()) return;
        StringBuilder changes = new StringBuilder();
        for (var entry : fields.entrySet()) {
            String key = entry.getKey();
            String raw = entry.getValue().peek() == null ? "" : entry.getValue().peek();
            if (raw.equals(value(baseline, key))) continue;
            if (!key.equals("name")) {
                try {
                    double n = Double.parseDouble(raw);
                    if (!Double.isFinite(n)) throw new NumberFormatException();
                    raw = Double.toString(n);
                } catch (NumberFormatException bad) {
                    statusText = text("invalid", text(key));
                    notifyChanged();
                    return;
                }
            }
            changes.append(key).append('=').append(raw).append('\n');
        }
        flags.forEach((key, st) -> {
            boolean enabled = Boolean.TRUE.equals(st.peek());
            if (enabled != baseline.flag(key)) changes.append(key).append('=').append(enabled ? 1 : 0).append('\n');
        });
        if (changes.isEmpty()) {
            statusText = text("unchanged");
            notifyChanged();
        } else {
            send(null, changes.toString());
        }
    }

    private void send(String action) { send(action, ""); }

    private void send(String action, String payload) {
        if (!editable()) return;
        quickPending = action != null;
        pending = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        deadline = Util.getMillis() + 10000;
        statusText = text("waiting");
        notifyChanged();
        ClientViews.get(ID, ViewTarget.of(npc));
        String prefix = ":" + pending + ":";
        if (action != null) {
            ClientViews.act(ID, "quick_action" + prefix + npc.getStringUUID() + "/" + action);
            return;
        }
        ClientViews.act(ID, "begin_stats" + prefix + npc.getStringUUID() + "/");
        String rem = payload;
        while (rem.length() > 96) {
            int end = Character.isHighSurrogate(rem.charAt(95)) ? 95 : 96;
            ClientViews.act(ID, "more_stats" + prefix + rem.substring(0, end));
            rem = rem.substring(end);
        }
        ClientViews.act(ID, "apply_stats" + prefix + rem);
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private static String number(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }

    private static String value(ViewData data, String key) {
        if (key.equals("name")) return data.text(key);
        return key.equals("hp") ? Float.toString((float) data.number(key)) : number(data.number(key));
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }
}
