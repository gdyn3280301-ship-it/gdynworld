package com.gaodynasty.gdynworld.internal.client.control;

/**
 * 客户端记录《星际争霸》式攻击指令状态。按 A 或攻击按钮后进入 {@link #armed}。下一次左键点击时，若光标下有单位则强制攻击该单位，若点在地面则攻击移动至该处。
 * {@link #hoveredTarget} 是点击将攻击的实体，以红框标出。
 */
final class ControlAttack {
    static boolean armed;
    static int hoveredTarget = -1;

    private ControlAttack() {}

    static void toggle() {
        if (!ControlSelection.isEmpty()) {
            armed = !armed;
        }
    }
}
