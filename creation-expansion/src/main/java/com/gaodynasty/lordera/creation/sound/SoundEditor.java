package com.gaodynasty.lordera.creation.sound;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.DroppedFile;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Paint;
import com.gaodynasty.gdynworld.api.ui.Style;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.api.ui.Widgets;
import com.gaodynasty.gdynworld.internal.client.sound.AudioImport;
import com.gaodynasty.gdynworld.internal.client.sound.ClientSounds;
import com.gaodynasty.gdynworld.internal.client.sound.Mixer;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.sound.MusicDef;
import com.gaodynasty.gdynworld.internal.sound.SoundDef;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 声音事件编辑器。左边是全部声音和这一个的层，中间试听：拖参数、挪远近，马上听见；右边属性、合成器和源码。
 * 把音频文件拖进来就导入：混成单声道、去空白、统一响度、抹平循环接缝，再传到服务器。
 */
public final class SoundEditor extends View {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String TEST = "lordera_creation:audition";
    private static final List<String> WAVES = List.of("sine", "square", "saw", "triangle", "noise", "rumble"), BUSES = List.of("world", "combat", "creature", "vehicle", "physics", "ambient", "music", "ui", "voice");
    /** 几个合成器的现成样子。 */
    private static final Map<String, String> SYNTHS = new java.util.LinkedHashMap<>();

    static {
        SYNTHS.put("beep", "{\"wave\":\"square\",\"freq\":880,\"seconds\":0.12,\"hold\":0.05,\"cutoff\":4000}");
        SYNTHS.put("laser", "{\"wave\":\"saw\",\"freq\":1800,\"to\":180,\"seconds\":0.28,\"cutoff\":6000,\"cutoffTo\":900}");
        SYNTHS.put("alarm", "{\"wave\":\"square\",\"freq\":620,\"seconds\":1,\"loop\":true,\"vibrato\":2,\"vibratoDepth\":0.25,\"cutoff\":2600}");
        SYNTHS.put("hum", "{\"wave\":\"saw\",\"freq\":70,\"seconds\":1.5,\"loop\":true,\"fm\":2,\"fmDepth\":0.4,\"cutoff\":500}");
        SYNTHS.put("wind", "{\"wave\":\"noise\",\"seconds\":3,\"loop\":true,\"cutoff\":900,\"low\":120,\"ring\":0.3}");
        SYNTHS.put("thump", "{\"wave\":\"sine\",\"freq\":120,\"to\":38,\"seconds\":0.35,\"curve\":5}");
        SYNTHS.put("coin", "{\"wave\":\"triangle\",\"freq\":990,\"to\":1320,\"seconds\":0.3,\"curve\":5}");
    }

    private static JsonObject draft;
    private static String draftId = "local:sounds/my_sound";
    private static boolean draftDirty;

    private record Ask(String text, String yes, Runnable run) {}

    /** 正要导入的文件。 */
    private static final class Incoming {
        final Path file;
        final UiState<String> name;
        final UiState<Boolean> level = new UiState<>(true), loop = new UiState<>(false), stereo = new UiState<>(false);
        final UiState<String> state = new UiState<>("");

        Incoming(Path file, String pack) {
            this.file = file;
            String s = file.getFileName().toString().toLowerCase(Locale.ROOT);
            s = s.contains(".") ? s.substring(0, s.lastIndexOf('.')) : s;
            s = s.replaceAll("[^a-z0-9_.-]+", "_");
            name = new UiState<>(pack + ":sounds/" + (s.matches("_*") ? "sound" : s));
        }
    }

    private JsonObject doc = draft != null ? draft : template();
    private final UiState<String> id = state(draftId), search = state(""), side = state("props"), source = state(""), error = state("");
    private final UiState<List<String>> ids = state(List.of());
    private final UiState<Integer> layer = state(0), rev = state(0);
    private final UiState<Boolean> dirty = state(draftDirty);
    private final UiState<Double> distance = state(0.0);
    private final UiState<Ask> asking = state(null);
    private final UiState<Incoming> incoming = state(null);
    private final Map<String, UiState<Double>> params = new HashMap<>();
    /** 正在画的曲线：哪个属性 → 值，写回时比对。 */
    private final Map<String, UiState<Curve>> curves = new HashMap<>();
    private final Map<String, Curve> shownCurves = new HashMap<>();
    private final EditHistory history = new EditHistory();
    private String shownSource = "", loaded = draftId;
    private SoundDef def;
    private long playing;
    private int restart;

    public static void open() { Ui.open(new SoundEditor()); }

    private static String t(String key, Object... args) { return I18n.get("gui.lordera_creation.sound." + key, args); }

    private static JsonObject template() {
        return JsonParser.parseString("{\"bus\":\"world\",\"distance\":[2,32],\"jitter\":{\"volume\":0.1,\"pitch\":0.05},\"layers\":[{\"samples\":[{\"synth\":" + SYNTHS.get("coin") + "}]}]}").getAsJsonObject();
    }

    // ---- 生命周期 ----

    @Override protected boolean seesWorld() { return true; }

    @Override protected EditHistory history() { return history; }

    @Override protected String stylesheet() { return ".side { background: var(--surface); border-color: var(--line); border-width: 1px; }"; }

    @Override
    protected void onMount() {
        List<String> built = new ArrayList<>();
        Minecraft.getInstance().getResourceManager().listResources("lordera_sounds", r -> r.getPath().endsWith(".json"))
                .keySet().forEach(r -> built.add(r.getNamespace() + ":" + r.getPath().substring(15, r.getPath().length() - 5)));
        built.sort(null);
        ids.set(List.copyOf(built));
        refresh();
        PacketDistributor.sendToServer(SoundFiles.Ask.of("list", "", ""));
    }

    @Override
    protected void onUnmount() {
        draft = doc;
        draftId = id.peek();
        draftDirty = dirty.peek();
        silence();
    }

    @Override
    protected void onTick() {
        if (!source.peek().equals(shownSource)) writeSource();
        for (var e : List.copyOf(curves.entrySet())) if (!e.getValue().peek().equals(shownCurves.get(e.getKey()))) writeCurve(e.getKey(), e.getValue().peek());
        if (playing != 0) {
            ClientSounds.tune(playing, 1, 1, values());
            ClientSounds.move(playing, distance.peek());
            if (restart > 0 && --restart == 0) play();
        }
    }

    @Override
    protected void onFilesDrop(List<DroppedFile> files) {
        for (DroppedFile f : files) {
            if (f.kind() == DroppedFile.Kind.FOLDER || f.kind().image() || f.kind().text()) continue;
            String pack = id.peek().contains(":") ? id.peek().substring(0, id.peek().indexOf(':')) : "local";
            incoming.set(new Incoming(f.path(), pack.equals("gdynworld") ? "local" : pack));
            return;
        }
        Ui.toast(t("import.odd"), Ui.ToastKind.BAD);
    }

    static void receive(SoundFiles.Answer a) {
        if (!(Minecraft.getInstance().screen instanceof com.gaodynasty.gdynworld.internal.client.uikit.UiScreen s && s.view() instanceof SoundEditor e)) return;
        if (a.what().equals("list")) {
            var all = new ArrayList<>(a.lines());
            all.addAll(e.ids.peek());
            e.ids.set(List.copyOf(all));
        } else if (!a.error().isEmpty()) {
            Ui.toast(a.error().equals("denied") ? t("denied") : t("failed", Paint.plain(a.error())), Ui.ToastKind.BAD);
            if (e.incoming.peek() != null) e.incoming.peek().state.set("");
        } else if (a.what().equals("get")) e.load(a.id(), JsonParser.parseString(a.lines().getFirst()).getAsJsonObject());
        else if (a.what().equals("save")) {
            e.loaded = a.id();
            e.dirty.set(false);
            Ui.toast(t("saved", a.id()), Ui.ToastKind.GOOD);
            if (!e.ids.peek().contains(a.id())) {
                var more = new ArrayList<>(e.ids.peek());
                more.add(0, a.id());
                e.ids.set(List.copyOf(more));
            }
        } else if (a.what().equals("file")) {
            e.incoming.set(null);
            String sound = a.id().substring(0, a.id().length() - 4);
            Ui.toast(t("import.done", sound), Ui.ToastKind.GOOD);
            e.change("samples", l -> samples(l).add(sound));
        }
    }

    // ---- 文档 ----

    private JsonArray layers() {
        if (!(doc.get("layers") instanceof JsonArray)) {
            // 只有一层时可以直接写在外面，编辑时摊开
            JsonObject one = new JsonObject();
            for (String k : List.of("samples", "grain")) if (doc.has(k)) one.add(k, doc.remove(k));
            if (!one.has("samples")) one.add("samples", new JsonArray());
            JsonArray a = new JsonArray();
            a.add(one);
            doc.add("layers", a);
        }
        return doc.getAsJsonArray("layers");
    }

    private JsonObject current() {
        int i = layer.peek();
        return i >= 0 && i < layers().size() ? layers().get(i).getAsJsonObject() : null;
    }

    private static JsonArray samples(JsonObject l) {
        if (!(l.get("samples") instanceof JsonArray)) {
            JsonArray a = new JsonArray();
            if (l.has("samples")) a.add(l.get("samples"));
            l.add("samples", a);
        }
        return l.getAsJsonArray("samples");
    }

    private boolean music() { return doc.has("music"); }

    private void edit(String key, Consumer<JsonObject> change) {
        JsonObject before = doc, after = doc.deepCopy();
        change.accept(after);
        if (after.equals(before)) return;
        history.execute(new EditHistory.ValueEdit<>(key == null ? "" : key, key, before, after, d -> {
            doc = d;
            dirty.set(true);
            refresh();
            if (playing != 0) restart = 6;
        }));
    }

    /** 改选中的那一层。 */
    private void change(String key, Consumer<JsonObject> change) {
        int i = layer.peek();
        edit(i + ":" + key, d -> {
            if (d.get("layers") instanceof JsonArray a && i < a.size()) change.accept(a.get(i).getAsJsonObject());
        });
    }

    private void load(String name, JsonObject what) {
        silence();
        doc = what;
        loaded = name;
        id.set(name.startsWith("gdynworld:") ? "local:sounds/" + name.substring(10) : name);
        history.clear();
        params.clear();
        layer.set(0);
        dirty.set(false);
        refresh();
        dirty.set(false);
    }

    private void refresh() {
        if (!music() && layer.peek() >= layers().size()) layer.set(Math.max(0, layers().size() - 1));
        try {
            if (music()) MusicDef.parse(doc);
            def = music() ? null : SoundDef.parse(doc);
            error.set("");
        } catch (RuntimeException e) {
            error.set(String.valueOf(e.getMessage()));
        }
        if (def != null) def.params.forEach((k, p) -> params.computeIfAbsent(k, x -> new UiState<>((double) p.start())));
        curves.clear();
        shownCurves.clear();
        String text = GSON.toJson(doc);
        if (!sourceIs(text)) source.set(text);
        shownSource = source.peek();
        rev.update(v -> v + 1);
    }

    private boolean sourceIs(String text) {
        try {
            return JsonParser.parseString(source.peek()).equals(JsonParser.parseString(text));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void writeSource() {
        shownSource = source.peek();
        try {
            JsonObject d = JsonParser.parseString(shownSource).getAsJsonObject();
            if (MusicDef.parse(d) == null) SoundDef.parse(d);
            edit("source", all -> {
                all.entrySet().clear();
                d.entrySet().forEach(e -> all.add(e.getKey(), e.getValue()));
            });
            error.set("");
        } catch (RuntimeException e) {
            error.set(String.valueOf(e.getMessage()));
        }
    }

    // ---- 试听 ----

    private Map<String, Float> values() {
        Map<String, Float> out = new HashMap<>();
        params.forEach((k, v) -> {
            if (v.peek() != null) out.put(k, v.peek().floatValue());
        });
        return out;
    }

    private void play() {
        silence();
        if (def == null) return;
        playing = ClientSounds.audition(TEST, def, values(), distance.peek());
        rev.update(v -> v + 1);
    }

    private void silence() {
        if (playing != 0) ClientSounds.stop(playing);
        playing = 0;
        restart = 0;
    }

    // ---- 画 ----

    @Override
    protected void build(Build ui) {
        ui.stack().widthPercent(100).heightPercent(100).build(() -> {
            ui.column().widthPercent(100).heightPercent(100).build(() -> {
                top(ui);
                ui.row().widthPercent(100).grow().style(s -> s.alignItems(Style.Align.STRETCH)).build(() -> {
                    panel(ui).width(180).build(() -> files(ui));
                    ui.column().grow().heightPercent(100).padding(10).gap(8).build(() -> {
                        ui.spacer();
                        panel(ui).widthPercent(100).build(() -> audition(ui));
                    });
                    panel(ui).width(300).build(() -> right(ui));
                });
            });
            Ask a = asking.get();
            if (a != null) cover(ui, () -> ui.dialog(t("sure")).width(300).build(() -> {
                ui.text(a.text).widthPercent(100);
                ui.row().widthPercent(100).gap(6).build(() -> {
                    ui.spacer();
                    ui.button(t("cancel"), () -> asking.set(null));
                    ui.button(a.yes, () -> {
                        asking.set(null);
                        a.run.run();
                    }).primary();
                });
            }));
            Incoming in = incoming.get();
            if (in != null) cover(ui, () -> importing(ui, in));
        });
    }

    private static void cover(Build ui, Runnable what) {
        ui.column().widthPercent(100).heightPercent(100).center().style(s -> s.justifyContent(Style.Justify.CENTER).background(0x80000000)).onClick(() -> {}).build(what);
    }

    private static Build.NodeBuilder panel(Build ui) { return ui.column().cls("side").padding(8).gap(6).style(s -> s.shrink(0)); }

    private void top(Build ui) {
        ui.row().cls("side").widthPercent(100).padding(8, 6).gap(6).center().style(s -> s.shrink(0)).build(() -> {
            rev.get();
            ui.text(t("title")).fontSize(13);
            ui.textField(id).width(200).placeholder("local:sounds/my_sound").tooltip(t("id.tip"));
            ui.button(t("save"), this::save).primary().enabled(error.get().isEmpty());
            if (dirty.get()) ui.badge(t("unsaved")).warn();
            ui.iconButton("undo", history::undo).tooltip(t("undo")).enabled(history.canUndo());
            ui.iconButton("redo", history::redo).tooltip(t("redo")).enabled(history.canRedo());
            if (!error.get().isEmpty()) ui.text(error.get()).plain().bad().ellipsis().grow().tooltip(Paint.plain(error.get()));
            else ui.spacer();
            ui.button(t("debug"), () -> {
                SoundDebug.toggle();
                rev.update(v -> v + 1);
            }).cls(SoundDebug.on() ? "primary" : "quiet").tooltip(t("debug.tip"));
            ui.iconButton("close", this::close).tooltip(t("close"));
        });
    }

    private void files(Build ui) {
        rev.get();
        ui.row().widthPercent(100).gap(4).build(() -> {
            ui.textField(search).grow().placeholder(t("search"));
            ui.iconButton("plus", () -> guard(() -> load("local:sounds/my_sound", template()))).tooltip(t("new"));
        });
        ui.scroll().widthPercent(100).grow().gap(1).build(() -> {
            String q = search.get().toLowerCase(Locale.ROOT), space = "";
            for (String s : ids.get()) {
                if (!s.contains(q)) continue;
                String pack = s.substring(0, s.indexOf(':'));
                if (!pack.equals(space)) {
                    space = pack;
                    ui.text(pack.equals("gdynworld") ? t("builtin") : pack).key("pack " + pack).muted().fontSize(11);
                }
                ui.button(s.substring(pack.length() + 1).replaceFirst("^sounds/", ""), () -> guard(() -> want(s))).key(s).cls(s.equals(loaded) ? "primary" : "quiet").widthPercent(100);
            }
        });
        ui.text(t("drop_here")).muted().fontSize(11).widthPercent(100);
    }

    private void guard(Runnable go) {
        if (dirty.peek()) asking.set(new Ask(t("drop"), t("drop.yes"), go));
        else go.run();
    }

    private void want(String s) {
        if (!s.startsWith("gdynworld:")) {
            PacketDistributor.sendToServer(SoundFiles.Ask.of("get", s, ""));
            return;
        }
        ResourceLocation rl = ResourceLocation.parse(s);
        var r = Minecraft.getInstance().getResourceManager().getResource(rl.withPath("lordera_sounds/" + rl.getPath() + ".json"));
        if (r.isEmpty()) return;
        try (var in = r.get().open()) {
            load(s, JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject());
        } catch (IOException e) {
            Ui.toast(t("failed", Paint.plain(String.valueOf(e.getMessage()))), Ui.ToastKind.BAD);
        }
    }

    private void save() {
        String s = id.peek().trim();
        if (!s.matches("[a-z0-9_.-]+:sounds/[a-z0-9_./-]+") || s.startsWith("gdynworld:")) {
            Ui.toast(t("bad_id"), Ui.ToastKind.BAD);
            return;
        }
        Runnable go = () -> PacketDistributor.sendToServer(SoundFiles.Ask.of("save", s, GSON.toJson(doc) + "\n"));
        if (ids.peek().contains(s) && !s.equals(loaded)) asking.set(new Ask(t("overwrite", s), t("overwrite.yes"), go));
        else go.run();
    }

    // ---- 导入 ----

    private void importing(Build ui, Incoming in) {
        ui.dialog(t("import")).width(330).build(() -> {
            ui.text(in.file.getFileName().toString()).plain().muted().ellipsis().widthPercent(100);
            ui.textField(in.name).widthPercent(100).tooltip(t("import.name.tip"));
            flag(ui, "level", in.level);
            flag(ui, "loop", in.loop);
            flag(ui, "stereo", in.stereo);
            if (!in.state.get().isEmpty()) ui.text(in.state.get()).muted().widthPercent(100);
            ui.row().widthPercent(100).gap(6).build(() -> {
                ui.spacer();
                ui.button(t("cancel"), () -> incoming.set(null));
                ui.button(t("import.go"), () -> convert(in)).primary().enabled(in.state.get().isEmpty());
            });
        });
    }

    private void flag(Build ui, String key, UiState<Boolean> s) {
        ui.row().key(key).widthPercent(100).gap(6).center().build(() -> {
            ui.text(t("import." + key)).grow();
            ui.toggle(s);
        });
    }

    private void convert(Incoming in) {
        String name = in.name.peek().trim();
        if (!name.matches("[a-z0-9_.-]+:sounds/[a-z0-9_./-]+")) {
            Ui.toast(t("bad_id"), Ui.ToastKind.BAD);
            return;
        }
        in.state.set(t("import.busy"));
        boolean level = in.level.peek(), loop = in.loop.peek(), stereo = in.stereo.peek();
        Workers.background().execute(() -> {
            AudioImport.Result r = null;
            String bad = "";
            try {
                r = AudioImport.convert(in.file, stereo, level, loop ? 0.25 : 0);
                if (r.data().length > com.gaodynasty.gdynworld.internal.asset.AssetSync.MAX_SOUND_BYTES) bad = t("import.big");
            } catch (Exception e) {
                bad = "ffmpeg".equals(e.getMessage()) ? t("import.ffmpeg") : String.valueOf(e.getMessage());
            }
            var done = r;
            String why = bad;
            Minecraft.getInstance().execute(() -> {
                if (incoming.peek() != in) return;
                if (!why.isEmpty()) {
                    in.state.set("");
                    Ui.toast(why, Ui.ToastKind.BAD);
                    return;
                }
                in.state.set(t("import.sending", done.data().length / 1024, String.format(Locale.ROOT, "%.1f", done.seconds())));
                SoundFiles.send(name + done.extension(), done.data());
            });
        });
    }

    // ---- 中间：试听 ----

    private void audition(Build ui) {
        rev.get();
        if (music()) {
            ui.text(t("music.note")).widthPercent(100);
            ui.row().gap(6).build(() -> {
                ui.button(t("play"), () -> ClientSounds.music(loaded, 1, 5)).primary().enabled(!dirty.get());
                ui.button(t("stop"), () -> ClientSounds.stopMusic(10));
                MusicDef m;
                try {
                    m = MusicDef.parse(doc);
                } catch (RuntimeException e) {
                    return;
                }
                for (String s : m.sections().keySet()) ui.button(s, () -> ClientSounds.musicSection(s)).key("section " + s);
            });
            return;
        }
        ui.row().widthPercent(100).gap(6).center().build(() -> {
            ui.button(t("play"), this::play).primary().enabled(def != null);
            ui.button(t("stop"), this::silence);
            ui.canvas(p -> {
                var e = Mixer.events().stream().filter(x -> x.id.equals(TEST)).toList();
                float loud = 0;
                for (var x : e) loud = Math.max(loud, x.audible);
                p.box(0, 6, p.w, 6, 3, Paint.fade(p.muted(), 0.25f));
                if (loud > 0) p.box(0, 6, Math.min(1, loud) * p.w, 6, 3, p.accent());
            }).grow().height(18).tooltip(t("level.tip"));
        });
        slide(ui, t("distance"), t("distance.tip"), distance, 0, def == null ? 32 : def.far * 1.1);
        if (def != null) def.params.forEach((k, p) -> slide(ui, k, "", params.get(k), p.min(), p.max()));
        if (def != null) ui.canvas(p -> {
            // 多远剩几成
            float far = def.far * 1.1F, was = 0;
            for (int i = 0; i <= 48; i++) {
                float d = far * i / 48, y = (1 - def.falloff(d)) * (p.h - 16) + 2, x = p.w * i / 48;
                if (i > 0) p.line(1.5f, p.accent(), p.w * (i - 1) / 48, was, x, y);
                was = y;
            }
            float x = (float) Math.min(p.w, distance.peek() / far * p.w);
            p.line(1, p.text(), x, 0, x, p.h - 13);
            p.text("0", 1, p.h - 13, 40, 11, p.muted());
            String s = t("blocks", Widgets.number(Math.round(def.far)));
            p.text(s, p.w - Paint.width(s, 11) - 2, p.h - 13, p.w, 11, p.muted());
        }).key("falloff").widthPercent(100).height(74).tooltip(t("falloff.tip"));
    }

    private void slide(Build ui, String label, String tip, UiState<Double> s, double lo, double hi) {
        ui.row().key("slide " + label).widthPercent(100).gap(6).center().build(() -> {
            ui.text(label).width(76).ellipsis().tooltip(tip);
            ui.slider(s, lo, hi, (hi - lo) / 200).grow();
            ui.numberField(s, lo, hi, (hi - lo) / 100).width(56);
        });
    }

    // ---- 右边 ----

    private void right(Build ui) {
        rev.get();
        ui.segmented(side, List.of("props", "layer", "source"), v -> t(v)).widthPercent(100);
        if (side.get().equals("source") || music()) {
            ui.codeEditor(source, "java", List.of()).widthPercent(100).grow();
            return;
        }
        ui.scroll().key(side.get() + layer.get()).widthPercent(100).grow().gap(6).build(() -> {
            if (side.get().equals("props")) whole(ui);
            else one(ui);
        });
    }

    /** 整个声音的属性。 */
    private void whole(Build ui) {
        Consumer<Consumer<JsonObject>> at = c -> edit("whole", c);
        choice(ui, "bus", text(doc, "bus", "world"), BUSES, v -> at.accept(d -> d.addProperty("bus", v)));
        toggle(ui, "loop", doc.has("loop") && doc.get("loop").getAsBoolean(), v -> at.accept(d -> d.addProperty("loop", v)));
        toggle(ui, "travel", doc.has("travel") && doc.get("travel").getAsBoolean(), v -> at.accept(d -> d.addProperty("travel", v)));
        toggle(ui, "spatial", !doc.has("spatial") || doc.get("spatial").getAsBoolean(), v -> at.accept(d -> d.addProperty("spatial", v)));
        double near = def == null ? 2 : def.near, far = def == null ? 32 : def.far;
        number(ui, "near", near, 0.5, 64, 0.5, v -> edit("near", d -> d.add("distance", pair(v, Math.max(v + 1, far)))));
        number(ui, "far", far, 2, 400, 1, v -> edit("far", d -> d.add("distance", pair(Math.min(near, v - 1), v))));
        choice(ui, "falloff", text(doc, "falloff", "smooth"), List.of("smooth", "linear", "none"), v -> at.accept(d -> d.addProperty("falloff", v)));
        for (String k : List.of("volume", "pitch")) {
            double now = doc.get("jitter") instanceof JsonObject j && j.has(k) ? j.get(k).getAsDouble() : 0;
            number(ui, "jitter_" + k, now, 0, 0.5, 0.01, v -> edit("jitter" + k, d -> {
                if (!(d.get("jitter") instanceof JsonObject)) d.add("jitter", new JsonObject());
                d.getAsJsonObject("jitter").addProperty(k, v);
            }));
        }
        number(ui, "limit", num(doc, "limit", 8), 1, 32, 1, v -> edit("limit", d -> d.addProperty("limit", v.intValue())));
        number(ui, "cooldown", num(doc, "cooldown", 0), 0, 5, 0.05, v -> edit("cooldown", d -> d.addProperty("cooldown", v)));
        number(ui, "priority", num(doc, "priority", 50), 0, 100, 1, v -> edit("priority", d -> d.addProperty("priority", v.intValue())));
        number(ui, "loud", num(doc, "loud", 65), 30, 130, 1, v -> edit("loud", d -> d.addProperty("loud", v.intValue())));
        value(ui, "volume", doc, "", 1);
        value(ui, "pitch", doc, "", 2);
        ui.divider();
        ui.text(t("params")).muted().fontSize(11).tooltip(t("params.tip"));
        if (doc.get("params") instanceof JsonObject ps) for (String k : ps.keySet()) {
            JsonObject p = ps.getAsJsonObject(k);
            ui.row().key("param " + k).widthPercent(100).gap(4).center().build(() -> {
                ui.text(k).width(60).ellipsis();
                for (String f : List.of("min", "max", "default", "smooth")) {
                    UiState<Double> s = new UiState<>(num(p, f, f.equals("max") ? 1 : 0));
                    ui.numberField(s, -100000, 100000, 0.1).key(f).grow().tooltip(t("param." + f)).onEvent(e -> {
                        if (s.peek() != null) edit("param " + k + f, d -> d.getAsJsonObject("params").getAsJsonObject(k).addProperty(f, s.peek()));
                    });
                }
                ui.iconButton("trash", () -> edit(null, d -> d.getAsJsonObject("params").remove(k))).tooltip(t("delete"));
            });
        }
        UiState<String> name = new UiState<>("");
        ui.row().key("new param").widthPercent(100).gap(4).build(() -> {
            ui.textField(name).grow().placeholder(t("param.new"));
            ui.iconButton("plus", () -> {
                String k = name.peek().trim();
                if (!k.matches("[a-z][a-z0-9_]*")) return;
                edit(null, d -> {
                    if (!(d.get("params") instanceof JsonObject)) d.add("params", new JsonObject());
                    d.getAsJsonObject("params").add(k, JsonParser.parseString("{\"min\":0,\"max\":1,\"default\":0}"));
                });
            }).tooltip(t("param.add"));
        });
    }

    /** 选中的那一层。 */
    private void one(Build ui) {
        ui.row().widthPercent(100).gap(4).wrap().build(() -> {
            for (int i = 0; i < layers().size(); i++) {
                int n = i;
                JsonObject l = layers().get(i).getAsJsonObject();
                ui.button(l.has("name") ? l.get("name").getAsString() : String.valueOf(i + 1), () -> {
                    layer.set(n);
                    rev.update(v -> v + 1);
                }).key(i).plain().cls(n == layer.get() ? "primary" : "quiet");
            }
            ui.iconButton("plus", () -> {
                edit(null, d -> d.getAsJsonArray("layers").add(JsonParser.parseString("{\"samples\":[{\"synth\":" + SYNTHS.get("thump") + "}]}")));
                layer.set(layers().size() - 1);
            }).tooltip(t("layer.add"));
            ui.iconButton("trash", () -> edit(null, d -> d.getAsJsonArray("layers").remove((int) layer.peek()))).tooltip(t("delete")).enabled(layers().size() > 1);
        });
        JsonObject l = current();
        if (l == null) return;
        words(ui, "name", text(l, "name", ""), v -> change("name", x -> x.addProperty("name", v)));
        toggle(ui, "off", l.has("off") && l.get("off").getAsBoolean(), v -> change("off", x -> x.addProperty("off", v)));
        number(ui, "delay", num(l, "delay", 0), 0, 5, 0.01, v -> change("delay", x -> x.addProperty("delay", v)));
        value(ui, "volume", l, "layer", 1);
        value(ui, "pitch", l, "layer", 2);
        value(ui, "high", l, "layer", 1);
        ui.divider();
        ui.text(t("samples")).muted().fontSize(11).tooltip(t("samples.tip"));
        JsonArray all = samples(l);
        for (int i = 0; i < all.size(); i++) sample(ui, all.get(i), i);
        ui.row().key("add sample").widthPercent(100).gap(4).build(() -> {
            ui.button(t("sample.add"), () -> change(null, x -> samples(x).add("minecraft:block.anvil.land"))).grow();
            ui.button(t("synth.add"), () -> change(null, x -> samples(x).add(JsonParser.parseString("{\"synth\":" + SYNTHS.get("beep") + "}")))).grow();
        });
    }

    private void sample(Build ui, JsonElement e, int i) {
        JsonObject o = e instanceof JsonObject x ? x : null;
        JsonElement synth = o == null ? null : o.get("synth");
        ui.row().key("sample " + i).widthPercent(100).gap(4).center().build(() -> {
            if (synth == null) {
                UiState<String> s = new UiState<>(o == null ? e.getAsString() : text(o, "sound", ""));
                ui.textField(s).grow().onEvent(k -> put(i, "sound", new JsonPrimitive(s.peek())));
            } else {
                UiState<String> s = new UiState<>("");
                ui.text(t("synth")).grow();
                ui.dropdown(s, List.copyOf(SYNTHS.keySet()), v -> v.isEmpty() ? t("synth.preset") : t("synth." + v)).width(110).onEvent(k -> {
                    if (!s.peek().isEmpty()) put(i, "synth", JsonParser.parseString(SYNTHS.get(s.peek())));
                });
            }
            ui.iconButton("trash", () -> change(null, l -> samples(l).remove(i))).tooltip(t("delete"));
        });
        for (String k : List.of("volume", "pitch")) number(ui, "sample_" + k, i, o == null ? 1 : num(o, k, 1), k.equals("pitch") ? 0.25 : 0, 2, 0.01, v -> put(i, k, new JsonPrimitive(v)));
        if (synth == null) return;
        JsonArray voices = synth instanceof JsonArray a ? a : null;
        int count = voices == null ? 1 : voices.size();
        for (int n = 0; n < count; n++) voice(ui, i, n, voices == null ? synth.getAsJsonObject() : voices.get(n).getAsJsonObject());
        ui.button(t("synth.voice"), () -> change(null, l -> {
            JsonObject s = samples(l).get(i).getAsJsonObject();
            JsonArray a = s.get("synth") instanceof JsonArray old ? old : new JsonArray();
            if (a.isEmpty()) a.add(s.get("synth"));
            a.add(JsonParser.parseString(SYNTHS.get("thump")));
            s.add("synth", a);
        })).key("voice add " + i).widthPercent(100);
    }

    private void voice(Build ui, int i, int n, JsonObject v) {
        String key = i + "." + n;
        ui.row().key("wave " + key).widthPercent(100).gap(6).center().build(() -> {
            UiState<String> s = new UiState<>(text(v, "wave", "sine"));
            ui.text(t("synth.wave")).width(84);
            ui.dropdown(s, WAVES, w -> t("wave." + w)).grow().onEvent(e -> putVoice(i, n, "wave", new JsonPrimitive(s.peek())));
        });
        boolean noise = List.of("noise", "rumble").contains(text(v, "wave", "sine"));
        double freq = num(v, "freq", 440), cut = num(v, "cutoff", 20000);
        Object[][] all = {{"freq", 440.0, 20.0, 6000.0, 1.0}, {"to", freq, 20.0, 6000.0, 1.0}, {"seconds", 0.3, 0.02, 6.0, 0.01}, {"start", 0.0, 0.0, 4.0, 0.01}, {"volume", 0.7, 0.0, 1.0, 0.01}, {"attack", 0.005, 0.0, 2.0, 0.005},
                {"hold", 0.0, 0.0, 4.0, 0.01}, {"curve", 4.0, 0.5, 10.0, 0.1}, {"cutoff", 20000.0, 40.0, 20000.0, 10.0}, {"cutoffTo", cut, 40.0, 20000.0, 10.0}, {"low", 0.0, 0.0, 4000.0, 10.0}, {"ring", 0.0, 0.0, 0.97, 0.01},
                {"vibrato", 0.0, 0.0, 30.0, 0.1}, {"vibratoDepth", 0.0, 0.0, 1.0, 0.01}, {"fm", 0.0, 0.0, 8.0, 0.1}, {"fmDepth", 0.0, 0.0, 4.0, 0.05}, {"drive", 0.0, 0.0, 1.0, 0.01}, {"crush", 0.0, 0.0, 40.0, 1.0}};
        for (Object[] f : all) {
            String k = (String) f[0];
            if (noise && List.of("freq", "to", "vibrato", "vibratoDepth", "fm", "fmDepth").contains(k)) continue;
            number(ui, "synth_" + k, key, num(v, k, (double) f[1]), (double) f[2], (double) f[3], (double) f[4], x -> putVoice(i, n, k, new JsonPrimitive(x)));
        }
        toggle(ui, "synth_loop", key, v.has("loop") && v.get("loop").getAsBoolean(), x -> putVoice(i, n, "loop", new JsonPrimitive(x)));
        ui.divider().key("voice end " + key);
    }

    private void put(int i, String key, JsonElement v) {
        change("sample" + i + key, l -> {
            JsonArray a = samples(l);
            if (!(a.get(i) instanceof JsonObject)) {
                JsonObject o = new JsonObject();
                o.add("sound", a.get(i));
                a.set(i, o);
            }
            a.get(i).getAsJsonObject().add(key, v);
        });
    }

    private void putVoice(int i, int n, String key, JsonElement v) {
        change("voice" + i + "." + n + key, l -> {
            JsonElement s = samples(l).get(i).getAsJsonObject().get("synth");
            (s instanceof JsonArray a ? a.get(n) : s).getAsJsonObject().add(key, v);
        });
    }

    // ---- 会跟着参数变的值 ----

    /** 固定的一个数，或者跟着某个参数走的曲线。乘了好几条曲线的在源码里改。 */
    private void value(Build ui, String name, JsonObject from, String where, double top) {
        JsonElement e = from.get(name);
        if (e instanceof JsonArray) {
            words(ui, name, t("many"), v -> {});
            return;
        }
        List<String> by = new ArrayList<>(List.of("", "distance", "time"));
        if (def != null) by.addAll(1, def.params.keySet());
        JsonObject c = e instanceof JsonObject o ? o : null;
        String now = c == null ? "" : text(c, "by", "");
        if (!by.contains(now)) by.add(now);
        Consumer<Consumer<JsonObject>> at = where.isEmpty() ? x -> edit(name, x) : x -> change(name, x);
        ui.row().key("by " + name).widthPercent(100).gap(6).center().build(() -> {
            UiState<String> s = new UiState<>(now);
            ui.text(t("f." + name)).width(84).ellipsis().tooltip(t("value.tip"));
            ui.dropdown(s, by, v -> v.isEmpty() ? t("fixed") : v.equals("distance") || v.equals("time") ? t("by." + v) : v).width(86).onEvent(x -> {
                if (s.peek().equals(now)) return;
                at.accept(l -> {
                    if (s.peek().isEmpty()) {
                        l.addProperty(name, 1);
                        return;
                    }
                    double[] r = reach(s.peek());
                    JsonObject o = new JsonObject();
                    o.addProperty("by", s.peek());
                    JsonArray a = new JsonArray();
                    boolean down = s.peek().equals("distance");
                    a.add(pair(r[0], down ? 1 : name.equals("pitch") ? 0.8 : 0));
                    a.add(pair(r[1], down ? 0 : name.equals("pitch") ? 1.4 : 1));
                    o.add("curve", a);
                    l.add(name, o);
                });
            });
            if (c == null) {
                UiState<Double> v = new UiState<>(e == null ? 1.0 : e.getAsDouble());
                ui.slider(v, 0, top, 0.01).grow().onEvent(x -> {
                    if (v.peek() != null) at.accept(l -> l.addProperty(name, round(v.peek())));
                });
            }
        });
        if (c == null || !(c.get("curve") instanceof JsonArray a)) return;
        double[] r = reach(now);
        List<Curve.Point> pts = new ArrayList<>();
        for (JsonElement k : a) pts.add(new Curve.Point((float) Math.clamp((k.getAsJsonArray().get(0).getAsDouble() - r[0]) / (r[1] - r[0]), 0, 1), (float) Math.clamp(k.getAsJsonArray().get(1).getAsDouble() / top, 0, 1)));
        String key = where + "/" + name;
        UiState<Curve> s = curves.computeIfAbsent(key, k -> new UiState<>(new Curve(pts)));
        shownCurves.putIfAbsent(key, s.peek());
        ui.curveEditor(s).key("curve " + name).widthPercent(100).height(72).tooltip(t("curve.tip", now, Widgets.number(r[0]), Widgets.number(r[1]), Widgets.number(top)));
    }

    /** 横轴从多少到多少。 */
    private double[] reach(String by) {
        if (by.equals("distance")) return new double[]{0, def == null ? 32 : def.far};
        if (by.equals("time")) return new double[]{0, 4};
        var p = def == null ? null : def.params.get(by);
        return p == null || p.max() <= p.min() ? new double[]{0, 1} : new double[]{p.min(), p.max()};
    }

    private void writeCurve(String key, Curve c) {
        shownCurves.put(key, c);
        boolean inLayer = key.startsWith("layer/");
        String name = key.substring(key.indexOf('/') + 1);
        double top = name.equals("pitch") ? 2 : 1;
        Consumer<JsonObject> write = l -> {
            if (!(l.get(name) instanceof JsonObject o)) return;
            double[] r = reach(text(o, "by", ""));
            JsonArray a = new JsonArray();
            for (var p : c.points()) a.add(pair(round(r[0] + p.t() * (r[1] - r[0])), round(p.v() * top)));
            o.add("curve", a);
        };
        if (inLayer) change("curve " + name, write);
        else edit("curve " + name, write);
    }

    // ---- 小零件 ----

    private void row(Build ui, String key, Object at, Consumer<Build> what) {
        ui.row().key("row " + key + at).widthPercent(100).gap(6).center().build(() -> {
            String tip = "gui.lordera_creation.sound.f." + key + ".tip";
            var l = ui.text(t("f." + key)).width(84).ellipsis();
            if (I18n.exists(tip)) l.tooltip(I18n.get(tip));
            what.accept(ui);
        });
    }

    private void number(Build ui, String key, double now, double lo, double hi, double step, Consumer<Double> set) { number(ui, key, "", now, lo, hi, step, set); }

    private void number(Build ui, String key, Object at, double now, double lo, double hi, double step, Consumer<Double> set) {
        row(ui, key, at, u -> {
            UiState<Double> s = new UiState<>(now);
            Runnable sync = () -> {
                if (s.peek() != null) set.accept(round(s.peek()));
            };
            u.slider(s, Math.min(lo, now), Math.max(hi, now), step).grow().onEvent(e -> sync.run());
            u.numberField(s, Math.min(lo, now), Math.max(hi, now), step).width(58).onEvent(e -> sync.run());
        });
    }

    private void toggle(Build ui, String key, boolean now, Consumer<Boolean> set) { toggle(ui, key, "", now, set); }

    private void toggle(Build ui, String key, Object at, boolean now, Consumer<Boolean> set) {
        row(ui, key, at, u -> {
            UiState<Boolean> s = new UiState<>(now);
            u.toggle(s).onEvent(e -> set.accept(s.peek()));
        });
    }

    private void choice(Build ui, String key, String now, List<String> all, Consumer<String> set) {
        row(ui, key, "", u -> {
            UiState<String> s = new UiState<>(now);
            u.dropdown(s, all, v -> t(key + "." + v)).grow().onEvent(e -> set.accept(s.peek()));
        });
    }

    private void words(Build ui, String key, String now, Consumer<String> set) {
        row(ui, key, "", u -> {
            UiState<String> s = new UiState<>(now);
            u.textField(s).grow().onEvent(e -> set.accept(s.peek()));
        });
    }

    private static double num(JsonObject o, String key, double def) { return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsDouble() : def; }

    private static String text(JsonObject o, String key, String def) { return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def; }

    private static double round(double v) { return Math.round(v * 1000) / 1000.0; }

    private static JsonArray pair(double a, double b) {
        JsonArray k = new JsonArray();
        k.add(round(a));
        k.add(round(b));
        return k;
    }
}
