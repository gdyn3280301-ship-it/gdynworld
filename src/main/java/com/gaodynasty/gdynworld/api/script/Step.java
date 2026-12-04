package com.gaodynasty.gdynworld.api.script;

/**
 * 在脚本里声明一个稳定的步骤 ID，别的脚本可以在这一步前后或周围插入（{@code @At(step = "id")}）：
 * <pre>{@code
 * Path p = Step.mark("lordera:move/plan", Paths.plan(npc, to));
 * }</pre>
 * 没有人改写时它什么都不做，直接返回值。ID 建议带命名空间。
 */
public final class Step {
    private Step() {}

    public static <T> T mark(String id, T value) {
        return value;
    }
}
