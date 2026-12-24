package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.Forms;
import com.gaodynasty.gdynworld.internal.physics.solver.Shape;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** 感应区。每刻物理结果取回来以后看一遍，和上一刻比，变了才通知。 */
public final class Zone implements Bodies.Sensor {
    private static final Map<ServerLevel, List<Zone>> ALL = new IdentityHashMap<>();

    private final ScriptBase owner;
    private final ServerLevel level;
    private final @Nullable BodyBase body;
    private final Shape shape;
    private final double radius;
    private Colliders.Pose at;
    private Set<RigidBody> bodies = Set.of();
    private Set<Entity> entities = Set.of();
    private BiConsumer<RigidBody, Boolean> onBody;
    private BiConsumer<Entity, Boolean> onEntity;
    private boolean on = true;

    public Zone(ScriptBase owner, ServerLevel level, @Nullable RigidBody body, Colliders.Shape shape, Colliders.Pose at) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Sensors require the server thread");
        this.owner = owner;
        this.level = level;
        this.body = (BodyBase) body;
        this.at = at;
        var boxes = Forms.solid(shape).boxes();
        this.shape = Forms.shape(boxes);
        radius = Probe.radius(this.shape, boxes);
        ALL.computeIfAbsent(level, l -> new ArrayList<>()).add(this);
        owner.own(this);
    }

    @Override public Bodies.Sensor onBody(BiConsumer<RigidBody, Boolean> action) {
        onBody = action;
        return this;
    }

    @Override public Bodies.Sensor onEntity(BiConsumer<Entity, Boolean> action) {
        onEntity = action;
        return this;
    }

    @Override public List<RigidBody> bodies() {
        return List.copyOf(bodies);
    }

    @Override public List<Entity> entities() {
        return List.copyOf(entities);
    }

    @Override public void moveTo(Colliders.Pose pose) {
        at = pose;
    }

    @Override public boolean active() {
        return on;
    }

    @Override public void close() {
        if (!on) return;
        on = false;
        var list = ALL.get(level);
        if (list != null) list.remove(this);
        owner.disown(this);
        bodies = Set.of();
        entities = Set.of();
    }

    private void tick() {
        if (body != null && !body.active()) {
            close();
            return;
        }
        if (body != null && !body.simulated()) return;
        var me = Probe.Placed.of(shape, body == null ? at : body.pose().then(at), radius, null);
        Vec3 c = new Vec3(me.at()[0], me.at()[1], me.at()[2]);
        Set<RigidBody> now = new LinkedHashSet<>();
        for (var o : Probe.bodies(level, c, radius, b -> b != body)) if (me.touches(o)) now.add(o.body());
        Set<Entity> who = new LinkedHashSet<>();
        for (Entity e : level.getEntities((Entity) null, AABB.ofSize(c, radius * 2, radius * 2, radius * 2), e -> e.isAlive() && !e.isSpectator()))
            if (me.touches(Probe.Placed.of(e.getBoundingBox()))) who.add(e);
        Set<RigidBody> was = bodies;
        Set<Entity> had = entities;
        bodies = now;
        entities = who;
        try {
            differ(was, now, onBody);
            differ(had, who, onEntity);
        } catch (Throwable t) {
            LogUtils.getLogger().error("Sensor callback failed, removing it", t);
            close();
        }
    }

    private <T> void differ(Set<T> old, Set<T> now, @Nullable BiConsumer<T, Boolean> action) {
        if (action == null || old.equals(now)) return;
        for (T t : old) if (on && !now.contains(t)) action.accept(t, false);
        for (T t : now) if (on && !old.contains(t)) action.accept(t, true);
    }

    public static void tick(ServerLevel level) {
        var list = ALL.get(level);
        if (list == null) return;
        for (Zone z : List.copyOf(list)) if (z.on) z.tick();
        if (list.isEmpty()) ALL.remove(level);
    }

    public static void purge(Predicate<Class<?>> stale) {
        for (var list : List.copyOf(ALL.values())) for (Zone z : List.copyOf(list)) if (stale.test(z.owner.getClass())) z.close();
    }

    public static void unload(ServerLevel level) {
        for (Zone z : List.copyOf(ALL.getOrDefault(level, List.of()))) z.close();
        ALL.remove(level);
    }
}
