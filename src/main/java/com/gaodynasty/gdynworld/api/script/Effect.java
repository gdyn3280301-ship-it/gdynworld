package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a skill ("effect" in the broad sense: active or passive, for NPCs and buildings alike).
 * <ul>
 *   <li>On a method of a script: a simple skill. Its id is the method name. The method takes the
 *       owner ({@code GdynNpc} for NPC scripts, {@code BuildingInstance} for building scripts).</li>
 *   <li>On a nested class extending {@link Skill}: a skill with its own logic and state (custom
 *       cooldowns, conditions...). Its id is the class name.</li>
 * </ul>
 * {@code interval > 0} makes it passive (it fires on its own every {@code interval} ticks while its
 * condition holds); otherwise it is active (cast by an order, shown as a button).
 * <p>
 * Display text comes from the scripts' lang files: {@code effect.<Script>.<id>} (name) and
 * {@code effect.<Script>.<id>.desc} (description).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface Effect {
    /** Passive: fire every this many ticks (0 = active skill). */
    int interval() default 0;

    /** Cooldown in ticks after each use. */
    int cooldown() default 0;

    /** Mana it costs (NPCs only). */
    int mana() default 0;

    /**
     * Method form only: name of a method of the same script that returns {@code boolean} and takes
     * the owner; the skill can only be used while it returns true (e.g. "health below 10").
     */
    String when() default "";

    /** Method form only: lang key shown when {@link #when()} is false (e.g. why it can't be cast). */
    String reason() default "";
}
