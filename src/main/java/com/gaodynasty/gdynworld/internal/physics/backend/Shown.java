package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicInteger;

/** 要发给客户端画的东西：刚体，和只是看的部件（车轮）。同步只看这里。 */
public abstract class Shown {
    private static final AtomicInteger IDS = new AtomicInteger();

    /** 只在这次运行里用的编号，网络包用。 */
    public final int net = IDS.incrementAndGet();
    protected Colliders.Shape shape;
    public double radius;
    /** 零件自己的外观，和每个盒子用第几个（从 1 数，0 是整体的外观）。 */
    protected java.util.List<PartLook> looks = java.util.List.of();
    protected byte[] looked = {};
    /** 挖得动的零件，和每个盒子用第几个（从 1 数）。 */
    protected java.util.List<PartDig> digList = java.util.List.of();
    protected byte[] digged = {};
    protected double x, y, z, qx, qy, qz, qw = 1;
    /** 姿态最后一次变化、外观最后一次变化的服务器刻。 */
    int moved, dressed, dented;
    // Server frame ordinal. SyncActivity invalidates deferred slots on any order change.
    int syncSlot;
    /** 模型外壳上的坑，每个 {@link Dents#SIZE} 个数，物体自己的坐标。只改画面。 */
    protected float[] dents = {};
    @Nullable BlockState block;
    @Nullable ScriptModel model;
    private Colliders.Pose pose;

    protected Shown(Colliders.Shape shape, @Nullable BlockState block, @Nullable ScriptModel model) {
        this.shape = shape;
        this.block = block;
        this.model = model;
        double r = 0;
        for (var b : shape.boxes()) r = Math.max(r, b.local().position().length() + b.size().length() / 2);
        radius = r;
        moved = dressed = now();
    }

    protected abstract int now();

    /** 外观、盒子变了，重发一整份。脚本常在这一刻发过包以后才改，所以记成下一刻的。 */
    final void redress() {
        dressed = now() + 1;
    }

    /** 客户端要不要拿它挡玩家、能不能站。 */
    abstract boolean solid();

    /** 往上放方块的规矩，客户端也要。 */
    public BuildRules rules() {
        return BuildRules.NONE;
    }

    /** 从来不动。 */
    public boolean still() {
        return false;
    }

    abstract boolean visible();

    private static final int[] NONE = {};

    /** 每个盒子在隐藏世界占的格子（{@code PartCell}）。 */
    int[] cells() {
        return NONE;
    }

    /** 每刻最多调一次：换成新的姿态。 */
    protected final void pose(double x, double y, double z, double qx, double qy, double qz, double qw) {
        this.x = x; this.y = y; this.z = z;
        this.qx = qx; this.qy = qy; this.qz = qz; this.qw = qw;
        pose = null;
        moved = now();
        spatialChanged();
    }

    protected void spatialChanged() {}

    public final Colliders.Pose pose() {
        if (pose == null) pose = new Colliders.Pose(new Vec3(x, y, z), qx, qy, qz, qw);
        return pose;
    }

    public final @Nullable BlockState block() {
        return block;
    }

    public final @Nullable ScriptModel model() {
        return model;
    }

    protected final void dress(@Nullable BlockState b, @Nullable ScriptModel m) {
        block = b;
        model = m;
        redress();
    }

    /** 单独一个、没连着别的时有多重，连着的是 0。客户端推它的时候先自己算一步。 */
    public float loose() {
        return 0;
    }
}
