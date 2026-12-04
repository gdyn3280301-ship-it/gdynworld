package com.gaodynasty.gdynworld.api.script;

/**
 * 需求有多急（{@link Needs.Need#urgency}）。不只是排先后：
 * <ul>
 *   <li>越急的越先配到供给；</li>
 *   <li>更急的能把正在做<b>更不急的自主的事</b>的 NPC 叫过来（比如工地缺料，让正在给仓库补货的人先送料）；
 *       {@link #CRITICAL} 还会找得更远。调度的活不会打断玩家的命令（自动技能 / {@link Autonomy#propose} 的十万火急才会）；</li>
 *   <li>听令（H）的 NPC 不接任何调度的活。</li>
 * </ul>
 * 想更细可以直接用 {@link Needs.Need#priority(int)}（数越大越急），档位只是几个常用的数。
 */
public enum Urgency {
    /** 有空再说（日常补货）。 */
    LOW(1),
    /** 一般（默认的建筑需求、修建筑）。 */
    NORMAL(5),
    /** 急（工地等料、快饿了）。 */
    HIGH(10),
    /** 十万火急（饿得快死了）。 */
    CRITICAL(20);

    public final int priority;

    Urgency(int priority) {
        this.priority = priority;
    }

    /** 这个优先级落在哪一档。 */
    public static Urgency of(int priority) {
        Urgency out = LOW;
        for (Urgency u : values()) {
            if (priority >= u.priority) {
                out = u;
            }
        }
        return out;
    }

}
