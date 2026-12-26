package com.gaodynasty.gdynworld.internal.physics.movement;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 同一线程复用完全相同的查询盒。仅在原版只读相交检测中使用。 */
public final class QueryShapes {
    private static final ThreadLocal<QueryShapes> LOCAL = ThreadLocal.withInitial(QueryShapes::new);
    private final AABB[] bounds = new AABB[16];
    private final VoxelShape[] shapes = new VoxelShape[16];

    public static VoxelShape of(AABB box) {
        QueryShapes cache = LOCAL.get();
        int i = box.hashCode() & 15;
        if (box.equals(cache.bounds[i])) return cache.shapes[i];
        VoxelShape shape = Shapes.create(box);
        cache.bounds[i] = box;
        return cache.shapes[i] = shape;
    }
}
