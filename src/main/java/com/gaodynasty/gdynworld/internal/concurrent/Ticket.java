package com.gaodynasty.gdynworld.internal.concurrent;

import java.util.function.BooleanSupplier;

/**
 * 一次后台计算的「还算数吗」：交回主线程时查，过期的结果直接丢掉。
 * 比如寻路算完时 NPC 已经死了、换了目标；完整度算完时建筑又被改过（版本号变了）。
 */
@FunctionalInterface
public interface Ticket {
    Ticket ALWAYS = () -> false;

    boolean stale();

    /** 拿下单时的版本号：之后版本变了就过期。 */
    static Ticket version(java.util.function.IntSupplier version) {
        int at = version.getAsInt();
        return () -> version.getAsInt() != at;
    }

    /** 条件不再成立就过期（比如实体被移除）。 */
    static Ticket whileTrue(BooleanSupplier alive) {
        return () -> !alive.getAsBoolean();
    }

    default Ticket and(Ticket other) {
        return () -> stale() || other.stale();
    }
}
