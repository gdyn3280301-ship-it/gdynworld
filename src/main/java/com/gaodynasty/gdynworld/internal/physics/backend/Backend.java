package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Joints;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.function.Predicate;

/** 一套刚体引擎。一个存档同时只用一个；外观同步、站人、爆炸、射线这些和引擎无关的在外面统一做。 */
public interface Backend {
    String id();

    /** 用到的模组在不在。 */
    default boolean installed() {
        return true;
    }

    boolean ready(ServerLevel level);

    boolean supports(Bodies.Feature feature);

    RigidBody create(Bodies.Builder spec);

    Joints.Joint fix(ScriptBase owner, RigidBody a, RigidBody b);

    Joints.Hinge hinge(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot, Vec3 axis);

    default Joints.Custom custom(ScriptBase owner, RigidBody a, @Nullable RigidBody b, Vec3 pivot, org.joml.Quaterniondc frame) {
        throw lacks(Bodies.Feature.CUSTOM);
    }

    default Joints.Rope rope(ScriptBase owner, RigidBody a, Vec3 onA, @Nullable RigidBody b, Vec3 onB) {
        throw lacks(Bodies.Feature.CUSTOM);
    }

    default Joints.Gear gear(ScriptBase owner, RigidBody a, Joints.Motion onA, double ratioA, RigidBody b, Joints.Motion onB, double ratioB) {
        throw lacks(Bodies.Feature.CUSTOM);
    }

    default Joints.Rail rail(ScriptBase owner, RigidBody body, Vec3 onBody, org.joml.Quaterniondc facing, @Nullable RigidBody on, com.gaodynasty.gdynworld.api.physics.Curve curve) {
        throw lacks(Bodies.Feature.CUSTOM);
    }

    default Joints.Wheel wheel(ScriptBase owner, RigidBody body, Vec3 hub, double radius, double width) {
        throw lacks(Bodies.Feature.WHEEL);
    }

    default com.gaodynasty.gdynworld.api.physics.SoftBody soft(com.gaodynasty.gdynworld.api.physics.Softs.Builder spec) {
        throw lacks(Bodies.Feature.SOFT);
    }

    default Collection<? extends com.gaodynasty.gdynworld.api.physics.SoftBody> softs(ServerLevel level) {
        return java.util.List.of();
    }

    /** 要画给玩家看的软东西。 */
    default Collection<? extends com.gaodynasty.gdynworld.internal.physics.soft.SoftSync.Shown> shownSofts(ServerLevel level) {
        return java.util.List.of();
    }

    private UnsupportedOperationException lacks(Bodies.Feature f) {
        return new UnsupportedOperationException("Physics backend " + id() + " does not support " + f);
    }

    /** 这个刚体上的连接。 */
    default java.util.List<? extends Joints.Wheel> wheels(RigidBody body) {
        return java.util.List.of();
    }

    default Collection<? extends Joints.Joint> joints(RigidBody body) {
        return java.util.List.of();
    }

    Collection<? extends BodyBase> all(ServerLevel level);

    /** Conservative candidates, in all(level) order. Caller performs exact filtering. */
    default Collection<? extends BodyBase> candidates(ServerLevel level, net.minecraft.world.phys.AABB box) {
        return all(level);
    }

    default @Nullable BodyBase bySurface(ServerLevel level,long id) {
        for (var body:all(level)) if (body.surface()!=null && body.surface().id()==id) return body;
        return null;
    }

    /** 要画给玩家看的：刚体，加上车轮这些只是看的。 */
    default Collection<? extends Shown> shown(ServerLevel level) {
        return all(level);
    }

    /** 刻开始：取回上一步的结果，发事件。 */
    void begin(ServerLevel level);

    /** 力都收齐了：交出下一步。 */
    void end(ServerLevel level);

    void purge(Predicate<Class<?>> stale);

    /** 给 {@code /lordera physics} 看的一行。 */
    String stats(ServerLevel level);
}
