package com.gaodynasty.lordera.creation.vfx;

import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Curve;
import com.gaodynasty.gdynworld.api.ui.EditHistory;
import com.gaodynasty.gdynworld.api.ui.Field;
import com.gaodynasty.gdynworld.api.ui.Gradient;
import com.gaodynasty.gdynworld.api.ui.Paint;
import com.gaodynasty.gdynworld.api.ui.Pointer;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiCommand;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.api.ui.Widgets;
import com.gaodynasty.gdynworld.internal.client.fx.emitter.EmitterFx;
import com.gaodynasty.gdynworld.internal.fx.VfxDefs;
import com.gaodynasty.gdynworld.internal.fx.VfxExpr;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/** 组合特效的可视化编辑器：左边特效和层，右边属性和源码，下面时间轴，中间就是游戏里的真画面。改一下马上看见。 */
public final class VfxEditor extends View {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final List<String> PRESETS = List.of("fire", "smoke", "sparks", "explosion", "magic", "shield", "heal", "poison", "snow", "leaves", "energy_trail", "teleport", "slam", "blood", "dust");
    private static final float LEFT = 190, RIGHT = 290, LABEL = 96, ROW = 18, HEAD = 18;

    /** 没保存就关掉，再打开还在。 */
    private static JsonObject draft;
    private static String draftId = "local:my_effect";
    private static boolean draftDirty;

    private JsonObject doc = draft != null ? draft : template("sparks");
    private final UiState<String> id = state(draftId), search = state(""), side = state("props"), source = state(""), error = state("");
    private final UiState<List<String>> ids = state(List.of());
    private final UiState<Integer> layer = state(0), solo = state(-1), rev = state(0), stop = state(0), stopColor = state(0xFFFFFFFF);
    private final UiState<Boolean> dirty = state(draftDirty), playing = state(true);
    private final UiState<Double> speed = state(1.0);
    /** 要先问一句才做的事。 */
    private final UiState<Ask> asking = state(null);
    private final UiState<Curve> curve = state(new Curve(List.of(new Curve.Point(0, 1), new Curve.Point(1, 1))));
    private final UiState<Gradient> gradient = state(new Gradient(List.of(new Gradient.Stop(0, -1), new Gradient.Stop(1, -1))));
    private Curve shownCurve;
    private Gradient shownGradient;
    private int shownColor;
    private String shownSource = "";
    private final EditHistory history = new EditHistory();
    private VfxPreview preview;
    private String loaded = draftId;
    private float dragX, dragY;
    private int dragging = -1, part;
    private double grab, grabDelay, grabSeconds;

    private record Ask(String text, String yes, Runnable run) {}

    public static void open() { Ui.open(new VfxEditor()); }

    @EventBusSubscriber(modid = "lordera_creation", value = Dist.CLIENT)
    static final class Command {
        @SubscribeEvent
        static void register(RegisterClientCommandsEvent event) {
            event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera_creation").then(net.minecraft.commands.Commands.literal("vfx").executes(c -> {
                Minecraft.getInstance().tell(VfxEditor::open);
                return 1;
            })));
        }
    }

    private static String t(String key, Object... args) { return I18n.get("gui.lordera_creation.vfx." + key, args); }

    // ---- 生命周期 ----

    @Override
    protected boolean seesWorld() { return true; }

    @Override
    protected EditHistory history() { return history; }

    /** 四周的面板；中间不盖东西，直接看见游戏。 */
    @Override
    protected String stylesheet() { return ".side { background: var(--surface); border-color: var(--line); border-width: 1px; }"; }

    @Override
    protected void onMount() {
        preview = new VfxPreview();
        refresh();
        PacketDistributor.sendToServer(new VfxFiles.Ask("list", "", ""));
    }

    @Override
    protected void onUnmount() {
        draft = doc;
        draftId = id.peek();
        draftDirty = dirty.peek();
        if (preview != null) preview.close();
        preview = null;
    }

    @Override
    protected void onTick() {
        if (preview == null) return;
        preview.tick();
        if (playing.peek() != preview.playing) playing.set(preview.playing);
        if (!curve.peek().equals(shownCurve)) writeCurve();
        if (!gradient.peek().equals(shownGradient)) writeGradient();
        if (stopColor.peek() != shownColor) writeStop();
        if (!source.peek().equals(shownSource)) writeSource();
    }

    static void receive(VfxFiles.Answer a) {
        if (!(Minecraft.getInstance().screen instanceof com.gaodynasty.gdynworld.internal.client.uikit.UiScreen s && s.view() instanceof VfxEditor e)) return;
        if (a.what().equals("list")) e.ids.set(List.copyOf(a.lines()));
        else if (!a.error().isEmpty()) Ui.toast(a.error().equals("denied") ? t("denied") : t("failed", Paint.plain(a.error())), Ui.ToastKind.BAD);
        else if (a.what().equals("get")) e.load(a.id(), JsonParser.parseString(a.lines().getFirst()).getAsJsonObject());
        else if (a.what().equals("save")) {
            e.loaded = a.id();
            e.dirty.set(false);
            Ui.toast(t("saved", a.id()), Ui.ToastKind.GOOD);
            if (!e.ids.peek().contains(a.id())) {
                var more = new ArrayList<>(e.ids.peek());
                more.add(a.id());
                more.sort(null);
                e.ids.set(more);
            }
        }
    }

    // ---- 文档 ----

    private static JsonObject template(String what) {
        String emitter = """
                {"layers": [{"emitter": {"rate": 40, "life": [0.6, 1.2], "shape": {"type": "cone", "angle": 20, "radius": 0.2}, "speed": [2, 3], "gravity": -3,
                "size": {"curve": [[0, 0.4], [0.3, 1], [1, 0]], "scale": [0.1, 0.16]}, "color": {"gradient": [[0, "#FFF2C0"], [0.4, "#FF8A30"], [1, "#30201000"]]}, "blend": "add", "light": 1}, "y": 0.2, "seconds": 2}]}""";
        return JsonParser.parseString(emitter).getAsJsonObject();
    }

    private JsonArray layers() {
        if (!(doc.get("layers") instanceof JsonArray)) doc.add("layers", new JsonArray());
        return doc.getAsJsonArray("layers");
    }

    private JsonObject at(int i) { return i >= 0 && i < layers().size() && layers().get(i).isJsonObject() ? layers().get(i).getAsJsonObject() : null; }
    private JsonObject current() { return at(layer.peek()); }

    /** 改一处：记一条撤销，马上重放。同一处接着改算一次。 */
    private void edit(String label, String key, Consumer<JsonObject> change) {
        JsonObject before = doc, after = doc.deepCopy();
        change.accept(after);
        if (after.equals(before)) return;
        history.execute(new EditHistory.ValueEdit<>(label, key, before, after, d -> {
            doc = d;
            dirty.set(true);
            refresh();
        }));
    }

    /** 改选中的那一层。 */
    private void change(String label, String key, Consumer<JsonObject> change) {
        int i = layer.peek();
        edit(label, i + ":" + key, d -> {
            if (d.get("layers") instanceof JsonArray a && i < a.size()) change.accept(a.get(i).getAsJsonObject());
        });
    }

    private void load(String name, JsonObject what) {
        doc = what;
        loaded = name;
        id.set(name.startsWith("gdynworld:") ? "local:" + name.substring(10) : name);
        history.clear();
        layer.set(0);
        solo.set(-1);
        dirty.set(false);
        refresh();
        preview.seek(0);
        preview.playing = true;
    }

    /** 文档变了：检查、重放，曲线、渐变、源码这几个控件跟上。 */
    private void refresh() {
        int n = layers().size();
        if (layer.peek() >= n) layer.set(Math.max(0, n - 1));
        if (solo.peek() >= n) solo.set(-1);
        JsonObject shown = doc;
        if (solo.peek() >= 0) {
            shown = doc.deepCopy();
            for (int i = 0; i < n; i++) shown.getAsJsonArray("layers").get(i).getAsJsonObject().addProperty("off", i != solo.peek());
        }
        try {
            var def = VfxDefs.Def.parse(shown);
            error.set("");
            if (preview != null) {
                preview.total = total();
                preview.show(def);
            }
        } catch (RuntimeException e) {
            error.set(String.valueOf(e.getMessage()));   // 写到一半的先不放，画面留着上一次对的
        }
        pull();
        rev.update(v -> v + 1);
    }

    private void pull() {
        JsonObject l = current(), e = l != null && l.get("emitter") instanceof JsonObject o ? o : null;
        try {
            if (e != null && e.get("size") instanceof JsonObject s && s.get("curve") instanceof JsonArray a) {
                List<Curve.Point> p = new ArrayList<>();
                for (JsonElement k : a) p.add(new Curve.Point(k.getAsJsonArray().get(0).getAsFloat(), k.getAsJsonArray().get(1).getAsFloat()));
                curve.set(new Curve(p, s.has("smooth") && s.get("smooth").getAsBoolean()));
            }
            shownCurve = curve.peek();
            List<Gradient.Stop> stops = new ArrayList<>();
            for (JsonElement k : stops(e)) {
                JsonArray a = k.getAsJsonArray();
                stops.add(new Gradient.Stop(a.get(0).getAsFloat(), argb(a)));
            }
            gradient.set(new Gradient(stops));
        } catch (RuntimeException ignored) {
            // 源码里写到一半
        }
        shownGradient = gradient.peek();
        pickStop(Math.min(stop.peek(), gradient.peek().size() - 1));
        String text = GSON.toJson(doc);
        if (!sourceIs(text)) source.set(text);
        shownSource = source.peek();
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
            VfxDefs.Def.parse(d);
            edit(t("source"), "source", all -> {
                all.entrySet().clear();
                d.entrySet().forEach(e -> all.add(e.getKey(), e.getValue()));
            });
            error.set("");
        } catch (RuntimeException e) {
            error.set(String.valueOf(e.getMessage()));
        }
    }

    // ---- 曲线和颜色 ----

    private void writeCurve() {
        shownCurve = curve.peek();
        change(t("f.size"), "curve", l -> {
            JsonObject s = l.getAsJsonObject("emitter").getAsJsonObject("size");
            if (s == null) return;
            JsonArray a = new JsonArray();
            for (var p : shownCurve.points()) a.add(pair(round(p.t()), round(p.v())));
            s.add("curve", a);
            if (shownCurve.smooth()) s.addProperty("smooth", true);
            else s.remove("smooth");
        });
    }

    private static JsonArray pair(Number a, Number b) {
        JsonArray k = new JsonArray();
        k.add(a);
        k.add(b);
        return k;
    }

    /** 颜色统一看成渐变的一串点 {@code [时间, 颜色, 透明度]}。 */
    private static JsonArray stops(JsonObject emitter) {
        if (emitter != null && emitter.get("color") instanceof JsonObject c && c.get("gradient") instanceof JsonArray a) return a;
        JsonArray out = new JsonArray();
        JsonElement one = emitter == null ? null : emitter.get("color");
        for (int i = 0; i < 2; i++) {
            JsonArray k = new JsonArray();
            k.add(i);
            k.add(one == null ? new JsonPrimitive("#FFFFFF") : one);
            if (one == null) k.add(1 - i);
            out.add(k);
        }
        return out;
    }

    /** 写的是算式（一般就是 {@code color}，放的时候给的颜色），不是定死的。 */
    private static boolean formula(JsonElement e) { return e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() && !e.getAsString().startsWith("#"); }

    private int argb(JsonArray k) {
        float a = k.size() > 2 ? k.get(2).getAsFloat() : 1;
        JsonElement c = k.get(1);
        long rgb;
        if (formula(c)) rgb = (long) value(c, 0xFFFFFF);
        else if (c.getAsJsonPrimitive().isNumber()) rgb = c.getAsLong();
        else {
            String s = c.getAsString();
            rgb = Long.parseLong(s.substring(1), 16);
            if (s.length() == 9) {
                a *= (rgb & 255) / 255f;
                rgb >>= 8;
            }
        }
        return Math.round(Math.clamp(a, 0, 1) * 255) << 24 | (int) rgb & 0xFFFFFF;
    }

    /** 颜色没变的点留着原来的写法，算式不会被写死。 */
    private void writeGradient() {
        shownGradient = gradient.peek();
        change(t("f.color"), "color", l -> {
            JsonObject e = l.getAsJsonObject("emitter");
            if (e == null) return;
            JsonArray old = stops(e), a = new JsonArray();
            for (var s : shownGradient.stops()) {
                JsonElement same = null;
                for (JsonElement k : old) if (formula(k.getAsJsonArray().get(1)) && (argb(k.getAsJsonArray()) & 0xFFFFFF) == (s.argb() & 0xFFFFFF)) same = k.getAsJsonArray().get(1);
                JsonArray k = new JsonArray();
                k.add(round(s.t()));
                k.add(same != null ? same : new JsonPrimitive(String.format(Locale.ROOT, "#%06X", s.argb() & 0xFFFFFF)));
                if (s.argb() >>> 24 != 255) k.add(round((s.argb() >>> 24) / 255f));
                a.add(k);
            }
            JsonObject c = new JsonObject();
            c.add("gradient", a);
            e.add("color", c);
        });
    }

    private void pickStop(int i) {
        i = Math.max(0, i);
        stop.set(i);
        if (i < gradient.peek().size()) stopColor.set(gradient.peek().stops().get(i).argb());
        shownColor = stopColor.peek();
    }

    private void writeStop() {
        shownColor = stopColor.peek();
        var s = new ArrayList<>(gradient.peek().stops());
        int i = stop.peek();
        if (i < s.size()) {
            s.set(i, new Gradient.Stop(s.get(i).t(), shownColor));
            gradient.set(new Gradient(s));
        }
    }

    // ---- 数 ----

    private static double round(double v) { return Math.round(v * 1000) / 1000.0; }

    private double value(JsonElement e, double def) {
        if (e == null || !e.isJsonPrimitive()) return def;
        try {
            if (e.getAsJsonPrimitive().isNumber()) return e.getAsDouble();
            double w = preview != null && preview.onSelf ? 0.6 : 0, h = preview != null && preview.onSelf ? 1.8 : 0;
            return VfxExpr.compile(e.getAsString()).applyAsDouble(n -> preview == null ? 0 : switch (n) {
                case "radius" -> preview.radius;
                case "seconds" -> preview.seconds;
                case "color" -> preview.color;
                case "w" -> w;
                case "h" -> h;
                default -> 0;
            });
        } catch (RuntimeException x) {
            return def;
        }
    }

    private double delay(JsonObject l) { return Math.max(0, value(l.get("delay"), 0)); }
    private double seconds(JsonObject l) { return Math.max(0.05, value(l.get("seconds"), l.has("particle") || l.has("sound") ? 0.3 : 1)); }
    private static boolean loops(JsonObject l) { return l.has("loop") && l.get("loop").getAsBoolean(); }

    private double total() {
        double all = 1;
        for (int i = 0; i < layers().size(); i++) {
            JsonObject l = at(i);
            if (l == null) continue;
            double tail = 0;
            if (l.get("emitter") instanceof JsonObject e) tail = e.get("life") instanceof JsonArray a && a.size() > 1 ? value(a.get(1), 1) : value(e.get("life"), 1);
            all = Math.max(all, delay(l) + (loops(l) ? 4 : seconds(l)) + tail);
        }
        return Math.min(60, all);
    }

    // ---- 画 ----

    @Override
    protected void build(Build ui) {
        ui.stack().widthPercent(100).heightPercent(100).build(() -> {
            ui.column().widthPercent(100).heightPercent(100).build(() -> {
                top(ui);
                ui.row().widthPercent(100).grow().style(s -> s.alignItems(com.gaodynasty.gdynworld.api.ui.Style.Align.STRETCH)).build(() -> {
                    panel(ui).width(LEFT).build(() -> {
                        files(ui);
                        ui.divider();
                        layerList(ui);
                    });
                    stage(ui);
                    panel(ui).width(RIGHT).build(() -> properties(ui));
                });
                panel(ui).widthPercent(100).height(142).build(() -> timeline(ui));
            });
            Ask a = asking.get();
            if (a != null) ui.column().widthPercent(100).heightPercent(100).center().style(s -> s.justifyContent(com.gaodynasty.gdynworld.api.ui.Style.Justify.CENTER).background(0x80000000)).onClick(() -> {}).build(() ->
                    ui.dialog(t("sure")).width(300).build(() -> {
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
        });
    }

    private static Build.NodeBuilder panel(Build ui) {
        return ui.column().cls("side").padding(8).gap(6).style(s -> s.shrink(0));
    }

    private void top(Build ui) {
        ui.row().cls("side").widthPercent(100).padding(8, 6).gap(6).center().style(s -> s.shrink(0)).build(() -> {
            rev.get();
            ui.text(t("title")).fontSize(13);
            ui.textField(id).width(200).placeholder("local:my_effect").tooltip(t("id.tip"));
            ui.button(t("save"), this::save).primary().enabled(error.get().isEmpty());
            if (dirty.get()) ui.badge(t("unsaved")).warn();
            ui.iconButton("undo", history::undo).tooltip(t("undo") + (history.canUndo() ? " · " + history.nextUndoLabel() : "")).enabled(history.canUndo());
            ui.iconButton("redo", history::redo).tooltip(t("redo") + (history.canRedo() ? " · " + history.nextRedoLabel() : "")).enabled(history.canRedo());
            if (!error.get().isEmpty()) ui.text(error.get()).plain().bad().ellipsis().grow().tooltip(Paint.plain(error.get()));
            else ui.spacer();
            cost(ui);
            ui.iconButton("close", this::close).tooltip(t("close"));
        });
    }

    /** 现在多少粒子、画它们花多久；多了变黄变红。 */
    private void cost(Build ui) {
        ui.canvas(p -> {
            int n = EmitterFx.particles();
            double cpu = EmitterFx.drawMs(), card = EmitterFx.cardMs();
            int c = n > 8000 || cpu + card > 4 ? p.color("--bad") : n > 3000 || cpu + card > 1.5 ? p.color("--warn") : p.muted();
            String s = t("cost", n, String.format(Locale.ROOT, "%.2f", cpu), String.format(Locale.ROOT, "%.2f", card));
            p.text(s, p.w - Paint.width(s, 11), 3, p.w, 11, c);
            if (p.over(0, 0, p.w, p.h)) p.tip(t("cost.tip"));
        }).width(230).height(18);
    }

    private void files(Build ui) {
        ui.textField(search).widthPercent(100).placeholder(t("search"));
        ui.scroll().widthPercent(100).grow().gap(1).build(() -> {
            String q = search.get().toLowerCase(Locale.ROOT), space = "";
            for (String s : ids.get()) {
                if (!s.contains(q)) continue;
                String pack = s.substring(0, s.indexOf(':'));
                if (!pack.equals(space)) {
                    space = pack;
                    ui.text(pack.equals("gdynworld") ? t("builtin") : pack).key("pack " + pack).muted().fontSize(11);
                }
                ui.button(s.substring(pack.length() + 1), () -> want(s)).key(s).cls(s.equals(loaded) ? "primary" : "quiet").widthPercent(100);
            }
        });
    }

    private void want(String s) {
        Runnable go = () -> PacketDistributor.sendToServer(new VfxFiles.Ask("get", s, ""));
        if (dirty.peek()) asking.set(new Ask(t("drop"), t("drop.yes"), go));
        else go.run();
    }

    private void save() {
        String s = id.peek().trim();
        if (ResourceLocation.tryParse(s) == null || !s.contains(":")) {
            Ui.toast(t("bad_id"), Ui.ToastKind.BAD);
            return;
        }
        if (s.startsWith("gdynworld:")) {
            Ui.toast(t("builtin_id"), Ui.ToastKind.BAD);
            return;
        }
        Runnable go = () -> PacketDistributor.sendToServer(new VfxFiles.Ask("save", s, GSON.toJson(doc) + "\n"));
        if (ids.peek().contains(s) && !s.equals(loaded)) asking.set(new Ask(t("overwrite", s), t("overwrite.yes"), go));
        else go.run();
    }

    private static String kind(JsonObject l) {
        for (String k : List.of("emitter", "shader", "beam", "particle", "sound", "shake")) if (l.has(k)) return k;
        return "emitter";
    }

    private static String name(JsonObject l) {
        if (l.has("name")) return l.get("name").getAsString();
        String k = kind(l), what = l.has(k) && l.get(k).isJsonPrimitive() && !k.equals("shake") ? l.get(k).getAsString() : "";
        return what.isEmpty() ? t("kind." + k) : what.substring(what.indexOf(':') + 1);
    }

    private void layerList(Build ui) {
        rev.get();
        ui.row().widthPercent(100).gap(4).center().build(() -> {
            ui.text(t("layers")).grow();
            ui.iconButton("plus", this::addMenu).tooltip(t("add"));
            ui.iconButton("file", () -> edit(t("copy"), null, d -> {
                JsonArray a = d.getAsJsonArray("layers");
                if (current() != null) a.add(current().deepCopy());
            })).tooltip(t("copy")).enabled(current() != null);
            ui.iconButton("trash", () -> edit(t("delete"), null, d -> d.getAsJsonArray("layers").remove((int) layer.peek()))).tooltip(t("delete")).enabled(current() != null);
        });
        ui.scroll().widthPercent(100).height(150).gap(2).build(() -> {
            for (int i = 0; i < layers().size(); i++) {
                JsonObject l = at(i);
                if (l == null) continue;
                int n = i;
                boolean off = l.has("off") && l.get("off").getAsBoolean();
                ui.row().key(i).widthPercent(100).gap(2).center().build(() -> {
                    ui.iconButton(off ? "eye_off" : "eye", () -> edit(t("toggle"), null, d -> {
                        JsonObject x = d.getAsJsonArray("layers").get(n).getAsJsonObject();
                        if (off) x.remove("off");
                        else x.addProperty("off", true);
                    })).tooltip(t(off ? "show" : "hide"));
                    ui.button(name(l), () -> pick(n)).plain().cls(n == layer.get() ? "primary" : "quiet").grow().ellipsis().tooltip(t("kind." + kind(l)));
                    ui.button("S", () -> {
                        solo.set(solo.peek() == n ? -1 : n);
                        refresh();
                    }).cls(solo.get() == n ? "primary" : "quiet").tooltip(t("solo"));
                });
            }
        });
    }

    private void pick(int i) {
        layer.set(i);
        stop.set(0);
        pull();
        rev.update(v -> v + 1);
    }

    private void addMenu() {
        List<UiCommand> items = new ArrayList<>();
        for (String k : List.of("emitter", "shader", "beam", "particle", "sound", "shake")) items.add(new UiCommand(k, t("kind." + k), "", () -> add(k)));
        for (String p : PRESETS) items.add(new UiCommand("preset " + p, t("preset", t("preset." + p)), "", () -> want("gdynworld:" + p)));
        var m = Minecraft.getInstance();
        Ui.contextMenu(items, m.mouseHandler.xpos() * m.getWindow().getGuiScaledWidth() / m.getWindow().getScreenWidth(), m.mouseHandler.ypos() * m.getWindow().getGuiScaledHeight() / m.getWindow().getScreenHeight());
    }

    private void add(String kind) {
        String json = switch (kind) {
            case "shader" -> "{\"shader\": \"gdynworld:shockwave\", \"shape\": \"ground\", \"size\": \"radius\", \"seconds\": 0.8, \"color\": \"color\"}";
            case "beam" -> "{\"beam\": \"gdynworld:energy_beam\", \"width\": 0.3, \"from\": \"from\", \"to\": \"to\", \"seconds\": 1, \"color\": \"color\"}";
            case "particle" -> "{\"particle\": \"minecraft:flame\", \"count\": 20, \"spread\": 0.3, \"speed\": 0.05}";
            case "sound" -> "{\"sound\": \"minecraft:entity.blaze.shoot\", \"volume\": 1, \"pitch\": 1}";
            case "shake" -> "{\"shake\": true, \"size\": 8, \"seconds\": 0.4, \"strength\": 8}";
            default -> null;
        };
        JsonObject l = json != null ? JsonParser.parseString(json).getAsJsonObject() : template("").getAsJsonArray("layers").get(0).getAsJsonObject();
        edit(t("add"), null, d -> d.getAsJsonArray("layers").add(l));
        pick(layers().size() - 1);
    }

    /** 中间那块空地：拖动转镜头，滚轮远近。 */
    private void stage(Build ui) {
        ui.canvas(p -> {}).grow().heightPercent(100).onPointer(p -> {
            if (preview == null) return false;
            if (p.phase() == Pointer.Phase.WHEEL) preview.distance = Math.clamp(preview.distance * (float) Math.pow(0.88, p.wheel()), 1.5f, 48);
            else if (p.phase() == Pointer.Phase.MOVE) {
                preview.yaw += (p.x() - dragX) * 0.45f;
                preview.pitch = Math.clamp(preview.pitch + (p.y() - dragY) * 0.35f, -30, 89);
            }
            dragX = p.x();
            dragY = p.y();
            preview.aim();
            return true;
        }).onSize((w, h) -> {
            if (preview == null) return;
            var win = Minecraft.getInstance().getWindow();
            float all = w + LEFT + RIGHT, tall = all * win.getHeight() / Math.max(1, win.getWidth());
            preview.offX = (LEFT - RIGHT) / all;
            preview.offY = (tall - 142 - h - 142) / tall;
            preview.aim();
        });
    }

    // ---- 时间轴 ----

    private void timeline(Build ui) {
        ui.row().widthPercent(100).gap(4).center().build(() -> {
            boolean on = playing.get();
            ui.iconButton(on ? "pause" : "play", () -> {
                if (!preview.playing && preview.time() >= preview.total) preview.seek(0);
                preview.time();
                preview.playing = !preview.playing;
                playing.set(preview.playing);
            }).tooltip(t(on ? "pause" : "play"));
            ui.iconButton("chevron_left", () -> step(-0.05)).tooltip(t("back"));
            ui.iconButton("chevron_right", () -> step(0.05)).tooltip(t("forward"));
            ui.segmented(speed, List.of(0.25, 0.5, 1.0), v -> v == 1 ? "1×" : v + "×").width(130).onEvent(e -> {
                preview.time();
                preview.speed = speed.peek();
            });
            ui.canvas(p -> {
                if (preview != null) p.text(String.format(Locale.ROOT, "%.2f / %.2f s", Math.min(preview.time(), preview.total), preview.total), 4, 3, p.w, 11, p.muted());
            }).width(100).height(18);
            ui.spacer();
            rev.get();
            if (preview == null) return;
            choose(ui, "where", List.of("ground", "self"), preview.onSelf ? "self" : "ground", v -> preview.onSelf = v.equals("self"));
            choose(ui, "light", List.of("now", "day", "dusk", "night"), List.of("now", "day", "dusk", "night").get(preview.daylight), v -> preview.daylight = List.of("now", "day", "dusk", "night").indexOf(v));
            small(ui, "radius", preview.radius, 0.1, 32, v -> preview.radius = v);
            small(ui, "seconds", preview.seconds, 0.1, 30, v -> preview.seconds = v);
        });
        ui.scroll().widthPercent(100).grow().build(() -> {
            rev.get();
            ui.canvas(this::drawTimeline).widthPercent(100).height(HEAD + layers().size() * ROW + 4).onPointer(this::touchTimeline);
        });
    }

    private void step(double by) {
        preview.playing = false;
        preview.seek(Math.clamp(preview.time() + by, 0, preview.total));
        playing.set(false);
    }

    private void choose(Build ui, String key, List<String> all, String now, Consumer<String> set) {
        UiState<String> s = new UiState<>(now);
        ui.dropdown(s, all, v -> t(key + "." + v)).key(key).width(84).tooltip(t(key)).onEvent(e -> {
            if (s.peek().equals(now)) return;
            set.accept(s.peek());
            preview.aim();
            refresh();
        });
    }

    private void small(Build ui, String key, double now, double min, double max, Consumer<Double> set) {
        UiState<Double> s = new UiState<>(now);
        ui.text(key).key(key + " label").muted().fontSize(11).tooltip(t(key + ".tip"));
        ui.numberField(s, min, max, 0.1).key(key).width(52).onEvent(e -> {
            if (s.peek() == null || s.peek() == now) return;
            set.accept(s.peek());
            refresh();
        });
    }

    private void drawTimeline(Paint p) {
        if (preview == null) return;
        float wide = Math.max(40, p.w - LABEL - 10);
        double total = preview.total;
        double unit = total > 20 ? 5 : total > 8 ? 2 : total > 4 ? 1 : 0.5;
        for (double s = 0; s <= total + 1e-6; s += unit) {
            float x = LABEL + (float) (s / total) * wide;
            p.line(0.5f, Paint.fade(p.muted(), 0.35f), x, HEAD - 4, x, p.h);
            p.text(Widgets.number(s) + "s", x + 2, 1, 40, 11, p.muted());
        }
        for (int i = 0; i < layers().size(); i++) {
            JsonObject l = at(i);
            if (l == null) continue;
            float y = HEAD + i * ROW;
            boolean off = l.has("off") && l.get("off").getAsBoolean() || solo.peek() >= 0 && solo.peek() != i, picked = i == layer.peek();
            if (picked) p.box(0, y, p.w, ROW - 2, 3, Paint.fade(p.accent(), 0.16f));
            p.text(Paint.plain(name(l)), 4, y + 1, LABEL - 10, 11, off ? p.muted() : p.text());
            float x = LABEL + (float) (delay(l) / total) * wide, w = loops(l) ? wide - (x - LABEL) : Math.max(5, (float) (seconds(l) / total) * wide);
            int c = Widgets.tint(List.of("emitter", "shader", "beam", "particle", "sound", "shake").indexOf(kind(l)));
            p.box(x, y + 2, Math.min(w, p.w - x - 2), ROW - 6, 3, Paint.fade(c, off ? 0.25f : picked ? 1 : 0.75f));
        }
        float head = LABEL + (float) (Math.min(preview.time(), total) / total) * wide;
        p.line(1.2f, p.text(), head, HEAD - 5, head, p.h).dot(head, HEAD - 5, 3, p.text());
    }

    /** 拖层的头尾改 delay、seconds，拖中间整条挪；别处拖的是播放头。 */
    private boolean touchTimeline(Pointer p) {
        if (preview == null || p.phase() == Pointer.Phase.WHEEL) return false;
        double total = preview.total, wide = Math.max(40, p.w() - LABEL - 10), s = (p.x() - LABEL) / wide * total;
        if (p.phase() == Pointer.Phase.DOWN) {
            int i = (int) Math.floor((p.y() - HEAD) / ROW);
            JsonObject l = p.y() < HEAD ? null : at(i);
            dragging = -1;
            if (l != null) {
                pick(i);
                double from = delay(l), to = from + (loops(l) ? total : Math.max(seconds(l), 5 / wide * total)), near = 5 / wide * total;
                if (p.x() < LABEL) return true;
                if (s > from - near && s < to + near) {
                    dragging = i;
                    part = Math.abs(s - to) < near && !loops(l) ? 2 : Math.abs(s - from) < near ? 0 : 1;
                    grab = s;
                    grabDelay = from;
                    grabSeconds = seconds(l);
                    return true;
                }
            }
        }
        if (p.phase() == Pointer.Phase.UP) {
            dragging = -1;
            return true;
        }
        if (dragging < 0) {
            preview.playing = false;
            preview.seek(Math.clamp(s, 0, total));
            return true;
        }
        double by = s - grab;
        boolean timed = !loops(at(dragging));
        change(t("timeline"), "time" + part, l -> {
            double d = part == 2 ? grabDelay : Math.clamp(grabDelay + by, 0, part == 0 && timed ? grabDelay + grabSeconds - 0.05 : 60);
            if (part != 2) {
                if (d < 0.005) l.remove("delay");
                else l.addProperty("delay", snap(d));
            }
            if (timed && part != 1) l.addProperty("seconds", snap(Math.clamp(part == 2 ? grabSeconds + by : grabSeconds + grabDelay - d, 0.05, 60)));
        });
        return true;
    }

    private static double snap(double v) { return Math.round(v * 20) / 20.0; }

    // ---- 属性 ----

    private void properties(Build ui) {
        rev.get();
        ui.segmented(side, List.of("props", "source"), v -> t(v)).widthPercent(100);
        if (side.get().equals("source")) {
            ui.codeEditor(source, "java", List.of()).widthPercent(100).grow();
            return;
        }
        JsonObject l = at(layer.get());
        if (l == null) {
            ui.emptyState("info", t("no_layer"), t("no_layer.tip"), this::addMenu, t("add"));
            return;
        }
        ui.scroll().key("props " + layer.get() + kind(l)).widthPercent(100).grow().gap(8).build(() -> {
            String k = kind(l);
            if (k.equals("emitter") && l.get("emitter") instanceof JsonObject) emitter(ui, l.getAsJsonObject("emitter"));
            else other(ui, k);
            section(ui, "place", placing(k));
        });
    }

    private void section(Build ui, String title, List<Field<?>> fields) {
        ui.text(t("s." + title)).key("s " + title).muted().fontSize(11);
        ui.column().key("f " + title).widthPercent(100).gap(4).build(() -> fields.forEach(f -> field(ui, f)));
    }

    /** 一行一个属性。数字两头是滑块和输入框；写成算式的是文字框。 */
    @SuppressWarnings("unchecked")
    private void field(Build ui, Field<?> raw) {
        ui.row().key(raw.key()).widthPercent(100).gap(6).center().build(() -> {
            var label = ui.text(raw.label()).width(84).ellipsis();
            if (!raw.hint().isEmpty()) label.tooltip(raw.hint());
            switch (raw.kind()) {
                case NUMBER -> {
                    Field<Double> f = (Field<Double>) raw;
                    UiState<Double> s = new UiState<>(f.read());
                    Runnable sync = () -> {
                        if (s.peek() != null) f.write(round(s.peek()), null);
                    };
                    ui.slider(s, f.min(), f.max(), f.step()).grow().onEvent(e -> sync.run());
                    ui.numberField(s, f.min(), f.max(), f.step()).width(58).onEvent(e -> sync.run());
                }
                case BOOL -> {
                    Field<Boolean> f = (Field<Boolean>) raw;
                    UiState<Boolean> s = new UiState<>(f.read());
                    ui.toggle(s).onEvent(e -> f.write(s.peek(), null));
                }
                case TEXT -> {
                    Field<String> f = (Field<String>) raw;
                    UiState<String> s = new UiState<>(f.read());
                    ui.textField(s).grow().onEvent(e -> f.write(s.peek(), null));
                }
                case CHOICE -> {
                    Field<Object> f = (Field<Object>) raw;
                    UiState<Object> s = new UiState<>(f.read());
                    ui.dropdown(s, f.choices(), f.choiceLabel()).grow().onEvent(e -> f.write(s.peek(), null));
                }
            }
        });
    }

    private static JsonElement get(JsonObject l, String path) {
        JsonElement e = l;
        for (String k : path.split("/")) {
            if (e instanceof JsonArray a) e = Integer.parseInt(k) < a.size() ? a.get(Integer.parseInt(k)) : null;
            else e = e instanceof JsonObject o ? o.get(k) : null;
        }
        return e;
    }

    private static void put(JsonObject l, String path, JsonElement v) {
        String[] k = path.split("/");
        JsonObject o = l;
        for (int i = 0; i < k.length - 1; i++) {
            if (!(o.get(k[i]) instanceof JsonObject)) {
                JsonObject n = new JsonObject();
                if (k[i].equals("shape") && o.has("shape")) n.add("type", o.get("shape"));   // "shape": "ring" 展开来写
                o.add(k[i], n);
            }
            o = o.getAsJsonObject(k[i]);
        }
        if (v == null) o.remove(k[k.length - 1]);
        else o.add(k[k.length - 1], v);
    }

    private static String leaf(String path) { return path.substring(path.lastIndexOf('/') + 1); }

    private Field<?> num(String path, double def, double lo, double hi, double step) { return num(t("f." + leaf(path)), path, get(current(), path), def, lo, hi, step, (l, v) -> put(l, path, v)); }

    private Field<?> num(String label, String path, JsonElement now, double def, double lo, double hi, double step, java.util.function.BiConsumer<JsonObject, JsonElement> set) {
        String key = "f." + leaf(path) + ".tip", hint = I18n.exists("gui.lordera_creation.vfx." + key) ? t(key) : "";
        if (now != null && now.isJsonPrimitive() && now.getAsJsonPrimitive().isString())
            return Field.text(label, now::getAsString, v -> change(label, path, l -> set.accept(l, parse(v)))).hint(hint + t("formula"));
        double v = value(now, def);
        return Field.number(label, () -> v, x -> change(label, path, l -> set.accept(l, new JsonPrimitive(x)))).range(Math.min(lo, v), Math.max(hi, v)).step(step).hint(hint);
    }

    /** 文字框里写回一个数就变回数字。 */
    private static JsonElement parse(String s) {
        try {
            return new JsonPrimitive(Double.parseDouble(s.trim()));
        } catch (NumberFormatException e) {
            return new JsonPrimitive(s);
        }
    }

    /** 一小一大两行；两头一样就只写一个数。 */
    private List<Field<?>> range(String path, double def, double lo, double hi, double step) {
        JsonElement e = get(current(), path);
        List<Field<?>> out = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            int me = i;
            JsonElement now = e instanceof JsonArray a && a.size() > i ? a.get(i) : e;
            out.add(num(t("f." + leaf(path)) + " " + t(i == 0 ? "min" : "max"), path + "/" + i, now, def, lo, hi, step, (l, v) -> {
                JsonElement old = get(l, path), other = old instanceof JsonArray a && a.size() > 1 - me ? a.get(1 - me) : old == null || old instanceof JsonArray ? new JsonPrimitive(def) : old;
                if (Objects.equals(v, other)) {
                    put(l, path, v);
                    return;
                }
                JsonArray a = new JsonArray();
                a.add(me == 0 ? v : other);
                a.add(me == 0 ? other : v);
                put(l, path, a);
            }));
        }
        return out;
    }

    private Field<?> flag(String path) {
        JsonElement e = get(current(), path);
        boolean on = e != null && e.isJsonPrimitive() && e.getAsBoolean();
        return Field.bool(t("f." + leaf(path)), () -> on, v -> change(t("f." + leaf(path)), path, l -> put(l, path, v ? new JsonPrimitive(true) : null)));
    }

    private Field<?> pickOne(String path, String def, String... all) {
        JsonElement e = get(current(), path);
        String now = e != null && e.isJsonPrimitive() ? e.getAsString().toLowerCase(Locale.ROOT) : def, name = leaf(path);
        List<String> options = new ArrayList<>(List.of(all));
        if (!options.contains(now)) options.add(now);
        return Field.choice(t("f." + name), () -> now, v -> change(t("f." + name), path, l -> put(l, path, new JsonPrimitive(v))), options)
                .choices(options, v -> I18n.exists("gui.lordera_creation.vfx.o." + v) ? t("o." + v) : v);
    }

    private Field<?> words(String path) {
        JsonElement e = get(current(), path);
        String now = e != null && e.isJsonPrimitive() ? e.getAsString() : "";
        String key = "f." + leaf(path) + ".tip";
        return Field.text(t("f." + leaf(path)), () -> now, v -> change(t("f." + leaf(path)), path, l -> put(l, path, v.isBlank() ? null : new JsonPrimitive(v)))).hint(I18n.exists("gui.lordera_creation.vfx." + key) ? t(key) : "");
    }

    private static List<Field<?>> join(Object... parts) {
        List<Field<?>> out = new ArrayList<>();
        for (Object p : parts) {
            if (p instanceof Field<?> f) out.add(f);
            else if (p instanceof List<?> l) l.forEach(f -> out.add((Field<?>) f));
        }
        return out;
    }

    private void emitter(Build ui, JsonObject e) {
        section(ui, "amount", join(num("emitter/rate", 0, 0, 300, 1), num("emitter/burst", 0, 0, 300, 1), range("emitter/life", 1, 0.05, 8, 0.05), num("emitter/max", 300, 1, 4096, 1)));

        JsonElement shape = e.get("shape");
        String kind = shape == null ? "point" : shape.isJsonPrimitive() ? shape.getAsString() : shape.getAsJsonObject().has("type") ? shape.getAsJsonObject().get("type").getAsString() : "point";
        List<Object> out = new ArrayList<>();
        out.add(Field.choice(t("f.shape"), () -> kind, v -> change(t("f.shape"), "shape", l -> put(l, "emitter/shape/type", new JsonPrimitive(v))),
                List.of("point", "sphere", "hemisphere", "cone", "ring", "box", "line", "surface")).choices(List.of("point", "sphere", "hemisphere", "cone", "ring", "box", "line", "surface"), v -> t("o." + v)));
        if (kind.equals("cone")) out.add(num("emitter/shape/angle", 25, 0, 180, 1));
        if (List.of("sphere", "hemisphere", "cone", "ring").contains(kind)) out.add(num("emitter/shape/radius", kind.equals("cone") ? 0 : 0.5, 0, 8, 0.05));
        if (kind.equals("box")) for (int i = 0; i < 3; i++) out.add(side(i));
        if (List.of("sphere", "hemisphere", "box", "ring").contains(kind)) out.add(flag("emitter/shape/shell"));
        if (!(e.get("direction") instanceof JsonArray)) out.add(pickOne("emitter/direction", "up", "up", "down", "forward", "target"));
        section(ui, "shape", join(out.toArray()));

        section(ui, "motion", join(range("emitter/speed", 0, -10, 20, 0.1), num("emitter/gravity", 0, -30, 30, 0.5), num("emitter/drag", 0, 0, 10, 0.1), num("emitter/turbulence", 0, 0, 5, 0.05),
                pickOne("emitter/collide", "none", "none", "die", "bounce", "stop"), e.has("collide") && e.get("collide").getAsString().equalsIgnoreCase("bounce") ? num("emitter/bounce", 0.5, 0, 1, 0.05) : null,
                range("emitter/spin", 0, -720, 720, 5), flag("emitter/local")));

        boolean curved = e.get("size") instanceof JsonObject;
        section(ui, "size", join(Field.bool(t("f.curved"), () -> curved, v -> change(t("f.curved"), "curved", l -> {
            JsonObject o = l.getAsJsonObject("emitter");
            if (!v) {
                JsonElement scale = get(o, "size/scale");
                o.add("size", scale == null ? new JsonPrimitive(0.2) : scale);
                return;
            }
            JsonObject s = new JsonObject();
            JsonArray keys = new JsonArray();
            keys.add(pair(0, 1));
            keys.add(pair(1, 0));
            s.add("curve", keys);
            s.add("scale", o.has("size") ? o.get("size") : new JsonPrimitive(0.2));
            o.add("size", s);
        })), curved ? range("emitter/size/scale", 1, 0, 3, 0.01) : range("emitter/size", 0.2, 0, 3, 0.01)));
        if (curved) {
            ui.curveEditor(curve).key("curve").widthPercent(100).height(96).tooltip(t("curve.tip"));
            Widgets.curvePresets(ui, curve).key("curve presets").widthPercent(100);
        }

        ui.text(t("s.color")).key("s color").muted().fontSize(11);
        ui.gradientEditor(gradient).key("gradient").widthPercent(100).height(40).tooltip(t("gradient.tip"));
        JsonArray stops = stops(e);
        ui.row().key("stops").widthPercent(100).gap(4).wrap().center().build(() -> {
            var all = gradient.peek().stops();
            for (int i = 0; i < all.size(); i++) {
                int n = i;
                Widgets.swatch(ui, all.get(i).argb(), i == stop.get(), () -> {
                    pickStop(n);
                    rev.update(v -> v + 1);
                }).key(i);
            }
        });
        int at = stop.peek();
        if (at < stops.size()) {
            boolean given = formula(stops.get(at).getAsJsonArray().get(1));
            field(ui, Field.bool(t("f.given"), () -> given, v -> change(t("f.given"), "given", l -> {
                JsonObject o = l.getAsJsonObject("emitter"), c = new JsonObject();
                JsonArray a = stops(o).deepCopy();
                JsonArray k = a.get(at).getAsJsonArray();
                int now = argb(k);
                k.set(1, new JsonPrimitive(v ? "color" : String.format(Locale.ROOT, "#%06X", now & 0xFFFFFF)));
                if (k.size() < 3) k.add(round((now >>> 24) / 255f));
                else k.set(2, new JsonPrimitive(round((now >>> 24) / 255f)));
                c.add("gradient", a);
                o.add("color", c);
            })).hint(t("f.given.tip")));
            if (!given) ui.row().key("wheel").widthPercent(100).build(() -> Widgets.colorWheel(ui, stopColor, null));
        }

        JsonElement trail = e.get("trail");
        boolean tail = trail != null && !trail.isJsonNull() && (!trail.isJsonPrimitive() || trail.getAsBoolean());
        section(ui, "look", join(pickOne("emitter/render", "billboard", "billboard", "stretch", "flat", "mesh"), pickOne("emitter/blend", "alpha", "alpha", "add"), num("emitter/light", 0, 0, 1, 0.05), flag("emitter/soft"),
                words("emitter/texture"), Field.bool(t("f.trail"), () -> tail, v -> change(t("f.trail"), "trail", l -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("seconds", 0.25);
                    o.addProperty("width", 0.5);
                    put(l, "emitter/trail", v ? o : null);
                })), tail && trail.isJsonObject() ? num(t("f.trail.seconds"), "emitter/trail/seconds", get(trail.getAsJsonObject(), "seconds"), 0.25, 0, 2, 0.01, (l, v) -> put(l, "emitter/trail/seconds", v)) : null,
                tail && trail.isJsonObject() ? num(t("f.trail.width"), "emitter/trail/width", get(trail.getAsJsonObject(), "width"), 0.5, 0, 2, 0.05, (l, v) -> put(l, "emitter/trail/width", v)) : null));
    }

    private Field<?> side(int i) {
        JsonElement size = get(current(), "emitter/shape/size"), now = size instanceof JsonArray a && a.size() > i ? a.get(i) : size;
        return num(t("f.box") + " " + "XYZ".charAt(i), "emitter/shape/size/" + i, now, 1, 0, 16, 0.1, (l, v) -> {
            JsonElement old = get(l, "emitter/shape/size");
            JsonArray a = new JsonArray();
            for (int k = 0; k < 3; k++) a.add(k == i ? v : old instanceof JsonArray b && b.size() > k ? b.get(k) : old == null || old instanceof JsonArray ? new JsonPrimitive(1) : old);
            put(l, "emitter/shape/size", a);
        });
    }

    private void other(Build ui, String kind) {
        section(ui, "main", switch (kind) {
            case "shader" -> join(words("shader"), pickOne("shape", "billboard", "billboard", "ground", "screen"), num("size", 1, 0, 32, 0.1), words("color"), params());
            case "beam" -> join(words("beam"), num("width", 1, 0, 8, 0.05), pickOne("from", "self", "self", "target", "from", "to", "pos"), pickOne("to", "target", "self", "target", "from", "to", "pos"), words("color"), params());
            case "particle" -> join(get(current(), "particle") instanceof JsonObject ? null : words("particle"), num("count", 1, 0, 500, 1), get(current(), "spread") instanceof JsonArray ? null : num("spread", 0, 0, 8, 0.05), num("speed", 0, 0, 2, 0.01));
            case "sound" -> join(words("sound"), num("volume", 1, 0, 4, 0.05), num("pitch", 1, 0.5, 2, 0.05));
            default -> join(num("size", 1, 0, 64, 0.5), num("strength", 10, 0, 60, 1));
        });
    }

    private List<Field<?>> params() {
        List<Field<?>> out = new ArrayList<>();
        if (get(current(), "params") instanceof JsonArray a) for (int i = 0; i < Math.min(4, a.size()); i++) {
            int n = i;
            out.add(num(t("f.param", i + 1), "params/" + i, a.get(i), 0, 0, 10, 0.1, (l, v) -> l.getAsJsonArray("params").set(n, v)));
        }
        return out;
    }

    private List<Field<?>> placing(String kind) {
        return join(words("name"), kind.equals("beam") ? null : pickOne("at", "self", "self", "target", "from", "to", "pos"), num("y", 0, -4, 12, 0.05), kind.equals("beam") ? null : num("forward", 0, -4, 12, 0.05),
                num("delay", 0, 0, 10, 0.05), kind.equals("particle") ? null : num("seconds", 1, 0.05, 20, 0.05), kind.equals("beam") ? null : flag("follow"), kind.equals("particle") || kind.equals("shake") ? null : flag("loop"));
    }
}
