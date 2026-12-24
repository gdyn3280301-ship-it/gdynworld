package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.world.phys.Vec3;

/** 一片风：某个位置的空气往哪吹、多快（格/秒）。{@link Physics#wind} 登记。 */
@FunctionalInterface
public interface WindField {
    Vec3 at(Vec3 world);
}
