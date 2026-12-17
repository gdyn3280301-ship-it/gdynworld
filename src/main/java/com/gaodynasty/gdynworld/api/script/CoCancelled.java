package com.gaodynasty.gdynworld.api.script;

/**
 * 协程被取消时从挂起点抛出（继承 {@code Error}：{@code catch (Exception)} 吞不掉，{@code finally} 照常执行）。不要 catch 它。
 */
public final class CoCancelled extends Error {
    public static final CoCancelled INSTANCE = new CoCancelled();

    private CoCancelled() {
        super("coroutine cancelled", null, false, false);
    }
}
