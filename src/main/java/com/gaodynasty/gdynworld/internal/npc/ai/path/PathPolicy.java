package com.gaodynasty.gdynworld.internal.npc.ai.path;

/**
 * What an NPC may do to the world to get somewhere (set by the order it carries out).
 * Safety rules apply whatever the policy: only natural blocks are dug, only cheap blocks are placed,
 * never inside buildings, never next to liquids, never block entities.
 */
public enum PathPolicy {
    /** Plain vanilla walking. */
    NONE(false, false),
    /** May bridge gaps and jump-place up (place blocks), not dig. */
    BRIDGE(false, true),
    /** May dig through and place (workers on their way to work). */
    DIG_AND_BRIDGE(true, true);

    public final boolean dig;
    public final boolean place;

    PathPolicy(boolean dig, boolean place) {
        this.dig = dig;
        this.place = place;
    }
}
