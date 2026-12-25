package com.gaodynasty.gdynworld.internal.physics.air;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** 泡在水里、里面有房间的船。水方块还在原来的地方，站在干房间里的就当它不在。两端各登记各的。 */
public interface AirView {
    Pose pose();

    Vec3 middle();

    double radius();

    @Nullable AirMap map();

    /** 这一间里面的水面多高（世界高度），没水是负无穷。 */
    double surface(int room);

    Map<Level, List<AirView>> WET = java.util.Collections.synchronizedMap(com.gaodynasty.gdynworld.api.script.PerLevel.map());

    static void wet(Level level, AirView v, boolean on) {
        var list = WET.computeIfAbsent(level, l -> new java.util.concurrent.CopyOnWriteArrayList<>());
        if (!on) list.remove(v);
        else if (!list.contains(v)) list.add(v);
    }

    /** 这一点在哪艘船的房间里的话，返回那间的水面高度；不在是 NaN。 */
    static double inside(Level level, double x, double y, double z) {
        if (WET.isEmpty()) return Double.NaN;
        var list = WET.get(level);
        if (list == null || list.isEmpty()) return Double.NaN;
        for (AirView v : list) {
            double r = v.radius() + 1;
            Vec3 m = v.middle();
            double dx = m.x - x, dy = m.y - y, dz = m.z - z;
            AirMap map = v.map();
            if (dx * dx + dy * dy + dz * dz > r * r || map == null) continue;
            Vec3 l = v.pose().local(new Vec3(x, y, z));
            int room = map.at(l.x, l.y, l.z);
            if (room >= 0) return v.surface(room);
        }
        return Double.NaN;
    }

    /** 实体查脚下那格水时换成这个。 */
    static FluidState around(Entity e, BlockPos at, FluidState f) {
        if (f.isEmpty() || WET.isEmpty()) return f;
        double s = inside(e.level(), e.getX(), e.getY() + Math.min(0.5, e.getBbHeight() / 2), e.getZ());
        return Double.isNaN(s) || at.getY() < s ? f : Fluids.EMPTY.defaultFluidState();
    }

    /** 眼睛、镜头这一点。 */
    static FluidState at(Level level, double x, double y, double z, FluidState f) {
        if (f.isEmpty() || WET.isEmpty()) return f;
        double s = inside(level, x, y, z);
        return Double.isNaN(s) || y < s ? f : Fluids.EMPTY.defaultFluidState();
    }
}
