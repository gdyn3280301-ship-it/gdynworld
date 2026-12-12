package com.gaodynasty.gdynworld.api.script;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/** A named, reloadable attachment declared in a public static final field.
 * Each callback receives the live attachment, never the shared definition.
 * Rule lifecycle and update callbacks receive null for the entity. */
public final class ScriptDef {
    public enum Layer { NPC, LIVING, MOB, PLAYER, RULE }
    public enum Op { BEFORE, AFTER, AROUND, REPLACE }

    @FunctionalInterface public interface TriConsumer<A, B, C> { void accept(A a, B b, C c); }
    @FunctionalInterface public interface AroundFn { Object apply(ScriptBase script, LivingEntity self, Orig<Object> next); }
    @FunctionalInterface public interface ReplaceFn { Object apply(ScriptBase script, LivingEntity self, Args args); }
    @FunctionalInterface public interface AfterFn { Object apply(ScriptBase script, LivingEntity self, Args args, Object result); }

    /** The loader snapshots all metadata once, before constructing any hosts. */
    public record Hook(Op op, String name, int priority, AfterFn invoke, AroundFn around) {}
    public record Definition(String id, Layer layer, boolean defaultOn, boolean multi, boolean hidden,
                             Set<String> tags, Set<String> cancels, List<Param<?>> params, List<Column> columns,
                             List<Hook> hooks, BiConsumer<ScriptBase, LivingEntity> attach,
                             BiConsumer<ScriptBase, LivingEntity> detach,
                             TriConsumer<ScriptBase, LivingEntity, Hit> deal,
                             TriConsumer<ScriptBase, LivingEntity, Hit> damaged,
                             int interval, BiConsumer<ScriptBase, LivingEntity> update) {}

    private final String id;
    private final Layer layer;
    private boolean defaultOn, multi, hidden;
    private final Set<String> tags = new LinkedHashSet<>(), cancels = new LinkedHashSet<>();
    private final List<Param<?>> params = new ArrayList<>();
    private final Set<Column> columns = new LinkedHashSet<>();
    private final List<Hook> hooks = new ArrayList<>();
    private BiConsumer<ScriptBase, LivingEntity> attach, detach, update;
    private TriConsumer<ScriptBase, LivingEntity, Hit> deal, damaged;
    private int interval;

    private ScriptDef(Layer layer, String id) {
        var key = ResourceLocation.parse(id);
        if (id.indexOf(':') <= 0 || key.getPath().isEmpty() || id.length() > 256)
            throw new IllegalArgumentException("Expected namespaced script ID: " + id);
        this.id = id;
        this.layer = layer;
    }

    public static ScriptDef npc(String id) { return new ScriptDef(Layer.NPC, id); }
    public static ScriptDef living(String id) { return new ScriptDef(Layer.LIVING, id); }
    public static ScriptDef mob(String id) { return new ScriptDef(Layer.MOB, id); }
    public static ScriptDef player(String id) { return new ScriptDef(Layer.PLAYER, id); }
    public static ScriptDef rule(String id) { return new ScriptDef(Layer.RULE, id); }

    public String id() { return id; }
    public ScriptDef defaultOn() { defaultOn = true; return this; }
    public ScriptDef multi() { multi = true; return this; }
    public ScriptDef hidden() { hidden = true; return this; }
    public ScriptDef tags(String... values) { tags.addAll(List.of(values)); return this; }
    public ScriptDef cancels(String... values) { cancels.addAll(List.of(values)); return this; }
    public ScriptDef uses(Column... values) { columns.addAll(List.of(values)); return this; }
    public List<Column> columns() { return List.copyOf(columns); }

    public ScriptDef param(Param<?> p) {
        if (p.definitionOwned() || p.slotTable() != null || params.stream().anyMatch(q -> q.id().equals(p.id())))
            throw new IllegalArgumentException("Duplicate or shared parameter " + id + "/" + p.id());
        p.definitionOwned = true;
        params.add(p);
        return this;
    }

    public ScriptDef onAttach(BiConsumer<ScriptBase, LivingEntity> fn) { attach = Objects.requireNonNull(fn); return this; }
    public ScriptDef onDetach(BiConsumer<ScriptBase, LivingEntity> fn) { detach = Objects.requireNonNull(fn); return this; }
    public ScriptDef onDeal(TriConsumer<ScriptBase, LivingEntity, Hit> fn) { deal = Objects.requireNonNull(fn); return this; }
    public ScriptDef onDamaged(TriConsumer<ScriptBase, LivingEntity, Hit> fn) { damaged = Objects.requireNonNull(fn); return this; }
    public ScriptDef update(int ticks, BiConsumer<ScriptBase, LivingEntity> fn) {
        if (ticks <= 0) throw new IllegalArgumentException("Update interval must be positive");
        interval = ticks;
        update = Objects.requireNonNull(fn);
        return this;
    }

    public ScriptDef hook(String name, TriConsumer<ScriptBase, LivingEntity, Args> fn) { return before(name, 0, fn); }
    public ScriptDef hook(String name, int priority, TriConsumer<ScriptBase, LivingEntity, Args> fn) { return before(name, priority, fn); }
    public ScriptDef before(String name, TriConsumer<ScriptBase, LivingEntity, Args> fn) { return before(name, 0, fn); }
    public ScriptDef before(String name, int priority, TriConsumer<ScriptBase, LivingEntity, Args> fn) {
        Objects.requireNonNull(fn);
        hooks.add(new Hook(Op.BEFORE, name, priority, (s, e, a, r) -> { fn.accept(s, e, a); return null; }, null));
        return this;
    }

    public ScriptDef after(String name, TriConsumer<ScriptBase, LivingEntity, Args> fn) { return after(name, 0, fn); }
    public ScriptDef after(String name, int priority, TriConsumer<ScriptBase, LivingEntity, Args> fn) {
        Objects.requireNonNull(fn);
        return after(name, priority, (s, e, a, r) -> { fn.accept(s, e, a); return r; });
    }
    public ScriptDef after(String name, AfterFn fn) { return after(name, 0, fn); }
    public ScriptDef after(String name, int priority, AfterFn fn) {
        hooks.add(new Hook(Op.AFTER, name, priority, Objects.requireNonNull(fn), null));
        return this;
    }

    public ScriptDef around(String name, AroundFn fn) { return around(name, 0, fn); }
    public ScriptDef around(String name, int priority, AroundFn fn) {
        hooks.add(new Hook(Op.AROUND, name, priority, null, Objects.requireNonNull(fn)));
        return this;
    }
    public ScriptDef replace(String name, ReplaceFn fn) { return replace(name, 0, fn); }
    public ScriptDef replace(String name, int priority, ReplaceFn fn) {
        Objects.requireNonNull(fn);
        hooks.add(new Hook(Op.REPLACE, name, priority, (s, e, a, r) -> fn.apply(s, e, a), null));
        return this;
    }

    public Definition snapshot() {
        return new Definition(id, layer, defaultOn, multi, hidden, Set.copyOf(tags), Set.copyOf(cancels),
                List.copyOf(params), columns(), List.copyOf(hooks), attach, detach, deal, damaged, interval, update);
    }
}
