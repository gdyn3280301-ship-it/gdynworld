package com.gaodynasty.gdynworld.internal.co;

/** 改写出来的协程体（{@code 方法名$co...(CoFrame)}），由 {@code invokedynamic} 造成这个接口。 */
@FunctionalInterface
public interface CoBody {
    void run(CoFrame frame);
}
