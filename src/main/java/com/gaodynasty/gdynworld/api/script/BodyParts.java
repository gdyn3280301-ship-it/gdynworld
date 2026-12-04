package com.gaodynasty.gdynworld.api.script;

import java.util.ArrayList;
import java.util.List;

/**
 * NPC 的身体资源（现代游戏那种：手和腿各干各的，能边走边射、边走边喝药）。内置手、腿，附属可以注册新的（用命名空间 ID）。
 * 加载时每个分到一位，判断占用用位掩码。
 * <p>
 * 一件事（任务 / 动作）要一次拿到它要的全部部位才开始；拿不到就一个都不拿，等着。结束、失败、取消、出错都会释放。
 * 冲突时按自主决策的优先级（{@link Autonomy}）：更急的把占着的挤掉（被挤掉的暂停，等部位空了接着做），否则排队等。
 */
public final class BodyParts {
    public record Part(String id, long bit) {}

    private static final List<Part> PARTS = new ArrayList<>();

    public static final Part HANDS = register("lordera:hands");
    public static final Part LEGS = register("lordera:legs");

    private BodyParts() {}

    public static synchronized Part register(String id) {
        for (Part p : PARTS) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        if (PARTS.size() >= 64) {
            throw new IllegalStateException("too many body parts");
        }
        Part p = new Part(id, 1L << PARTS.size());
        PARTS.add(p);
        return p;
    }

    /** 几个部位的掩码。 */
    public static long mask(Part... parts) {
        long m = 0;
        for (Part p : parts) {
            m |= p.bit();
        }
        return m;
    }

    /** 全身（手 + 腿）。普通的主任务默认要这个。 */
    public static long whole() {
        return HANDS.bit() | LEGS.bit();
    }
}
