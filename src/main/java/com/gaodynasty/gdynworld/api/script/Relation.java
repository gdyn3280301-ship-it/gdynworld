package com.gaodynasty.gdynworld.api.script;

/**
 * 两方之间的关系。「一方」是归属键：有阵营是这个阵营，没阵营是这个主人自己。
 * <ul>
 *   <li>{@link #SELF} 自己这一方；</li>
 *   <li>{@link #ALLY} 友好阵营（结盟）；</li>
 *   <li>{@link #NEUTRAL} 中立阵营：是有阵营的，只是两边约好不打；</li>
 *   <li>{@link #HOSTILE} 敌对（两个不同的阵营默认就是敌对）；</li>
 *   <li>{@link #NONE} 无阵营：至少一边根本不属于任何人——主要是<b>无主的建筑</b>（野外的、没人放的），以及无主 NPC。
 *       <b>无阵营不是中立阵营</b>；没加入阵营的玩家也不是无阵营，他自己算一方。</li>
 * </ul>
 * 阵营之间的关系用 {@code /lordera faction relation <阵营> <阵营> ally|neutral|hostile} 改。
 */
public enum Relation {
    SELF, ALLY, NEUTRAL, HOSTILE, NONE;

    public int bit() {
        return 1 << ordinal();
    }

    /** 几种关系的位掩码。 */
    public static int mask(Relation... rs) {
        int m = 0;
        for (Relation r : rs) {
            m |= r.bit();
        }
        return m;
    }

    /** 友好（自己或盟友）。 */
    public boolean friendly() {
        return this == SELF || this == ALLY;
    }
}
