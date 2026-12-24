package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniondc;

/** 只是看的部件，不挡人、不参与物理。 */
public final class Prop extends Shown {
    private final ServerLevel level;
    private boolean on = true;
    /** 停下以后最后的姿态发过了没有。 */
    public boolean settled;

    public Prop(ServerLevel level, Colliders.Shape shape, Vec3 at, Colliders.Pose pose) {
        super(shape, null, null);
        this.level = level;
        pose(at.x, at.y, at.z, pose.x(), pose.y(), pose.z(), pose.w());
    }

    // 父类构造时 level 还没填
    @Override protected int now() {
        return level == null ? 0 : level.getServer().getTickCount();
    }

    @Override boolean solid() {
        return false;
    }

    @Override boolean visible() {
        return on;
    }

    public void show(boolean on) {
        this.on = on;
    }

    public void move(Vec3 at, Quaterniondc q) {
        pose(at.x, at.y, at.z, q.x(), q.y(), q.z(), q.w());
    }

    public void look(@Nullable BlockState block, @Nullable ScriptModel model) {
        dress(block, model);
    }
}
