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

final class NpcDisplayView extends View {
    private static final String ID = "lordera_creation:npc_display";
    private static final String[] MOVE_MODES = {"walk", "fly", "swim"};
    private static final String[] SOUND_KEYS = {
            "sound_ambient", "sound_hurt", "sound_death",
            "sound_attack", "sound_step", "sound_interact"
    };
    private static final String[] SOUND_CATS = {"all", "gdynworld", "entity", "block", "item"};
    private static final int MAX_SOUND_RESULTS = 160;

    private static final List<String> FEATURED_MODELS = List.of(
            "minecraft:villager",
            "minecraft:iron_golem",
            "minecraft:pillager",
            "minecraft:vindicator",
            "minecraft:evoker",
            "minecraft:zombie",
            "minecraft:skeleton",
            "minecraft:wither_skeleton",
            "minecraft:blaze",
            "minecraft:breeze",
            "minecraft:enderman",
            "minecraft:warden",
            "minecraft:piglin_brute",
            "minecraft:snow_golem",
            "minecraft:witch",
            "minecraft:creeper"
    );
    private static final Set<String> FEATURED_SET = Set.copyOf(FEATURED_MODELS);

    private record ModelEntry(String id, String displayName) {}

    private GdynNpc npc;
    private final Label title = new Label(), status = new Label();
    private final Label modelValue = new Label();
    private final Button modelPickBtn;
    private final UIElement factionPreviewSwatch = new UIElement();
    private final Label factionValue = new Label();

    // 主界面 & 二级菜单容器（模型选择 / 音效选择）
    private final UIElement mainPage = new UIElement();
    private final ScrollerView form = new ScrollerView();

    private final UIElement modelPickerPage = new UIElement();
    private final TextField modelSearchField = new TextField();
    private final TextField customModelField = new TextField();
    private final ScrollerView modelList = new ScrollerView();

    private final UIElement soundPickerPage = new UIElement();
    private final Label soundPickerTitle = new Label();
    private final TextField soundSearchField = new TextField();
    private final TextField customSoundField = new TextField();
    private final ScrollerView soundList = new ScrollerView();
    private final Map<String, Button> soundCatButtons = new LinkedHashMap<>();

    private final Map<String, TextField> fields = new LinkedHashMap<>();
    private final Map<String, Button> factionSpecialButtons = new LinkedHashMap<>();
    private final Map<DyeColor, Button> factionColorButtons = new LinkedHashMap<>();
    private final Map<String, Button> moveButtons = new LinkedHashMap<>();
    private final Map<String, Label> soundValueLabels = new LinkedHashMap<>();
    private final Map<String, Button> soundPickButtons = new LinkedHashMap<>();
    private final Map<String, Button> soundPlayButtons = new LinkedHashMap<>();
    private final Map<String, String> selectedSounds = new LinkedHashMap<>();

    private final Button apply = editorButton("apply", this::apply);
    private final Button refresh = editorButton("refresh", this::refresh);

    private ViewData baseline, latest;
    private String selectedModel = "";
    private String selectedFaction = "follow";
    private String selectedMoveMode = "walk";
    private boolean modelPickerOpen = false;
    private String activeSoundKey = null;
    private String activeSoundCat = "all";
    private String pending;
    private long deadline;

    NpcDisplayView() {
        super("gui.lordera_creation.editor.display");
        setCanRemove(false);
        layout(l -> l.paddingAll(8).gapAll(5).flexDirection(FlexDirection.COLUMN));
        title.layout(l -> l.flex(1));
        status.layout(l -> l.flex(1));

        // ---- 主界面 ----
        mainPage.layout(l -> l.flex(1).flexDirection(FlexDirection.COLUMN).gapAll(5));
        form.layout(l -> l.flex(1));
        form.style(s -> s.background(new ColorRectTexture(0xFF18191D)));

        section("section.appearance");
        modelPickBtn = new Button().setText(displayText("model.choose")).setOnClick(e -> {
            if (editable()) openModelPicker();
        });
        modelPickBtn.layout(l -> l.height(17).width(78));
        addModelSelectorRow();
        field("width", 16);
        field("height", 16);

        section("section.faction_move");
        addFactionSelector();
        addMoveModeSelector();

        section("section.sounds");
        addSoundSelectorRows();

        section("section.ai_profile");
        field("ai_bio", 256);
        field("ai_persona", 256);

        mainPage.addChildren(form, row(status, refresh, apply));

        // ---- 二级菜单：模型选择器 ----
        buildModelPickerPage();
        modelPickerPage.setDisplay(false);

        // ---- 二级菜单：音效选择器 ----
        buildSoundPickerPage();
        soundPickerPage.setDisplay(false);

        addChildren(row(title), mainPage, modelPickerPage, soundPickerPage);
        addEventListener(UIEvents.TICK, e -> tick());
    }

    void inspectNpc(GdynNpc target) {
        npc = target;
        baseline = latest = null;
        pending = null;
        closeSubmenus();
        status.setValue(editorText("waiting"));
        updateTitle(npc.getHealth(), npc.getMaxHealth());
        updateAccess();
    }

    void showInspector(InspectorView inspector) {
        inspector.inspect(IConfigurable.create(group -> group.configuratorContainer(content -> {
            String[] keys = {
                    "model", "width", "height", "faction", "move_mode",
                    "sound_ambient", "sound_hurt", "sound_death", "sound_attack", "sound_step", "sound_interact",
                    "ai_bio", "ai_persona"
            };
            for (String key : keys) {
                var label = new Label().setValue(displayText(key).copy().withStyle(ChatFormatting.GOLD));
                var value = new Label();
                value.addEventListener(UIEvents.TICK, e -> {
                    Component current = baseline == null ? Component.empty() : formatInspectorValue(baseline, key);
                    if (value.getValue() == null || !current.getString().equals(value.getValue().getString())) {
                        value.setValue(current);
                    }
                });
                content.addChildren(label, value);
            }
        })));
    }

    private static Component editorText(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.editor." + key, args);
    }

    private static Component displayText(String key, Object... args) {
        return Component.translatable("gui.lordera_creation.display." + key, args);
    }

    private static Button editorButton(String key, Runnable action) {
        var b = new Button().setText(editorText(key)).setOnClick(e -> action.run());
        b.layout(l -> l.height(18).width(80));
        return b;
    }

    private static UIElement row(UIElement... items) {
        return new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(22).flexShrink(0)
                .paddingHorizontal(4).gapAll(5).alignItems(AlignItems.CENTER)).addChildren(items);
    }

    private void section(String key) {
        form.addScrollViewChild(row(new Label().setValue(displayText(key).copy().withStyle(ChatFormatting.GOLD)))
                .style(s -> s.background(new ColorRectTexture(0xFF373129))));
    }

    private void control(String key, UIElement widget) {
        var label = new Label().setValue(displayText(key));
        label.layout(l -> l.flex(1));
        widget.layout(l -> l.widthPercent(58).height(17));
        form.addScrollViewChild(row(label, widget));
    }

    private void field(String key, int maxCodePoints) {
        var input = new TextField().setTextValidator(s -> s.codePointCount(0, s.length()) <= maxCodePoints
                && s.chars().noneMatch(Character::isISOControl));
        fields.put(key, input);
        control(key, input);
    }

    // ---- 模型选择（二级菜单） ----

    private void addModelSelectorRow() {
        var label = new Label().setValue(displayText("model"));
        label.layout(l -> l.flex(1));
        modelValue.layout(l -> l.flex(1));
        var right = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(58).height(18)
                .gapAll(4).alignItems(AlignItems.CENTER));
        right.addChildren(modelValue, modelPickBtn);
        form.addScrollViewChild(row(label, right));
    }

    private void buildModelPickerPage() {
        modelPickerPage.layout(l -> l.flex(1).flexDirection(FlexDirection.COLUMN).gapAll(5));

        Button backBtn = new Button().setText(displayText("model.back")).setOnClick(e -> closeSubmenus());
        backBtn.layout(l -> l.height(18).width(64));

        Label pickerTitle = new Label().setValue(displayText("model.picker_title").copy().withStyle(ChatFormatting.GOLD));
        pickerTitle.layout(l -> l.flex(1));

        modelSearchField.setTextValidator(s -> s.length() <= 64 && s.chars().noneMatch(Character::isISOControl));
        modelSearchField.setTextResponder(this::rebuildModelList);
        modelSearchField.layout(l -> l.width(140).height(17));

        UIElement header = row(backBtn, pickerTitle, new Label().setValue(displayText("model.search")), modelSearchField);
        header.style(s -> s.background(new ColorRectTexture(0xFF2A2622)));

        modelList.layout(l -> l.flex(1));
        modelList.style(s -> s.background(new ColorRectTexture(0xFF14161B)));

        customModelField.setTextValidator(s -> s.codePointCount(0, s.length()) <= 128 && s.chars().noneMatch(Character::isISOControl));
        customModelField.layout(l -> l.flex(1).height(17));
        Button customUseBtn = new Button().setText(displayText("model.use_custom")).setOnClick(e -> {
            setModel(customModelField.getText().trim());
            closeSubmenus();
        });
        customUseBtn.layout(l -> l.height(17).width(78));
        UIElement customBar = row(new Label().setValue(displayText("model.custom")), customModelField, customUseBtn);

        modelPickerPage.addChildren(header, modelList, customBar);
    }

    private void openModelPicker() {
        modelPickerOpen = true;
        activeSoundKey = null;
        mainPage.setDisplay(false);
        soundPickerPage.setDisplay(false);
        modelPickerPage.setDisplay(true);
        modelSearchField.setText("");
        customModelField.setText(selectedModel);
        rebuildModelList("");
    }

    private void rebuildModelList(String rawQuery) {
        modelList.clearAllScrollViewChildren();
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);

        for (ModelEntry entry : collectModelEntries()) {
            if (!query.isEmpty()
                    && !entry.displayName().toLowerCase(Locale.ROOT).contains(query)
                    && !entry.id().toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            boolean isCurrent = entry.id().equals(selectedModel);
            String prefix = isCurrent ? "✓ " : "  ";
            Component line = entry.id().isEmpty()
                    ? Component.literal(prefix + entry.displayName()).withStyle(isCurrent ? ChatFormatting.GOLD : ChatFormatting.WHITE)
                    : Component.literal(prefix + entry.displayName() + " ")
                            .withStyle(isCurrent ? ChatFormatting.GOLD : ChatFormatting.WHITE)
                            .append(Component.literal("(" + entry.id() + ")").withStyle(ChatFormatting.GRAY));

            Button item = new Button().setText(line).setOnClick(e -> {
                setModel(entry.id());
                closeSubmenus();
            });
            item.layout(l -> l.height(19).widthPercent(98));
            if (isCurrent) {
                item.style(s -> s.background(new ColorRectTexture(0xFF333B4D)));
            }
            modelList.addScrollViewChild(item);
        }
    }

    private List<ModelEntry> collectModelEntries() {
        List<ModelEntry> result = new ArrayList<>();
        result.add(new ModelEntry("", displayText("preset.default").getString()));

        for (String id : FEATURED_MODELS) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
                result.add(new ModelEntry(id, type.getDescription().getString()));
            }
        }

        List<ModelEntry> others = new ArrayList<>();
        for (ResourceLocation rl : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            String id = rl.toString();
            if (FEATURED_SET.contains(id) || id.equals("minecraft:player") || id.equals("gdynworld:npc")) continue;
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(rl);
            if (type.getCategory() == MobCategory.MISC) continue;
            others.add(new ModelEntry(id, type.getDescription().getString()));
        }
        others.sort(Comparator.comparing(ModelEntry::displayName));
        result.addAll(others);
        return result;
    }

    private void setModel(String model) {
        selectedModel = model == null ? "" : model.trim();
        modelValue.setValue(formatModelLabel(selectedModel).copy().withStyle(ChatFormatting.AQUA));
    }

    private Component formatModelLabel(String model) {
        if (model == null || model.isBlank()) return displayText("preset.default");
        ResourceLocation rl = ResourceLocation.tryParse(model);
        if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
            return BuiltInRegistries.ENTITY_TYPE.get(rl).getDescription();
        }
        return Component.literal(model);
    }

    // ---- 音效选择（原版回调 + 二级菜单） ----

    private void addSoundSelectorRows() {
        for (String key : SOUND_KEYS) {
            selectedSounds.put(key, "");
            var label = new Label().setValue(displayText(key));
            label.layout(l -> l.flex(1));

            var valLabel = new Label().setValue(displayText("sound.none").copy().withStyle(ChatFormatting.GRAY));
            valLabel.layout(l -> l.flex(1));
            soundValueLabels.put(key, valLabel);

            var playBtn = new Button().setText(Component.literal("▶")).setOnClick(e -> previewSound(selectedSounds.get(key)));
            playBtn.layout(l -> l.height(17).width(22));
            playBtn.style(s -> s.tooltips(displayText("sound.preview")));
            soundPlayButtons.put(key, playBtn);

            var pickBtn = new Button().setText(displayText("sound.choose")).setOnClick(e -> {
                if (editable()) openSoundPicker(key);
            });
            pickBtn.layout(l -> l.height(17).width(58));
            soundPickButtons.put(key, pickBtn);

            var right = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(58).height(18)
                    .gapAll(4).alignItems(AlignItems.CENTER));
            right.addChildren(valLabel, playBtn, pickBtn);
            form.addScrollViewChild(row(label, right));
        }
    }

    private void buildSoundPickerPage() {
        soundPickerPage.layout(l -> l.flex(1).flexDirection(FlexDirection.COLUMN).gapAll(5));

        Button backBtn = new Button().setText(displayText("model.back")).setOnClick(e -> closeSubmenus());
        backBtn.layout(l -> l.height(18).width(64));

        soundPickerTitle.layout(l -> l.flex(1));

        soundSearchField.setTextValidator(s -> s.length() <= 64 && s.chars().noneMatch(Character::isISOControl));
        soundSearchField.setTextResponder(q -> rebuildSoundList(q));
        soundSearchField.layout(l -> l.width(140).height(17));

        UIElement header = row(backBtn, soundPickerTitle, new Label().setValue(displayText("model.search")), soundSearchField);
        header.style(s -> s.background(new ColorRectTexture(0xFF2A2622)));

        UIElement catRow = row();
        for (String cat : SOUND_CATS) {
            Button catBtn = new Button().setText(displayText("sound.cat." + cat)).setOnClick(e -> {
                activeSoundCat = cat;
                updateSoundCatStyles();
                rebuildSoundList(soundSearchField.getText());
            });
            catBtn.layout(l -> l.height(17).flex(1));
            soundCatButtons.put(cat, catBtn);
            catRow.addChild(catBtn);
        }

        soundList.layout(l -> l.flex(1));
        soundList.style(s -> s.background(new ColorRectTexture(0xFF14161B)));

        customSoundField.setTextValidator(s -> s.codePointCount(0, s.length()) <= 128 && s.chars().noneMatch(Character::isISOControl));
        customSoundField.layout(l -> l.flex(1).height(17));
        Button customPreviewBtn = new Button().setText(Component.literal("▶")).setOnClick(e -> previewSound(customSoundField.getText().trim()));
        customPreviewBtn.layout(l -> l.height(17).width(22));
        Button customUseBtn = new Button().setText(displayText("model.use_custom")).setOnClick(e -> {
            if (activeSoundKey != null) {
                setSound(activeSoundKey, customSoundField.getText().trim());
            }
            closeSubmenus();
        });
        customUseBtn.layout(l -> l.height(17).width(78));
        UIElement customBar = row(new Label().setValue(displayText("sound.custom")), customSoundField, customPreviewBtn, customUseBtn);

        soundPickerPage.addChildren(header, catRow, soundList, customBar);
    }

    private void openSoundPicker(String soundKey) {
        activeSoundKey = soundKey;
        activeSoundCat = "all";
        modelPickerOpen = false;
        mainPage.setDisplay(false);
        modelPickerPage.setDisplay(false);
        soundPickerPage.setDisplay(true);
        soundPickerTitle.setValue(displayText("sound.picker_title", displayText(soundKey)).copy().withStyle(ChatFormatting.GOLD));
        soundSearchField.setText("");
        customSoundField.setText(selectedSounds.getOrDefault(soundKey, ""));
        updateSoundCatStyles();
        rebuildSoundList("");
    }

    private void updateSoundCatStyles() {
        soundCatButtons.forEach((cat, btn) -> btn.setText(displayText("sound.cat." + cat).copy()
                .withStyle(cat.equals(activeSoundCat) ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
    }

    private void rebuildSoundList(String rawQuery) {
        soundList.clearAllScrollViewChildren();
        String query = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        String current = activeSoundKey == null ? "" : selectedSounds.getOrDefault(activeSoundKey, "");

        // 置顶：默认 / 无
        if (query.isEmpty() || "default".contains(query) || "none".contains(query) || "默认".contains(query) || "无".contains(query)) {
            boolean isCurrent = current.isEmpty();
            Button noneBtn = new Button().setText(Component.literal((isCurrent ? "✓ " : "  ") + displayText("sound.none").getString())
                    .withStyle(isCurrent ? ChatFormatting.GOLD : ChatFormatting.WHITE)).setOnClick(e -> {
                if (activeSoundKey != null) setSound(activeSoundKey, "");
                closeSubmenus();
            });
            noneBtn.layout(l -> l.height(19).widthPercent(98));
            if (isCurrent) noneBtn.style(s -> s.background(new ColorRectTexture(0xFF333B4D)));
            soundList.addScrollViewChild(noneBtn);
        }

        List<String> matched = new ArrayList<>();
        for (ResourceLocation rl : BuiltInRegistries.SOUND_EVENT.keySet()) {
            if (!matchesSoundCategory(rl, activeSoundCat)) continue;
            String id = rl.toString();
            if (!query.isEmpty() && !id.toLowerCase(Locale.ROOT).contains(query)) continue;
            matched.add(id);
        }
        matched.sort(Comparator.comparing((String s) -> s.startsWith("gdynworld:") ? 0 : 1).thenComparing(Comparator.naturalOrder()));

        int shown = Math.min(matched.size(), MAX_SOUND_RESULTS);
        for (int i = 0; i < shown; i++) {
            String soundId = matched.get(i);
            boolean isCurrent = soundId.equals(current);
            String labelText = (isCurrent ? "✓ " : "  ") + soundId;
            Button pickBtn = new Button().setText(Component.literal(labelText)
                    .withStyle(isCurrent ? ChatFormatting.GOLD : soundId.startsWith("gdynworld:") ? ChatFormatting.AQUA : ChatFormatting.WHITE))
                    .setOnClick(e -> {
                        if (activeSoundKey != null) setSound(activeSoundKey, soundId);
                        closeSubmenus();
                    });
            pickBtn.layout(l -> l.height(18).flex(1));
            if (isCurrent) pickBtn.style(s -> s.background(new ColorRectTexture(0xFF333B4D)));

            Button playBtn = new Button().setText(Component.literal("▶")).setOnClick(e -> previewSound(soundId));
            playBtn.layout(l -> l.height(18).width(22));

            UIElement itemRow = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).height(20)
                    .widthPercent(98).gapAll(3).alignItems(AlignItems.CENTER));
            itemRow.addChildren(pickBtn, playBtn);
            soundList.addScrollViewChild(itemRow);
        }

        if (matched.size() > MAX_SOUND_RESULTS) {
            soundList.addScrollViewChild(row(new Label().setValue(
                    displayText("sound.more_hint", matched.size() - MAX_SOUND_RESULTS).copy().withStyle(ChatFormatting.YELLOW))));
        }
    }

    private static boolean matchesSoundCategory(ResourceLocation rl, String cat) {
        return switch (cat) {
            case "gdynworld" -> "gdynworld".equals(rl.getNamespace()) || "lordera_creation".equals(rl.getNamespace());
            case "entity" -> rl.getPath().startsWith("entity.");
            case "block" -> rl.getPath().startsWith("block.");
            case "item" -> rl.getPath().startsWith("item.");
            default -> true;
        };
    }

    private void setSound(String key, String soundId) {
        String clean = soundId == null ? "" : soundId.trim();
        selectedSounds.put(key, clean);
        Label lbl = soundValueLabels.get(key);
        if (lbl != null) {
            if (clean.isEmpty()) {
                lbl.setValue(displayText("sound.none").copy().withStyle(ChatFormatting.GRAY));
            } else {
                String shortName = clean.startsWith("minecraft:") ? clean.substring("minecraft:".length()) : clean;
                lbl.setValue(Component.literal(shortName).withStyle(ChatFormatting.AQUA));
            }
        }
        Button playBtn = soundPlayButtons.get(key);
        if (playBtn != null) playBtn.setActive(!clean.isEmpty());
    }

    private static void previewSound(String soundId) {
        if (soundId == null || soundId.isBlank()) return;
        ResourceLocation rl = ResourceLocation.tryParse(soundId.trim());
        if (rl == null) return;
        SoundEvent event = BuiltInRegistries.SOUND_EVENT.getOptional(rl)
                .orElseGet(() -> SoundEvent.createVariableRangeEvent(rl));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, 1.0F, 1.0F));
    }

    private void closeSubmenus() {
        modelPickerOpen = false;
        activeSoundKey = null;
        modelPickerPage.setDisplay(false);
        soundPickerPage.setDisplay(false);
        mainPage.setDisplay(true);
    }

    // ---- 阵营与移动 ----

    private void addFactionSelector() {
        var label = new Label().setValue(displayText("faction"));
        label.layout(l -> l.flex(1));

        factionPreviewSwatch.layout(l -> l.width(12).height(12));
        factionValue.layout(l -> l.flex(1));

        Button followBtn = new Button().setText(displayText("faction.follow")).setOnClick(e -> {
            if (editable()) setFaction("follow");
        });
        followBtn.layout(l -> l.height(17).width(58));
        Button noneBtn = new Button().setText(displayText("faction.none")).setOnClick(e -> {
            if (editable()) setFaction("none");
        });
        noneBtn.layout(l -> l.height(17).width(50));
        factionSpecialButtons.put("follow", followBtn);
        factionSpecialButtons.put("none", noneBtn);

        var right = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(58).height(18)
                .gapAll(4).alignItems(AlignItems.CENTER));
        right.addChildren(factionPreviewSwatch, factionValue, followBtn, noneBtn);
        form.addScrollViewChild(row(label, right));

        // 16 色阵营纯色块（2 行 × 8 列）
        DyeColor[] allColors = DyeColor.values();
        UIElement firstRow = row();
        UIElement secondRow = row();
        for (int i = 0; i < allColors.length; i++) {
            DyeColor dye = allColors[i];
            int rgb = dye.getTextureDiffuseColor() & 0xFFFFFF;
            int argb = 0xFF000000 | rgb;
            int hr = Math.min(255, ((rgb >> 16) & 0xFF) + 32);
            int hg = Math.min(255, ((rgb >> 8) & 0xFF) + 32);
            int hb = Math.min(255, (rgb & 0xFF) + 32);
            int hoverArgb = 0xFF000000 | (hr << 16) | (hg << 8) | hb;
            Button swatch = new Button().setText(Component.empty()).setOnClick(e -> {
                if (editable()) setFaction(dye.getName());
            });
            swatch.layout(l -> l.height(18).flex(1));
            swatch.buttonStyle(s -> s.baseTexture(new ColorRectTexture(argb))
                    .hoverTexture(new ColorRectTexture(hoverArgb))
                    .pressedTexture(new ColorRectTexture(argb)));
            swatch.style(s -> s.tooltips(Component.translatable("color.minecraft." + dye.getName())));
            factionColorButtons.put(dye, swatch);
            (i < 8 ? firstRow : secondRow).addChild(swatch);
        }
        form.addScrollViewChildren(firstRow, secondRow);
    }

    private void addMoveModeSelector() {
        var label = new Label().setValue(displayText("move_mode"));
        label.layout(l -> l.flex(1));
        var group = new UIElement().layout(l -> l.flexDirection(FlexDirection.ROW).widthPercent(58).height(17)
                .gapAll(4).alignItems(AlignItems.CENTER));
        for (String mode : MOVE_MODES) {
            var b = new Button().setText(displayText("move." + mode)).setOnClick(e -> {
                if (editable()) setMoveMode(mode);
            });
            b.layout(l -> l.height(17).flex(1));
            moveButtons.put(mode, b);
            group.addChild(b);
        }
        form.addScrollViewChild(row(label, group));
    }

    private void setFaction(String faction) {
        selectedFaction = faction == null || faction.isBlank() ? "follow" : faction;
        DyeColor activeDye = DyeColor.byName(selectedFaction, null);
        int swatchColor = activeDye != null ? (0xFF000000 | activeDye.getTextureDiffuseColor())
                : "none".equals(selectedFaction) ? 0xFF555555 : 0xFF998855;
        factionPreviewSwatch.style(s -> s.background(new ColorRectTexture(swatchColor)));
        factionValue.setValue(formatFaction(selectedFaction).copy().withStyle(ChatFormatting.GOLD));

        factionSpecialButtons.forEach((key, button) -> button.setText(displayText("faction." + key).copy()
                .withStyle(key.equals(selectedFaction) ? ChatFormatting.GOLD : ChatFormatting.GRAY)));

        factionColorButtons.forEach((dye, button) -> {
            boolean selected = dye == activeDye;
            int rgb = dye.getTextureDiffuseColor();
            int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
            boolean bright = (r * 299 + g * 587 + b * 114) > 150_000;
            button.setText(selected
                    ? Component.literal("✓").withStyle(bright ? ChatFormatting.BLACK : ChatFormatting.WHITE)
                    : Component.empty());
        });
    }

    private void setMoveMode(String mode) {
        selectedMoveMode = mode == null || mode.isBlank() ? "walk" : mode;
        moveButtons.forEach((key, button) -> button.setText(displayText("move." + key).copy()
                .withStyle(key.equals(selectedMoveMode) ? ChatFormatting.GOLD : ChatFormatting.GRAY)));
    }

    private boolean editable() {
        return baseline != null && !baseline.flag("readonly") && pending == null;
    }

    private void updateAccess() {
        form.setDisplay(baseline != null);
        boolean canEdit = editable();
        modelPickBtn.setActive(canEdit);
        soundPickButtons.values().forEach(b -> b.setActive(canEdit));
        fields.values().forEach(f -> f.setActive(canEdit));
        factionSpecialButtons.values().forEach(b -> b.setActive(canEdit));
        factionColorButtons.values().forEach(b -> b.setActive(canEdit));
        moveButtons.values().forEach(b -> b.setActive(canEdit));
        apply.setActive(canEdit);
        refresh.setActive(pending == null);
        if (!canEdit && (modelPickerOpen || activeSoundKey != null)) closeSubmenus();
    }

    private void tick() {
        if (npc == null) return;
        var mc = Minecraft.getInstance();
        if (npc.isRemoved() || !npc.isAlive() || mc.level != npc.level() || mc.player == null
                || mc.player.distanceToSqr(npc) > 64 * 64) {
            npc = null;
            baseline = latest = null;
            pending = null;
            closeSubmenus();
            title.setValue(Component.empty());
            status.setValue(Component.translatable("gui.lordera_creation.tree.target_gone"));
            updateAccess();
            return;
        }
        if (pending != null && Util.getMillis() > deadline) {
            pending = null;
            status.setValue(editorText("failed"));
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
            status.setValue(editorText("denied"));
            updateAccess();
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

    private void updateTitle(double hp, double max) {
        var name = Minecraft.getInstance().font.plainSubstrByWidth(npc.getDisplayName().getString(), 120);
        title.setValue(editorText("title", name, number(Math.round(hp * 100) / 100.0),
                number(Math.round(max * 100) / 100.0)).copy().withStyle(ChatFormatting.GOLD));
    }

    private void mergeLiveValues() {
        fields.forEach((key, input) -> {
            String old = value(baseline, key), next = value(latest, key);
            if (!old.equals(next) && input.getValue().equals(old)) input.setValue(next, false);
        });
        String oldModel = baseline.text("model"), nextModel = latest.text("model");
        if (!oldModel.equals(nextModel) && selectedModel.equals(oldModel)) {
            setModel(nextModel);
        }
        String oldFaction = baseline.text("faction"), nextFaction = latest.text("faction");
        if (!oldFaction.equals(nextFaction) && selectedFaction.equals(oldFaction)) {
            setFaction(nextFaction);
        }
        String oldMove = baseline.text("move_mode"), nextMove = latest.text("move_mode");
        if (!oldMove.equals(nextMove) && selectedMoveMode.equals(oldMove)) {
            setMoveMode(nextMove);
        }
        for (String key : SOUND_KEYS) {
            String oldVal = baseline.text(key), nextVal = latest.text(key);
            if (!oldVal.equals(nextVal) && selectedSounds.getOrDefault(key, "").equals(oldVal)) {
                setSound(key, nextVal);
            }
        }
        baseline = latest;
    }

    private static String number(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }

    private static String value(ViewData data, String key) {
        if (key.equals("width") || key.equals("height")) {
            return number(Math.round(data.number(key) * 1000.0) / 1000.0);
        }
        return data.text(key);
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

    private Component formatFaction(String faction) {
        if ("follow".equals(faction) || "none".equals(faction)) {
            return displayText("faction." + faction);
        }
        DyeColor dye = DyeColor.byName(faction, null);
        if (dye != null) {
            return Component.translatable("color.minecraft." + dye.getName());
        }
        return Component.literal(faction);
    }

    private void load(String message) {
        baseline = latest;
        pending = null;
        fields.forEach((key, input) -> input.setValue(value(baseline, key), false));
        setModel(baseline.text("model"));
        setFaction(baseline.text("faction"));
        setMoveMode(baseline.text("move_mode"));
        for (String key : SOUND_KEYS) {
            setSound(key, baseline.text(key));
        }
        status.setValue(editorText(baseline.flag("readonly") ? "readonly" : message));
        updateAccess();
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
        if (!selectedModel.equals(baseline.text("model"))) {
            changes.append("model=").append(selectedModel).append('\n');
        }
        for (var entry : fields.entrySet()) {
            String key = entry.getKey();
            String raw = entry.getValue().getValue();
            if (raw.equals(value(baseline, key))) continue;
            if (key.equals("width") || key.equals("height")) {
                try {
                    double n = Double.parseDouble(raw);
                    if (!Double.isFinite(n) || n < 0 || n > 16) throw new NumberFormatException();
                    raw = Double.toString(n);
                } catch (NumberFormatException bad) {
                    status.setValue(editorText("invalid", displayText(key)));
                    return;
                }
            }
            changes.append(key).append('=').append(raw).append('\n');
        }
        if (!selectedFaction.equals(baseline.text("faction"))) {
            changes.append("faction=").append(selectedFaction).append('\n');
        }
        if (!selectedMoveMode.equals(baseline.text("move_mode"))) {
            changes.append("move_mode=").append(selectedMoveMode).append('\n');
        }
        for (String key : SOUND_KEYS) {
            String val = selectedSounds.getOrDefault(key, "");
            if (!val.equals(baseline.text(key))) {
                changes.append(key).append('=').append(val).append('\n');
            }
        }
        if (changes.isEmpty()) {
            status.setValue(editorText("unchanged"));
        } else {
            send(changes.toString());
        }
    }

    private void send(String fieldsPayload) {
        if (!editable()) return;
        pending = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        deadline = Util.getMillis() + 10000;
        status.setValue(editorText("waiting"));
        updateAccess();
        ClientViews.get(ID, ViewTarget.of(npc));
        String prefix = ":" + pending + ":";
        ClientViews.act(ID, "begin_display" + prefix + npc.getStringUUID() + "/");
        String rest = fieldsPayload;
        while (rest.length() > 96) {
            int end = Character.isHighSurrogate(rest.charAt(95)) ? 95 : 96;
            ClientViews.act(ID, "more_display" + prefix + rest.substring(0, end));
            rest = rest.substring(end);
        }
        ClientViews.act(ID, "apply_display" + prefix + rest);
    }
}
