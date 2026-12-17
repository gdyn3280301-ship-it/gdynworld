package com.gaodynasty.gdynworld.api.script;

import org.jetbrains.annotations.Nullable;

/** 协程里 {@code await} 的子行为失败了（{@link #reason} 是失败原因的语言键，可能是 null）。可以 catch；不 catch 协程就以这个原因失败。 */
public final class CoFailed extends RuntimeException {
    @Nullable
    private final String reason;

    public CoFailed(@Nullable String reason) {
        super(reason == null ? "failed" : reason, null, false, false);
        this.reason = reason;
    }

    @Nullable
    public String reason() {
        return reason;
    }
}
