package com.gaodynasty.gdynworld.internal.config;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.ApplyResult;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Change;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Conflict;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Field;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.FieldKind;
import com.gaodynasty.gdynworld.internal.client.ServerSettingsBridge.Page;
import com.gaodynasty.gdynworld.internal.network.ServerSettingsNetwork;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ServerSettingsManager {
    public static final int MAX_KEY_LENGTH = 256;
    public static final int MAX_VALUE_LENGTH = 1024;
    public static final int MAX_OPTIONS = 64;
    public static final int MAX_CHANGES = 128;
    public static final int MAX_PAGES = 64;
    public static final int MAX_FIELDS = 512;

    public record Definition(String key, @Nullable Component section, Component label, @Nullable Component hint, FieldKind kind,
                             double min, double max, double step, List<String> options, int maxLength, boolean requiresRestart,
                             Function<MinecraftServer, String> getter, BiConsumer<MinecraftServer, String> setter) {
        Field snapshot(Version version) {
            return new Field(key, section, label, hint, kind, kind.visibleValue(version.value), version.rev, min, max, step, options, maxLength, requiresRestart);
        }

        boolean accepts(String value) {
            if (value == null || value.length() > MAX_VALUE_LENGTH) return false;
            try {
                return switch (kind) {
                    case BOOL -> value.equals("true") || value.equals("false");
                    case INT -> within(Integer.parseInt(value));
                    case DOUBLE -> within(Double.parseDouble(value));
                    case ENUM -> options.contains(value);
                    case STRING, SECRET -> value.length() <= maxLength;
                };
            } catch (NumberFormatException ex) {
                return false;
            }
        }

        boolean sameSchema(Definition other) {
            return kind == other.kind && min == other.min && max == other.max && step == other.step
                    && maxLength == other.maxLength && requiresRestart == other.requiresRestart && options.equals(other.options);
        }

        private boolean within(double value) {
            return Double.isFinite(value) && min <= value && value <= max;
        }
    }

    public record PageDefinition(String id, Component title, int order, List<Definition> fields, @Nullable Consumer<MinecraftServer> save) {}
    private record Binding(Definition field, @Nullable Consumer<MinecraftServer> save) {}
    private record Edit(Binding binding, Version version, String previous, String next) {
        @Override public String toString() { return "Edit[key=" + binding.field().key() + "]"; }
    }
    private record Catalog(List<PageDefinition> pages, Map<String, Binding> fields) {}

    private static final List<PageDefinition> PERMANENT = new ArrayList<>();
    private static final Map<MinecraftServer, State> SERVERS = new IdentityHashMap<>();
    private static final ThreadLocal<ScriptRegistration> COLLECTING = new ThreadLocal<>();

    private static final class State {
        List<PageDefinition> scripts = List.of();
        final Map<String, Version> versions = new HashMap<>();
        boolean applying;
    }

    private static final class Version {
        long rev = 1;
        String value;
        @Nullable String author;
        @Nullable Definition definition;

        Version(String value, Definition definition) {
            this.value = value;
            this.definition = definition;
        }

        void update(String next, @Nullable String by) {
            rev++;
            value = next;
            author = by;
        }
    }

    private ServerSettingsManager() {}

    private static State state(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, s -> new State());
    }

    public static synchronized void register(PageDefinition page) {
        var registration = COLLECTING.get();
        List<PageDefinition> pages = registration == null ? PERMANENT : registration.pages;
        var incoming = new HashSet<String>();
        page.fields().forEach(f -> incoming.add(f.key()));
        for (PageDefinition existing : pages) {
            if (existing.fields().stream().anyMatch(f -> incoming.contains(f.key()))) {
                throw new IllegalArgumentException("Duplicate field key on settings page " + page.id());
            }
        }
        if (registration != null && PERMANENT.stream().flatMap(p -> p.fields().stream()).anyMatch(f -> incoming.contains(f.key()))) {
            throw new IllegalArgumentException("Script settings duplicate a registered field on page " + page.id());
        }
        pages.add(page);
    }

    /** 暂存本次脚本加载的注册，试编失败时直接丢弃。 */
    public static final class ScriptRegistration implements AutoCloseable {
        private final List<PageDefinition> pages = new ArrayList<>();

        private ScriptRegistration() {}

        public void commit(MinecraftServer server) {
            state(server).scripts = List.copyOf(pages);
        }

        @Override
        public void close() {
            COLLECTING.remove();
        }
    }

    public static ScriptRegistration collectScripts() {
        ensureCoreRegistered();
        if (COLLECTING.get() != null) throw new IllegalStateException("Nested server settings registration");
        var registration = new ScriptRegistration();
        COLLECTING.set(registration);
        return registration;
    }

    private static Catalog catalog(State state) {
        ensureCoreRegistered();
        var pages = new LinkedHashMap<String, PageDefinition>();
        var fields = new LinkedHashMap<String, Binding>();
        List<PageDefinition> registrations;
        synchronized (ServerSettingsManager.class) {
            registrations = new ArrayList<>(PERMANENT);
        }
        registrations.addAll(state.scripts);
        for (var page : registrations) {
            var old = pages.get(page.id());
            var accepted = new ArrayList<Definition>();
            if (old != null) accepted.addAll(old.fields());
            if (old == null && pages.size() >= MAX_PAGES) break;
            for (Definition field : page.fields()) {
                if (fields.size() >= MAX_FIELDS) break;
                if (fields.putIfAbsent(field.key(), new Binding(field, page.save())) == null) accepted.add(field);
            }
            pages.put(page.id(), new PageDefinition(page.id(), old == null ? page.title() : old.title(),
                    old == null ? page.order() : old.order(), accepted, null));
        }
        state.versions.forEach((key, version) -> {
            if (!fields.containsKey(key)) version.definition = null;
        });
        return new Catalog(pages.values().stream().sorted(Comparator.comparingInt(PageDefinition::order)
                .thenComparing(PageDefinition::id)).toList(), fields);
    }

    private static boolean coreRegistered;

    private static synchronized void ensureCoreRegistered() {
        if (coreRegistered) return;
        GdynServerConfig.registerSettings();
        coreRegistered = true;
    }

    private static Version observe(MinecraftServer server, State state, Definition field) {
        String value = field.getter().apply(server);
        if (value.length() > MAX_VALUE_LENGTH) throw new IllegalStateException("Settings value too long: " + field.key());
        Version version = state.versions.get(field.key());
        if (version == null) {
            version = new Version(value, field);
            state.versions.put(field.key(), version);
        } else {
            if (!Objects.equals(version.value, value)) {
                version.update(value, null);
            } else if (version.definition == null || !field.sameSchema(version.definition)) {
                version.update(value, version.author);
            }
            version.definition = field;
        }
        return version;
    }

    public static List<Page> snapshot(MinecraftServer server) {
        State state = state(server);
        List<Page> result = new ArrayList<>();
        for (PageDefinition page : catalog(state).pages()) {
            List<Field> fields = new ArrayList<>();
            for (Definition field : page.fields()) {
                try {
                    fields.add(field.snapshot(observe(server, state, field)));
                } catch (RuntimeException e) {
                    LogUtils.getLogger().warn("Could not read server setting {} ({})", field.key(), e.getClass().getSimpleName());
                }
            }
            result.add(new Page(page.id(), page.title(), page.order(), fields));
        }
        return List.copyOf(result);
    }

    public static ApplyResult apply(ServerPlayer op, List<Change> changes, boolean force) {
        if (!op.hasPermissions(2)) return failed("denied");
        MinecraftServer server = op.server;
        if (!server.isSameThread()) throw new IllegalStateException("Server settings require the server thread");
        State state = state(server);
        if (state.applying) return failed("busy");
        if (changes.isEmpty() || changes.size() > MAX_CHANGES) return failed("invalid_batch");
        state.applying = true;
        try {
            return apply(op, changes, force, state);
        } finally {
            state.applying = false;
        }
    }

    private static ApplyResult apply(ServerPlayer op, List<Change> changes, boolean force, State state) {
        MinecraftServer server = op.server;
        Map<String, Binding> fields = catalog(state).fields();
        List<Conflict> conflicts = new ArrayList<>();
        List<Edit> edits = new ArrayList<>();
        var keys = new HashSet<String>();
        Component invalid = null;
        for (Change change : changes) {
            Binding binding = fields.get(change.key());
            boolean mask = binding != null && binding.field().kind() == FieldKind.SECRET
                    && FieldKind.MASK.equals(change.newValue());
            if (binding == null || !keys.add(change.key()) || (!mask && !binding.field().accepts(change.newValue()))) {
                if (invalid == null) invalid = message("invalid_field", change.key());
                continue;
            }
            try {
                Version version = observe(server, state, binding.field());
                if (mask) continue; // 固定掩码是保留原值的哨兵，即使字段的长度上限小于 8。
                FieldKind kind = binding.field().kind();
                boolean stale = version.rev != change.expectedRev();
                if (kind == FieldKind.SECRET ? stale : !force && (stale || !version.value.equals(change.expectedValue()))) {
                    conflicts.add(new Conflict(change.key(), kind.visibleValue(change.newValue()),
                            kind.visibleValue(version.value), version.rev, version.author));
                } else if (!version.value.equals(change.newValue())) {
                    edits.add(new Edit(binding, version, version.value, change.newValue()));
                }
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("Could not validate setting {} ({})", change.key(), e.getClass().getSimpleName());
                if (invalid == null) invalid = message("invalid_field", change.key());
            }
        }
        if (invalid != null || !conflicts.isEmpty()) return new ApplyResult(false, conflicts, invalid);
        var touched = new ArrayList<Edit>();
        var saves = new LinkedHashSet<Consumer<MinecraftServer>>();
        var authoritative = new ArrayList<String>();
        try {
            for (Edit edit : edits) {
                touched.add(edit);
                if (edit.binding().save() != null) saves.add(edit.binding().save());
                edit.binding().field().setter().accept(server, edit.next());
            }
            for (Edit edit : edits) {
                String actual = edit.binding().field().getter().apply(server);
                if (!edit.binding().field().accepts(actual)) throw new IllegalStateException("Invalid stored setting: " + edit.binding().field().key());
                authoritative.add(actual);
            }
            for (var save : saves) save.accept(server);
        } catch (RuntimeException e) {
            LogUtils.getLogger().error("Server settings transaction failed ({})", e.getClass().getSimpleName());
            boolean restored = true;
            for (Edit edit : touched.reversed()) {
                try {
                    edit.binding().field().setter().accept(server, edit.previous());
                } catch (RuntimeException restoreError) {
                    restored = false;
                    LogUtils.getLogger().error("Could not restore setting {} ({})", edit.binding().field().key(), restoreError.getClass().getSimpleName());
                }
            }
            for (var save : saves) {
                try {
                    save.accept(server);
                } catch (RuntimeException saveError) {
                    restored = false;
                    LogUtils.getLogger().error("Could not persist restored settings ({})", saveError.getClass().getSimpleName());
                }
            }
            if (!restored) ServerSettingsNetwork.broadcast(server);
            return failed(restored ? "save_failed" : "restore_failed");
        }
        String author = op.getGameProfile().getName();
        for (int i = 0; i < edits.size(); i++) {
            Version version = edits.get(i).version();
            if (!version.value.equals(authoritative.get(i))) version.update(authoritative.get(i), author);
        }
        ServerSettingsNetwork.broadcast(server);
        return new ApplyResult(true, List.of(), null);
    }

    private static Component message(String key, Object... args) {
        return Component.translatable("config.gdynworld.server.backend." + key, args);
    }

    private static ApplyResult failed(String key) {
        return new ApplyResult(false, List.of(), message(key));
    }

    @SubscribeEvent
    static void onStop(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }
}
