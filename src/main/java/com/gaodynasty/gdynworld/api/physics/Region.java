package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.AABB;

/** 一块范围内的受力来源（风场、引力井、魔法区域）。范围只决定问谁，读数和衰减由来源自己算。 */
public interface Region extends Handle {
    AABB bounds();

    /** 挪范围（跟着施法者走的风墙）。超过 {@link Physics#MAX_REGION} 的边会被截短。 */
    void move(AABB bounds);
}
