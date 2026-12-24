package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** 格子怎么摆在物体上：对齐模型零件的面，能并进已有的一片就不另开。 */
public final class Lattice {
    private Lattice() {}

    /** 两套格子是不是同一套（可以差整格、差 90 度）。 */
    public static boolean same(Pose a, Pose b) {
        return along(a, b) && whole(a.local(b.position()));
    }

    /** 三根轴两两平行。 */
    private static boolean along(Pose a, Pose b) {
        for (Vec3 v : new Vec3[]{new Vec3(1, 0, 0), new Vec3(0, 1, 0)}) {
            Vec3 w = a.local(a.position().add(b.rotate(v)));
            if (Math.max(Math.abs(w.x), Math.max(Math.abs(w.y), Math.abs(w.z))) < 0.99999) return false;
        }
        return true;
    }

    private static boolean whole(double v) {
        return Math.abs(v - Math.rint(v)) < 0.01;
    }

    private static boolean whole(Vec3 v) {
        return whole(v.x) && whole(v.y) && whole(v.z);
    }

    /**
     * 贴着盒子的一个面开格子：法线方向上第一层正好贴着面，另两个方向按面居中。
     * {@code axis} 0～2 是盒子的 x y z，{@code sign} 是哪一头。
     */
    public static Pose on(Colliders.Box box, int axis, int sign) {
        double[] s = {box.size().x, box.size().y, box.size().z}, at = new double[3];
        for (int i = 0; i < 3; i++) at[i] = i == axis ? sign * s[i] / 2 : -Math.max(1, Math.floor(s[i] + 0.001)) / 2;
        return new Pose(box.local().world(new Vec3(at[0], at[1], at[2])), box.local().rotation());
    }

    /** 划出来的区域：第一层贴着平面，两个方向居中。 */
    public static Pose on(com.gaodynasty.gdynworld.internal.physics.backend.BuildArea a) {
        double x = Math.max(1, Math.floor(a.width() + 0.001)) / 2, z = Math.max(1, Math.floor(a.depth() + 0.001)) / 2;
        return new Pose(a.at().world(new Vec3(-x, 0, -z)), a.at().rotation());
    }

    /** 面上的这套格子能不能用已有的这一片：方向平行，而且那一片的格子边正好贴着这个面。 */
    public static boolean fits(Pose piece, Pose face, int axis) {
        if (!along(piece, face)) return false;
        Vec3 n = piece.local(piece.position().add(face.rotate(new Vec3(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0)))), p = piece.local(face.position());
        return whole(Math.abs(n.x) > 0.5 ? p.x : Math.abs(n.y) > 0.5 ? p.y : p.z);
    }

    /** 一片方块的碰撞盒换成物体坐标。 */
    public static void boxes(PieceShape shape, Pose local, @org.jetbrains.annotations.Nullable Bender bend, List<Colliders.Box> out) {
        if (bend != null) {
            shape.boxes(b -> bend.boxes(b, (x, at) -> out.add(new Colliders.Box(new Pose(local.world(at.position()), local.rotation().mul(at.rotation())),
                    new Vec3(x.getXsize(), x.getYsize(), x.getZsize())))));
            return;
        }
        shape.boxes(b -> out.add(new Colliders.Box(new Pose(local.world(b.getCenter()), local.x(), local.y(), local.z(), local.w()),
                new Vec3(b.getXsize(), b.getYsize(), b.getZsize()))));
    }
}
