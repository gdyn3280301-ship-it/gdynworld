package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

/**
 * A skill with its own logic, declared as a nested class of a script and marked {@link Effect}.
 * One instance exists per attachment of the script (each NPC / building has its own state).
 * <p>
 * Override {@link #cast} (what it does), optionally {@link #canCast} + {@link #reason} (hard
 * conditions). Set cooldown / mana / interval in the constructor or an initializer block, or with
 * the {@link Effect} annotation. Events (kills, damage...) are not here: they belong to the script,
 * which can reach its skills with {@code skill(MySkill.class)} and e.g. call {@link #resetCooldown()}.
 * Everything here is shown to players by the skill buttons (cooldown, usable or not, why not).
 *
 * @param <O> the owner: {@code GdynNpc} or {@code BuildingInstance}
 */
public abstract class Skill<O> {
    private int cooldownTicks;
    private int manaCost;
    private int intervalTicks;
    private long readyAt;
    /** Game time source, set by the engine. */
    private java.util.function.LongSupplier clock = () -> 0L;

    /** What the skill does. */
    public abstract void cast(O owner);

    /** Hard condition: the skill can only be used while this is true. */
    public boolean canCast(O owner) {
        return true;
    }

    /** Lang key telling why {@link #canCast} is false (shown on the button), or null. */
    @Nullable
    public String reason(O owner) {
        return null;
    }

    protected final void cooldown(int ticks) {
        this.cooldownTicks = Math.max(0, ticks);
    }

    protected final void manaCost(int mana) {
        this.manaCost = Math.max(0, mana);
    }

    /** Makes it passive: fires on its own every {@code ticks} ticks while it can be cast. */
    protected final void interval(int ticks) {
        this.intervalTicks = Math.max(0, ticks);
    }

    public final void resetCooldown() {
        readyAt = 0L;
    }

    /** Starts the cooldown now (the engine does this after each use). */
    public final void startCooldown() {
        readyAt = clock.getAsLong() + cooldownTicks;
    }

    public final int cooldownLeft() {
        return (int) Math.max(0L, readyAt - clock.getAsLong());
    }

    public final boolean isReady() {
        return cooldownLeft() == 0;
    }

    public final int cooldownTicks() {
        return cooldownTicks;
    }

    public final int manaCost() {
        return manaCost;
    }

    public final int intervalTicks() {
        return intervalTicks;
    }

    public final boolean isPassive() {
        return intervalTicks > 0;
    }

    // ---- engine side ----

    /** Engine use only. */
    public final void attachClock(java.util.function.LongSupplier clock) {
        this.clock = clock;
    }

    /** Engine use only: annotation values apply unless the skill set its own. */
    public final void applyDefaults(Effect effect) {
        if (cooldownTicks == 0) {
            cooldownTicks = Math.max(0, effect.cooldown());
        }
        if (manaCost == 0) {
            manaCost = Math.max(0, effect.mana());
        }
        if (intervalTicks == 0) {
            intervalTicks = Math.max(0, effect.interval());
        }
    }
}
