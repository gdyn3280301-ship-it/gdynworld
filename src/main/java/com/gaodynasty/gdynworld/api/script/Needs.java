package com.gaodynasty.gdynworld.api.script;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 建筑 / NPC 现在需要什么（脚本的 {@code needs} 里往这里填）。只说「要什么、要多少、多急、接受哪些渠道」，
 * 不管从哪来、谁去拿，那是调度的事。
 * <pre>{@code
 * public void needs(BuildingInstance b, Needs out) {
 *     long wheat = Gdyn.Stocks.amount(b, Res.item(Items.WHEAT));
 *     if (wheat < 32) out.need(Res.item(Items.WHEAT), 32 - wheat).priority(5);
 * }
 * }</pre>
 */
public final class Needs {
    /** 一条需求。默认优先级 0（越大越先），接受搬运和远程。 */
    public static final class Need {
        public final Res res;
        public final long amount;
        int priority;
        final Set<Channel> channels = EnumSet.of(Channel.HAUL, Channel.REMOTE);

        Need(Res res, long amount) {
            this.res = res;
            this.amount = amount;
        }

        /** 多急（精确的数）：越大越先满足。一般用 {@link #urgency(Urgency)} 的档位就够了。 */
        public Need priority(int p) {
            priority = p;
            return this;
        }

        /** 多急：{@link Urgency#LOW} 有空再说 … {@link Urgency#CRITICAL} 十万火急。急的能叫走正在做不急的调度活的人。 */
        public Need urgency(Urgency u) {
            priority = u.priority;
            return this;
        }

        public Urgency urgency() {
            return Urgency.of(priority);
        }

        /** 只接受这些渠道。 */
        public Need via(Channel... cs) {
            channels.clear();
            channels.addAll(List.of(cs));
            return this;
        }

        public int priority() {
            return priority;
        }

        public Set<Channel> channels() {
            return channels;
        }
    }

    private final List<Need> list = new ArrayList<>();

    public Need need(Res res, long amount) {
        Need n = new Need(res, amount);
        if (amount > 0) {
            list.add(n);
        }
        return n;
    }

    public List<Need> list() {
        return list;
    }
}
