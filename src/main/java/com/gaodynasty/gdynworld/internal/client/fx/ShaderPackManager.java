package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.api.render.RenderSupport;
import com.gaodynasty.gdynworld.api.render.ShaderPacks;
import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;
import net.neoforged.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** 光影包管理：依赖、顺序、能力、预设、失败回滚。重新判定只在登记、启停、换预设和渲染所有权变了时做。 */
public final class ShaderPackManager {
    private ShaderPackManager() {}

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Def> DEFS = new LinkedHashMap<>();
    private static final Set<String> DISABLED = new HashSet<>();
    private static final Map<String, String> PRESETS = new HashMap<>();
    private static boolean loaded, evaluating;

    public static ShaderPacks.Builder define(String id) {
        return new BuilderImpl(id, ScriptOwner.caller());
    }

    public static void enable(String id, boolean on) {
        load();
        if (on ? DISABLED.remove(id) : DISABLED.add(id)) {
            save();
            reevaluate();
        }
    }

    public static void preset(String id, String preset) {
        load();
        Def d = DEFS.get(id);
        if (d != null && !d.presets.isEmpty() && !d.presets.contains(preset)) throw new IllegalArgumentException("unknown preset " + preset);
        PRESETS.put(id, preset);
        save();
        if (d != null && d.state == ShaderPacks.State.ACTIVE) {
            deactivate(d, null);
            reevaluate();
        }
    }

    public static ShaderPacks.State state(String id) {
        Def d = DEFS.get(id);
        return d == null ? ShaderPacks.State.DISABLED : d.state;
    }

    @Nullable
    public static String reason(String id) {
        Def d = DEFS.get(id);
        return d == null ? "unknown" : d.reason;
    }

    public static List<String> ids() { return List.copyOf(DEFS.keySet()); }

    /** 按依赖和顺序重新判定：该撤的先撤（依赖它的一起），能装的按拓扑序装。 */
    public static void reevaluate() {
        if (evaluating || DEFS.isEmpty()) return;
        evaluating = true;
        try {
            load();
            List<Def> order = order();
            // 先撤：条件不满足的，以及依赖链上被撤的
            boolean changed = true;
            while (changed) {
                changed = false;
                for (Def d : order) {
                    if (d.state != ShaderPacks.State.ACTIVE) continue;
                    String why = blocked(d);
                    if (why != null) {
                        deactivate(d, why);
                        changed = true;
                    }
                }
            }
            for (Def d : order) {
                if (d.state == ShaderPacks.State.ACTIVE || d.state == ShaderPacks.State.FAILED) continue;
                String why = blocked(d);
                if (why != null) {
                    d.state = why.equals("disabled") ? ShaderPacks.State.DISABLED : ShaderPacks.State.WAITING;
                    d.reason = why;
                    continue;
                }
                activate(d);
            }
        } finally {
            evaluating = false;
        }
    }

    @Nullable
    private static String blocked(Def d) {
        if (DISABLED.contains(d.id)) return "disabled";
        for (String n : d.needs) {
            Def o = DEFS.get(n);
            if (o == null || o.state != ShaderPacks.State.ACTIVE) return "needs:" + n;
        }
        for (var f : d.requires) {
            var reasons = RenderSupport.reasons(f);
            if (!reasons.isEmpty()) return reasons.get(0);
        }
        return null;
    }

    private static void activate(Def d) {
        String preset = PRESETS.getOrDefault(d.id, d.presets.isEmpty() ? "default" : d.presets.get(0));
        if (!d.presets.isEmpty() && !d.presets.contains(preset)) preset = d.presets.get(0);
        String chosen = preset;
        d.teardown.clear();
        var ctx = new ShaderPacks.Context() {
            @Override public String id() { return d.id; }
            @Override public String preset() { return chosen; }
            @Override public void onTeardown(Runnable r) { d.teardown.add(r); }
        };
        try {
            d.pack.setup(ctx);
            d.state = ShaderPacks.State.ACTIVE;
            d.reason = null;
            LOGGER.info("Shader pack {} active (preset {})", d.id, chosen);
        } catch (Throwable t) {
            LOGGER.error("Shader pack {} failed to set up; rolled back", d.id, t);
            release(d);
            d.state = ShaderPacks.State.FAILED;
            d.reason = "failed:" + t;
        }
    }

    private static void deactivate(Def d, @Nullable String why) {
        release(d);
        d.state = why == null ? ShaderPacks.State.WAITING : why.equals("disabled") ? ShaderPacks.State.DISABLED : ShaderPacks.State.WAITING;
        d.reason = why;
        LOGGER.info("Shader pack {} removed ({})", d.id, why == null ? "reinstall" : why);
    }

    /** 撤掉这个脚本登记的全部渲染内容，作废历史。 */
    private static void release(Def d) {
        for (Runnable r : List.copyOf(d.teardown)) {
            try {
                r.run();
            } catch (Throwable t) {
                LOGGER.error("Shader pack {} teardown failed", d.id, t);
            }
        }
        d.teardown.clear();
        Class<?> owner = d.owner;
        com.gaodynasty.gdynworld.api.render.RenderHooks.purgeResources(c -> c == owner);
        RenderFrame.ownershipChanged();
    }

    /** 拓扑序：needs 和 after 都算先后，环按登记顺序断开。 */
    private static List<Def> order() {
        List<Def> out = new ArrayList<>();
        Set<String> done = new HashSet<>(), visiting = new HashSet<>();
        for (Def d : DEFS.values()) visit(d, out, done, visiting);
        return out;
    }

    private static void visit(Def d, List<Def> out, Set<String> done, Set<String> visiting) {
        if (done.contains(d.id) || !visiting.add(d.id)) return;
        for (String n : d.needs) if (DEFS.get(n) != null) visit(DEFS.get(n), out, done, visiting);
        for (String n : d.after) if (DEFS.get(n) != null) visit(DEFS.get(n), out, done, visiting);
        visiting.remove(d.id);
        done.add(d.id);
        out.add(d);
    }

    /** 脚本被换掉：它的包整个移除（渲染内容由 RenderHooks.purge 统一撤），依赖它的重新判定。 */
    public static void purge(Predicate<Class<?>> stale) {
        boolean removed = false;
        for (var it = DEFS.values().iterator(); it.hasNext(); ) {
            Def d = it.next();
            if (!ScriptOwner.stale(stale, d.owner)) continue;
            for (Runnable r : d.teardown) {
                try { r.run(); } catch (Throwable t) { LOGGER.error("Shader pack {} teardown failed", d.id, t); }
            }
            it.remove();
            removed = true;
        }
        if (removed) {
            RenderFrame.ownershipChanged();
            reevaluateLater();
        }
    }

    public static void clear() {
        for (Def d : DEFS.values()) for (Runnable r : d.teardown) {
            try { r.run(); } catch (Throwable t) { LOGGER.error("Shader pack {} teardown failed", d.id, t); }
        }
        DEFS.clear();
    }

    private static void reevaluateLater() {
        com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(ShaderPackManager::reevaluate);
    }

    // ---- 本机记录 ----

    private static Path file() { return FMLPaths.CONFIGDIR.get().resolve("gdynworld-shaderpacks.json"); }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            JsonObject o = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            if (o.has("disabled")) for (var e : o.getAsJsonArray("disabled")) DISABLED.add(e.getAsString());
            if (o.has("presets")) for (var e : o.getAsJsonObject("presets").entrySet()) PRESETS.put(e.getKey(), e.getValue().getAsString());
        } catch (Exception e) {
            LOGGER.warn("Could not read {}", file(), e);
        }
    }

    private static void save() {
        JsonObject o = new JsonObject();
        JsonArray off = new JsonArray();
        DISABLED.stream().sorted().forEach(off::add);
        o.add("disabled", off);
        JsonObject p = new JsonObject();
        PRESETS.forEach(p::addProperty);
        o.add("presets", p);
        try {
            Files.writeString(file(), o.toString());
        } catch (Exception e) {
            LOGGER.warn("Could not write {}", file(), e);
        }
    }

    private static final class Def {
        final String id;
        final Class<?> owner;
        final List<RenderSupport.Feature> requires;
        final List<String> needs, after, presets;
        final ShaderPacks.Pack pack;
        final List<Runnable> teardown = new ArrayList<>();
        ShaderPacks.State state = ShaderPacks.State.WAITING;
        @Nullable String reason;

        Def(BuilderImpl b) {
            id = b.id;
            owner = b.owner;
            requires = List.copyOf(b.requires);
            needs = List.copyOf(b.needs);
            after = List.copyOf(b.after);
            presets = List.copyOf(b.presets);
            pack = b.pack;
        }
    }

    private static final class BuilderImpl implements ShaderPacks.Builder {
        final String id;
        final Class<?> owner;
        final List<RenderSupport.Feature> requires = new ArrayList<>();
        final List<String> needs = new ArrayList<>(), after = new ArrayList<>(), presets = new ArrayList<>();
        ShaderPacks.Pack pack;

        BuilderImpl(String id, Class<?> owner) {
            this.id = id;
            this.owner = owner;
        }

        @Override public ShaderPacks.Builder requires(RenderSupport.Feature... f) { requires.addAll(List.of(f)); return this; }
        @Override public ShaderPacks.Builder needs(String... p) { needs.addAll(List.of(p)); return this; }
        @Override public ShaderPacks.Builder after(String... p) { after.addAll(List.of(p)); return this; }
        @Override public ShaderPacks.Builder presets(String... n) { presets.addAll(List.of(n)); return this; }
        @Override public ShaderPacks.Builder setup(ShaderPacks.Pack p) { pack = p; return this; }

        @Override
        public void register() {
            if (pack == null) throw new IllegalStateException("shader pack " + id + " has no setup");
            for (Def d : DEFS.values()) {
                if (d.owner == owner && owner != null && !d.id.equals(id))
                    throw new IllegalStateException("one shader pack per script (" + d.id + " already defined here)");
            }
            Def old = DEFS.remove(id);
            if (old != null) release(old);
            DEFS.put(id, new Def(this));
            reevaluate();
        }
    }
}
