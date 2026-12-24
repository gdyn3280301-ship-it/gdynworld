package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.UUID;

/** NPC 装备与背包页签（自有 UIKit 实现）。 */
final class NpcInventoryView {
    private static final String ID = "lordera_creation:npc_inventory";
    private static final String[] SLOT_KEYS = {"head", "chest", "legs", "feet", "mainhand", "offhand"};
    private static final String[] QUICK_ACTIONS = {"copy_mainhand", "copy_armor", "copy_all", "clear_equip"};

    private final Runnable onChanged;
    private GdynNpc npc;
    private ViewData baseline, latest;
    private String pending;
    private long deadline;
    private boolean autoOpenRequested;
    private Component titleText = Component.empty();
    private Component statusText = editorText("waiting");

    NpcInventoryView(Runnable onChanged) {
        this.onChanged = onChanged;
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        autoOpenRequested = false;
        statusText = editorText("waiting");
        if (target != null) {
            titleText = editorText("title", target.getDisplayName(), Math.round(target.getHealth()), Math.round(target.getMaxHealth()));
        }
        notifyChanged();
    }

    void onSelected() {
        autoOpenRequested = true;
        tryAutoOpen(true);
    }

    void tick(boolean selected) {
        if (npc == null) return;
        if (!npc.isAlive()) {
            baseline = null;
            autoOpenRequested = false;
            statusText = Component.translatable("gui.lordera_creation.tree.target_gone");
            notifyChanged();
            return;
        }
        ViewData data = ClientViews.get(ID, ViewTarget.of(npc));
        if (data == null || !npc.getUUID().toString().equals(data.text("npc"))) {
            if (pending != null && Util.getMillis() > deadline) {
                pending = null;
                statusText = editorText("failed");
                notifyChanged();
            }
            return;
        }
        if (data.flag("denied")) {
            baseline = null;
            autoOpenRequested = false;
            statusText = editorText("denied");
            notifyChanged();
            return;
        }
        latest = data;
        titleText = editorText("title", npc.getDisplayName(), Math.round(data.number("hp")), Math.round(data.number("effective_max")));
        if (pending != null) {
            if (pending.equals(data.text("saved"))) {
                pending = null;
                baseline = data;
                statusText = editorText("saved");
                notifyChanged();
                return;
            }
            if (Util.getMillis() > deadline) {
                pending = null;
                statusText = editorText("failed");
                notifyChanged();
            }
            return;
        }
        if (baseline == null) {
            baseline = data;
            statusText = editorText(data.flag("readonly") ? "readonly" : "ready");
            notifyChanged();
        }
        tryAutoOpen(selected);
    }

    void buildMain(Build ui) {
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            ui.text(titleText).fontSize(13);
            if (baseline != null) {
                boolean canEdit = editable();
                ui.scroll().widthPercent(100).grow().gap(6).padding(4).build(() -> {
                    ui.text(invText("section.chest_ui")).fontSize(12);
                    ui.button(invText("open_unified"), this::openUnifiedInventory).primary().widthPercent(100).height(26).enabled(canEdit);

                    ui.divider();
                    ui.text(invText("section.quick")).fontSize(12);
                    ui.row().widthPercent(100).gap(6).build(() -> {
                        for (String action : QUICK_ACTIONS) {
                            ui.button(invText(action), () -> sendQuick(action)).grow().enabled(canEdit);
                        }
                    });

                    ui.divider();
                    ui.text(invText("section_equip")).fontSize(12);
                    for (String key : SLOT_KEYS) {
                        String v = baseline.text(key);
                        ui.row().key("eq:" + key).widthPercent(100).gap(6).center().build(() -> {
                            ui.text(invText(key)).muted().width(64);
                            ui.text(v.isEmpty() ? "-" : v).grow().ellipsis();
                        });
                    }

                    ui.divider();
                    ui.text(invText("section.bag")).fontSize(12);
                    String bag = baseline.text("bag_summary");
                    ui.text(bag.isEmpty() ? invText("bag_empty").getString() : bag).muted();

                    ui.text(invText("section.drops")).fontSize(12);
                    String drops = baseline.text("drops_summary");
                    ui.text(drops.isEmpty() ? invText("drops_empty").getString() : drops).muted();
                });
            } else {
                ui.spacer();
            }
            ui.row().widthPercent(100).gap(6).center().build(() -> {
                ui.text(statusText).muted().grow().ellipsis();
                ui.button(editorText("refresh"), this::refresh).enabled(pending == null);
            });
        });
    }

    void buildInspector(Build ui) {
        ui.scroll().widthPercent(100).grow().gap(4).padding(8).build(() -> {
            for (String key : SLOT_KEYS) {
                String cur = baseline == null || baseline.text(key).isEmpty() ? "-" : baseline.text(key);
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.text(invText(key)).muted().width(64);
                    ui.text(cur).grow().ellipsis();
                });
            }
        });
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void tryAutoOpen(boolean selected) {
        if (!autoOpenRequested || !selected || npc == null || !npc.isAlive() || baseline == null) return;
        if (baseline.flag("readonly") || Minecraft.getInstance().screen instanceof NpcInventoryScreen) {
            autoOpenRequested = false;
            return;
        }
        autoOpenRequested = false;
        openUnifiedInventory();
    }

    private void openUnifiedInventory() {
        if (!editable() || npc == null) return;
        ClientViews.act(ID, "quick_inv:" + token() + ":" + npc.getUUID() + "/open_inventory");
    }

    private void refresh() {
        if (latest != null) {
            baseline = latest;
            statusText = editorText(latest.flag("readonly") ? "readonly" : "ready");
            notifyChanged();
        }
    }

    private void sendQuick(String action) {
        if (!editable() || npc == null) return;
        String token = token();
        pending = token;
        deadline = Util.getMillis() + 3000;
        statusText = editorText("waiting");
        notifyChanged();
        ClientViews.act(ID, "quick_inv:" + token + ":" + npc.getUUID() + "/" + action);
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private static String token() {
        return Long.toHexString(UUID.randomUUID().getMostSignificantBits() ^ Util.getNanos())
                .replaceAll("[^0-9a-f]", "0").concat("0000000000000000").substring(0, 16);
    }

    private static Component editorText(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }

    private static Component invText(String key) {
        return Component.translatable("gui.lordera_creation.inv." + key);
    }
}
