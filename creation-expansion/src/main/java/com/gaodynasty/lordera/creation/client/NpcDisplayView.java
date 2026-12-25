package com.gaodynasty.lordera.creation.client;

import com.gaodynasty.gdynworld.api.script.ViewData;
import com.gaodynasty.gdynworld.api.script.ViewTarget;
import com.gaodynasty.gdynworld.api.script.client.ClientViews;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.DyeColor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** NPC 外观、阵营、移动模式、音效与 AI 设定页签（自有 UIKit 实现）。 */
final class NpcDisplayView {
    private static final String ID = "lordera_creation:npc_display";
    private static final List<String> MOVE_MODES = List.of("walk", "fly", "swim");
    private static final String[] SOUND_KEYS = {
            "sound_ambient", "sound_hurt", "sound_death",
            "sound_attack", "sound_step", "sound_interact"
    };
    private static final List<String> SOUND_CATS = List.of("all", "gdynworld", "entity", "block", "item");
    private static final List<String> FEATURED_MODELS = List.of(
            "minecraft:villager", "minecraft:iron_golem", "minecraft:pillager", "minecraft:vindicator",
            "minecraft:evoker", "minecraft:zombie", "minecraft:skeleton", "minecraft:wither_skeleton",
            "minecraft:blaze", "minecraft:breeze", "minecraft:enderman", "minecraft:warden",
            "minecraft:piglin_brute", "minecraft:snow_golem", "minecraft:witch", "minecraft:creeper"
    );
    private static final Set<String> FEATURED_SET = Set.copyOf(FEATURED_MODELS);

    private record ModelEntry(String id, String displayName) {}

    private final Runnable onChanged;
    private GdynNpc npc;
    private ViewData baseline, latest;
    private String pending;
    private long deadline;
    private Component titleText = Component.empty();
    private Component statusText = editorText("waiting");

    private final Map<String, UiState<String>> fields = new LinkedHashMap<>();
    private final UiState<String> selectedModel = new UiState<>("");
    private final UiState<String> selectedFaction = new UiState<>("follow");
    private final UiState<String> selectedMoveMode = new UiState<>("walk");
    private final Map<String, String> selectedSounds = new LinkedHashMap<>();

    // Sub-pages
    private final UiState<String> subpage = new UiState<>("main"); // main | model | sound
    private final UiState<String> modelSearch = new UiState<>("");
    private final UiState<String> customModel = new UiState<>("");
    private String activeSoundKey = null;
    private final UiState<String> soundCat = new UiState<>("all");
    private final UiState<String> soundSearch = new UiState<>("");
    private final UiState<String> customSound = new UiState<>("");
    private final UiState<Float> previewYaw = new UiState<>(25f);
    private final UiState<Float> previewPitch = new UiState<>(-10f);
    private final UiState<Float> previewZoom = new UiState<>(1.0f);

    NpcDisplayView(Runnable onChanged) {
        this.onChanged = onChanged;
        fields.put("width", new UiState<>("0.6"));
        fields.put("height", new UiState<>("1.8"));
        fields.put("ai_bio", new UiState<>(""));
        fields.put("ai_persona", new UiState<>(""));
        for (String k : SOUND_KEYS) selectedSounds.put(k, "");
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        subpage.set("main");
        statusText = editorText("waiting");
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
            subpage.set("main");
            titleText = Component.empty();
            statusText = Component.translatable("gui.lordera_creation.tree.target_gone");
            notifyChanged();
            return;
        }
        if (pending != null && Util.getMillis() > deadline) {
            pending = null;
            statusText = editorText("failed");
            notifyChanged();
        }
        if (pending == null && !selected) return;
        var data = ClientViews.get(ID, ViewTarget.of(npc));
        if (latest == data || !npc.getStringUUID().equals(data.text("npc"))) return;
        latest = data;
        if (data.flag("denied")) {
            baseline = null;
            pending = null;
            statusText = editorText("denied");
            notifyChanged();
            return;
        }
        updateTitle(data.number("hp"), data.number("effective_max"));
        if (baseline == null || data.flag("readonly") != baseline.flag("readonly")) {
            load("ready");
        } else if (pending != null && pending.equals(data.text("saved"))) {
            load("saved");
        } else if (pending == null) {
            mergeLiveValues();
        }
    }

    void buildMain(Build ui) {
        ui.column().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            ui.text(titleText).fontSize(13);
            String page = subpage.get();
            if ("model".equals(page)) {
                buildModelPicker(ui);
                return;
            }
            if ("sound".equals(page)) {
                buildSoundPicker(ui);
                return;
            }
            if (baseline != null) {
                boolean canEdit = editable();
                ui.scroll().widthPercent(100).grow().gap(6).padding(4).build(() -> {
                    ui.text(displayText("section.appearance")).fontSize(12);
                    ui.row().widthPercent(100).gap(6).center().build(() -> {
                        ui.text(displayText("model")).width(80);
                        ui.text(formatModelLabel(selectedModel.get())).grow().ellipsis();
                        ui.button(displayText("model.choose"), () -> {
                            customModel.set(selectedModel.peek());
                            subpage.set("model");
                        }).enabled(canEdit);
                    });
                    fieldRow(ui, "width", canEdit);
                    fieldRow(ui, "height", canEdit);

                    ui.divider();
                    ui.text(displayText("section.faction_move")).fontSize(12);
                    List<String> factionOpts = new ArrayList<>();
                    factionOpts.add("follow");
                    factionOpts.add("none");
                    for (DyeColor dc : DyeColor.values()) factionOpts.add(dc.getName());
                    ui.row().widthPercent(100).gap(6).center().build(() -> {
                        ui.text(displayText("faction")).width(80);
                        ui.dropdown(selectedFaction, factionOpts, f -> formatFaction(f).getString()).grow().enabled(canEdit);
                    });
                    ui.row().widthPercent(100).gap(6).center().build(() -> {
                        ui.text(displayText("move_mode")).width(80);
                        ui.segmented(selectedMoveMode, MOVE_MODES, m -> displayText("move." + m).getString()).grow().enabled(canEdit);
                    });

                    ui.divider();
                    ui.text(displayText("section.sounds")).fontSize(12);
                    for (String key : SOUND_KEYS) {
                        String cur = selectedSounds.getOrDefault(key, "");
                        ui.row().key("snd:" + key).widthPercent(100).gap(4).center().build(() -> {
                            ui.text(displayText(key)).width(80).ellipsis();
                            ui.text(cur.isBlank() ? displayText("sound.none").getString() : cur).muted().grow().ellipsis();
                            ui.iconButton("play", () -> playSound(cur)).enabled(!cur.isBlank());
                            ui.button(displayText("sound.choose"), () -> {
                                activeSoundKey = key;
                                customSound.set(cur);
                                subpage.set("sound");
                            }).enabled(canEdit);
                        });
                    }

                    ui.divider();
                    ui.text(displayText("section.ai_profile")).fontSize(12);
                    fieldRow(ui, "ai_bio", canEdit);
                    fieldRow(ui, "ai_persona", canEdit);
                });
            } else {
                ui.spacer();
            }
            ui.row().widthPercent(100).gap(6).center().build(() -> {
                ui.text(statusText).muted().grow().ellipsis();
                ui.button(editorText("refresh"), this::refresh).enabled(pending == null);
                ui.button(editorText("apply"), this::apply).primary().enabled(editable());
            });
        });
    }

    void buildInspector(Build ui) {
        ui.scroll().widthPercent(100).grow().gap(6).padding(8).build(() -> {
            if (npc != null && npc.isAlive()) {
                ui.entityPreview(npc, previewYaw, previewPitch, previewZoom).widthPercent(100).height(110);
            }
            String[] keys = {"model", "width", "height", "faction", "move_mode", "ai_bio", "ai_persona"};
            for (String k : keys) {
                String cur = baseline == null ? "" : formatInspectorValue(baseline, k).getString();
                ui.row().widthPercent(100).gap(6).center().build(() -> {
                    ui.text(displayText(k)).muted().width(68).ellipsis();
                    ui.text(cur).grow().ellipsis();
                });
            }
        });
    }

    private void buildModelPicker(Build ui) {
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            ui.button(displayText("model.back"), () -> subpage.set("main"));
            ui.textField(modelSearch).placeholder(displayText("model.search")).grow();
            ui.button(displayText("preset.default"), () -> {
                selectedModel.set("");
                subpage.set("main");
            });
        });
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            ui.textField(customModel).placeholder("namespace:entity_id").grow();
            ui.button(editorText("apply"), () -> {
                selectedModel.set(customModel.peek() == null ? "" : customModel.peek().trim());
                subpage.set("main");
            }).primary();
        });
        String q = modelSearch.get() == null ? "" : modelSearch.get().trim().toLowerCase(Locale.ROOT);
        List<ModelEntry> matches = listModels(q);
        ui.list(matches, ModelEntry::id, 28, entry -> {
            ui.row().widthPercent(100).gap(6).center().padding(2, 2).build(() -> {
                ui.button(entry.displayName() + " (" + entry.id() + ")", () -> {
                    selectedModel.set(entry.id());
                    subpage.set("main");
                }).plain().grow().height(24);
            });
        }).widthPercent(100).grow();
    }

    private void buildSoundPicker(Build ui) {
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            ui.button(displayText("model.back"), () -> subpage.set("main"));
            ui.textField(soundSearch).placeholder(displayText("model.search")).grow();
            ui.button(displayText("sound.none"), () -> {
                if (activeSoundKey != null) selectedSounds.put(activeSoundKey, "");
                subpage.set("main");
            });
        });
        ui.segmented(soundCat, SOUND_CATS, s -> displayText("sound.cat." + s).getString()).widthPercent(100);
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            ui.textField(customSound).placeholder("namespace:sound_event").grow();
            ui.button(editorText("apply"), () -> {
                if (activeSoundKey != null) selectedSounds.put(activeSoundKey, customSound.peek() == null ? "" : customSound.peek().trim());
                subpage.set("main");
            }).primary();
        });
        String q = soundSearch.get() == null ? "" : soundSearch.get().trim().toLowerCase(Locale.ROOT);
        String cat = soundCat.get();
        List<String> sounds = listSounds(cat, q);
        ui.list(sounds, s -> s, 28, id -> {
            ui.row().widthPercent(100).gap(4).center().padding(4, 2).build(() -> {
                ui.iconButton("play", () -> playSound(id));
                ui.button(id, () -> {
                    if (activeSoundKey != null) selectedSounds.put(activeSoundKey, id);
                    subpage.set("main");
                }).plain().grow().height(24);
            });
        }).widthPercent(100).grow();
    }

    private List<ModelEntry> listModels(String query) {
        List<ModelEntry> out = new ArrayList<>();
        for (String id : FEATURED_MODELS) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) continue;
            String name = BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription().getString();
            if (query.isEmpty() || id.contains(query) || com.gaodynasty.gdynworld.api.script.client.PinyinSearch.matches(name, query)) {
                out.add(new ModelEntry(id, name));
            }
        }
        List<ModelEntry> others = new ArrayList<>();
        for (EntityType<?> et : BuiltInRegistries.ENTITY_TYPE) {
            if (et.getCategory() == MobCategory.MISC) continue;
            ResourceLocation rl = BuiltInRegistries.ENTITY_TYPE.getKey(et);
            String id = rl.toString();
            if (FEATURED_SET.contains(id)) continue;
            String name = et.getDescription().getString();
            if (query.isEmpty() || id.contains(query) || com.gaodynasty.gdynworld.api.script.client.PinyinSearch.matches(name, query)) {
                others.add(new ModelEntry(id, name));
            }
        }
        others.sort(Comparator.comparing(ModelEntry::id));
        out.addAll(others);
        return out;
    }

    private List<String> listSounds(String cat, String query) {
        List<String> out = new ArrayList<>();
        for (ResourceLocation rl : BuiltInRegistries.SOUND_EVENT.keySet()) {
            String id = rl.toString();
            if (!"all".equals(cat)) {
                if ("gdynworld".equals(cat) && !"gdynworld".equals(rl.getNamespace())) continue;
                if (!"gdynworld".equals(cat) && !rl.getPath().startsWith(cat + ".")) continue;
            }
            if (query.isEmpty() || id.toLowerCase(Locale.ROOT).contains(query)) {
                out.add(id);
                if (out.size() >= 160) break;
            }
        }
        return out;
    }

    private static void playSound(String id) {
        if (id == null || id.isBlank()) return;
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return;
        SoundEvent ev = BuiltInRegistries.SOUND_EVENT.get(rl);
        if (ev != null) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ev, 1.0f));
    }

    private void fieldRow(Build ui, String key, boolean canEdit) {
        ui.row().key("df:" + key).widthPercent(100).gap(6).center().build(() -> {
            ui.text(displayText(key)).width(80).ellipsis();
            ui.textField(fields.get(key)).grow().enabled(canEdit);
        });
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void updateTitle(double hp, double max) {
        titleText = editorText("title", npc.getDisplayName().getString(),
                number(Math.round(hp * 100) / 100.0), number(Math.round(max * 100) / 100.0));
    }

    private void mergeLiveValues() {
        fields.forEach((key, st) -> {
            String old = value(baseline, key), next = value(latest, key);
            if (!old.equals(next) && old.equals(st.peek())) st.set(next);
        });
        if (!baseline.text("model").equals(latest.text("model")) && baseline.text("model").equals(selectedModel.peek())) {
            selectedModel.set(latest.text("model"));
        }
        if (!baseline.text("faction").equals(latest.text("faction")) && baseline.text("faction").equals(selectedFaction.peek())) {
            selectedFaction.set(latest.text("faction"));
        }
        if (!baseline.text("move_mode").equals(latest.text("move_mode")) && baseline.text("move_mode").equals(selectedMoveMode.peek())) {
            selectedMoveMode.set(latest.text("move_mode"));
        }
        for (String key : SOUND_KEYS) {
            if (!baseline.text(key).equals(latest.text(key)) && baseline.text(key).equals(selectedSounds.getOrDefault(key, ""))) {
                selectedSounds.put(key, latest.text(key));
            }
        }
        baseline = latest;
        notifyChanged();
    }

    private void load(String message) {
        baseline = latest;
        pending = null;
        fields.forEach((key, st) -> st.set(value(baseline, key)));
        selectedModel.set(baseline.text("model"));
        selectedFaction.set(baseline.text("faction").isBlank() ? "follow" : baseline.text("faction"));
        selectedMoveMode.set(baseline.text("move_mode").isBlank() ? "walk" : baseline.text("move_mode"));
        for (String key : SOUND_KEYS) selectedSounds.put(key, baseline.text(key));
        statusText = editorText(baseline.flag("readonly") ? "readonly" : message);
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
        String model = selectedModel.peek() == null ? "" : selectedModel.peek();
        if (!model.equals(baseline.text("model"))) changes.append("model=").append(model).append('\n');
        for (var entry : fields.entrySet()) {
            String key = entry.getKey();
            String raw = entry.getValue().peek() == null ? "" : entry.getValue().peek();
            if (raw.equals(value(baseline, key))) continue;
            if (key.equals("width") || key.equals("height")) {
                try {
                    double n = Double.parseDouble(raw);
                    if (!Double.isFinite(n) || n < 0 || n > 16) throw new NumberFormatException();
                    raw = Double.toString(n);
                } catch (NumberFormatException bad) {
                    statusText = editorText("invalid", displayText(key));
                    notifyChanged();
                    return;
                }
            }
            changes.append(key).append('=').append(raw).append('\n');
        }
        String fac = selectedFaction.peek() == null ? "follow" : selectedFaction.peek();
        if (!fac.equals(baseline.text("faction"))) changes.append("faction=").append(fac).append('\n');
        String mm = selectedMoveMode.peek() == null ? "walk" : selectedMoveMode.peek();
        if (!mm.equals(baseline.text("move_mode"))) changes.append("move_mode=").append(mm).append('\n');
        for (String key : SOUND_KEYS) {
            String val = selectedSounds.getOrDefault(key, "");
            if (!val.equals(baseline.text(key))) changes.append(key).append('=').append(val).append('\n');
        }
        if (changes.isEmpty()) {
            statusText = editorText("unchanged");
            notifyChanged();
        } else {
            send(changes.toString());
        }
    }

    private void send(String payload) {
        if (!editable()) return;
        pending = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        deadline = Util.getMillis() + 10000;
        statusText = editorText("waiting");
        notifyChanged();
        ClientViews.get(ID, ViewTarget.of(npc));
        String prefix = ":" + pending + ":";
        ClientViews.act(ID, "begin_display" + prefix + npc.getStringUUID() + "/");
        String rest = payload;
        while (rest.length() > 96) {
            int end = Character.isHighSurrogate(rest.charAt(95)) ? 95 : 96;
            ClientViews.act(ID, "more_display" + prefix + rest.substring(0, end));
            rest = rest.substring(end);
        }
        ClientViews.act(ID, "apply_display" + prefix + rest);
    }

    private void notifyChanged() {
        if (onChanged != null) onChanged.run();
    }

    private Component formatInspectorValue(ViewData data, String key) {
        if (key.startsWith("sound_")) {
            String s = data.text(key);
            return s.isBlank() ? displayText("sound.none") : Component.literal(s);
        }
        return switch (key) {
            case "model" -> formatModelLabel(data.text("model"));
            case "faction" -> formatFaction(data.text("faction"));
            case "move_mode" -> displayText("move." + (data.text("move_mode").isBlank() ? "walk" : data.text("move_mode")));
            default -> Component.literal(value(data, key));
        };
    }

    private static Component formatModelLabel(String id) {
        if (id == null || id.isBlank()) return displayText("preset.default");
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
            return BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription();
        }
        return Component.literal(id);
    }

    private static Component formatFaction(String faction) {
        if ("follow".equals(faction) || "none".equals(faction)) return displayText("faction." + faction);
        DyeColor dye = DyeColor.byName(faction, null);
        return dye != null ? Component.translatable("color.minecraft." + dye.getName()) : Component.literal(faction);
    }

    private static String number(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }

    private static String value(ViewData data, String key) {
        if (key.equals("width") || key.equals("height")) return number(Math.round(data.number(key) * 1000.0) / 1000.0);
        return data.text(key);
    }

    private static Component editorText(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }

    private static Component displayText(String key) {
        return Component.translatable("gui.lordera_creation.display." + key);
    }
}
