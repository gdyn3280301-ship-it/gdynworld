package com.gaodynasty.gdynworld.internal.client;

import java.util.concurrent.Callable;

/**
 * 光影包开没开的判断，不认识 Iris，也不碰 Minecraft：怎么找接口、怎么问都由外面给。
 * 找不到接口按「不知道」处理（让出），前 20 帧每帧再找，之后每 600 帧找一次；问的时候出错就当接口丢了，重新找。
 */
public final class ShaderPackState {
    public enum State { NONE, OFF, ON, UNKNOWN }

    /** 找接口：找到返回「现在开着吗」，没找到返回 null 或者抛错。 */
    public interface Finder {
        Callable<Boolean> find() throws Exception;
    }

    private final Finder finder;
    private Callable<Boolean> query;
    private int frames, attempts, retryAt;

    /** @param finder 没装光影模组传 null，永远是 {@link State#NONE} */
    public ShaderPackState(Finder finder) {
        this.finder = finder;
    }

    /** 每个主帧问一次。 */
    public State frame() {
        frames++;
        if (finder == null) return State.NONE;
        if (query == null) {
            if (frames < retryAt) return State.UNKNOWN;
            attempts++;
            retryAt = frames + (attempts < 20 ? 1 : 600);
            try {
                query = finder.find();
            } catch (Exception | LinkageError e) {
                query = null;
            }
            if (query == null) return State.UNKNOWN;
        }
        try {
            return query.call() ? State.ON : State.OFF;
        } catch (Exception | LinkageError e) {
            query = null;
            retryAt = frames + 600;
            return State.UNKNOWN;
        }
    }
}
