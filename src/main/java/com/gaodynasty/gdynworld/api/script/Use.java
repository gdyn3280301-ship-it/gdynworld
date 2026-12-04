package com.gaodynasty.gdynworld.api.script;

/**
 * 技能 / 交互 / 入住给谁用。默认 {@link #SELF}：只有自己这一方。
 * <ul>
 *   <li>{@link #SELF}：只有自己这一方；</li>
 *   <li>{@link #ALLIES}：自己和友好阵营（比如「呼叫增援」让盟友也能叫）；</li>
 *   <li>{@link #ANYONE}：谁都能用（比如「招降」，敌人也能点）。</li>
 * </ul>
 * 无主的（{@link Relation#NONE}）谁都能用——它不属于任何人。想独占就去占领它。
 */
public enum Use {
    SELF(Relation.mask(Relation.SELF, Relation.NONE)),
    ALLIES(Relation.mask(Relation.SELF, Relation.ALLY, Relation.NONE)),
    ANYONE(Relation.mask(Relation.values()));

    private final int mask;

    Use(int mask) {
        this.mask = mask;
    }

    /** 允许哪些关系（{@link Relation#bit()} 的位掩码）。 */
    public int mask() {
        return mask;
    }

    public boolean allows(Relation r) {
        return (mask & r.bit()) != 0;
    }

    /** 两个里更宽的那个。 */
    public static Use wider(Use a, Use b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }
}
