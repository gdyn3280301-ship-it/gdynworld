package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** 有个地方扛不住，马上要断了，订阅的脚本可以拦下来：{@link Bodies#BREAKING}。 */
public final class Breaking {
    public enum Kind {
        /** 两个物体之间的 {@link Joints.Joint}。 */
        JOINT,
        /** 零件的一处连接（{@link BodyPlan#hold}）。 */
        HOLD,
        /** 身上的方块。 */
        BLOCKS
    }

    private final Kind kind;
    private final RigidBody body;
    private final String part;
    private final Joints.Joint joint;
    private final Vec3 at;
    private boolean denied;

    public Breaking(Kind kind, RigidBody body, String part, @Nullable Joints.Joint joint, Vec3 at) {
        this.kind = kind;
        this.body = body;
        this.part = part;
        this.joint = joint;
        this.at = at;
    }

    public Kind kind() {
        return kind;
    }

    public RigidBody body() {
        return body;
    }

    /** 哪个零件，只有 {@link Kind#HOLD} 有，别的是空串。 */
    public String part() {
        return part;
    }

    /** 哪个连接，只有 {@link Kind#JOINT} 有。 */
    public @Nullable Joints.Joint joint() {
        return joint;
    }

    /** 断在哪，世界坐标。 */
    public Vec3 at() {
        return at;
    }

    /** 不让它断。受力没变小的话，下一刻还会再来问。 */
    public void deny() {
        denied = true;
    }

    public boolean denied() {
        return denied;
    }
}
