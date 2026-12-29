package com.gaodynasty.gdynworld.internal.physics.movement;

/** Lazy rows in section-local coordinates. Low bits = ordinary cubes, high bits = unsafe. */
public interface GroundRows {
    int gdynworld$revision();
    boolean gdynworld$clear(int halo, int inside, int start, int end, int near, int far,
                            int low, int high, int feet, int top);
    int gdynworld$groundRow(int y, int z);
}
