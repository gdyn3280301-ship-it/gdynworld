package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;

/** 零件上划出来能放方块的一块平面：中心在 {@code at}，自己的 +Y 朝外。 */
public record BuildArea(String part, Pose at, double width, double depth) {}
