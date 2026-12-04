package com.gaodynasty.gdynworld.api.script;

/**
 * 「能不能用」的回答，技能和交互的判断都返回它：
 * <ul>
 *   <li>{@link #ready()}：能用；</li>
 *   <li>{@link #disabled(String)}：现在不能用，按钮 / 菜单项变灰，鼠标指着、点了都会说原因（语言键）；</li>
 *   <li>{@link #hidden()}：根本不显示（比如还没学会、这个 NPC 不是这个职业）。</li>
 * </ul>
 */
public record Usable(State state, String reason, int readyCount, int totalCount) {
    public Usable(State state, String reason) {
        this(state, reason, -1, -1);
    }

    public enum State { READY, DISABLED, HIDDEN }

    public static final Usable READY = new Usable(State.READY, "");
    public static final Usable HIDDEN = new Usable(State.HIDDEN, "");

    public static Usable ready() {
        return READY;
    }

    /** 不能用，原因是这个语言键。 */
    public static Usable disabled(String reasonKey) {
        return new Usable(State.DISABLED, reasonKey == null ? "" : reasonKey);
    }

    public static Usable hidden() {
        return HIDDEN;
    }

    /** 条件成立就能用，否则不能用并给出原因。 */
    public static Usable when(boolean ok, String reasonKey) {
        return ok ? READY : disabled(reasonKey);
    }

    public boolean isReady() {
        return state == State.READY;
    }

    public boolean isHidden() {
        return state == State.HIDDEN;
    }

    /** 为选择树预览提供人数，保留本次判断的可用状态和失败原因。 */
    public Usable withCounts(int readyCount, int totalCount) {
        if (readyCount < 0 || readyCount > totalCount) {
            throw new IllegalArgumentException("Invalid skill participant counts");
        }
        return new Usable(state, reason, readyCount, totalCount);
    }
}
