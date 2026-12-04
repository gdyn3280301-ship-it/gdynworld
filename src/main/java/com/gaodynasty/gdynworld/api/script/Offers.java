package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 建筑能提供什么（建筑脚本的 {@code provides} 里往这里填）。
 * <ul>
 *   <li>库存类（物品、液体、电、自定义）：调度直接从这座建筑的库存里拿，不用写别的；</li>
 *   <li>状态值、服务（饱食度、治疗……）：要写 {@link Offer#serve}——NPC 上门时怎么给它（比如吃掉一份食物、补饱食度）。</li>
 * </ul>
 * <pre>{@code
 * public void provides(BuildingInstance b, Offers out) {
 *     long bread = Gdyn.Stocks.amount(b, Res.item(Items.BREAD));
 *     out.offer(Res.stat("lordera_combat:hunger"), bread * 5).via(Channel.VISIT).serve((npc, amount) -> { 吃掉一个面包; return 5; });
 * }
 * }</pre>
 */
public final class Offers {
    /** 上门的服务：给这个 NPC 最多 {@code amount}，返回实际给了多少（0 表示这次没给成）。 */
    @FunctionalInterface
    public interface Service {
        long serve(GdynNpc npc, long amount);
    }

    public static final class Offer {
        public final Res res;
        public final long amount;
        final Set<Channel> channels;
        @Nullable
        Service service;
        boolean anyone;

        Offer(Res res, long amount) {
            this.res = res;
            this.amount = amount;
            this.channels = res.isStock() ? EnumSet.of(Channel.HAUL) : EnumSet.of(Channel.VISIT);
        }

        /** 用哪些渠道提供（库存默认搬运，状态 / 服务默认上门）。 */
        public Offer via(Channel... cs) {
            channels.clear();
            channels.addAll(List.of(cs));
            return this;
        }

        /** 上门时怎么服务（状态值、服务类必须写）。 */
        public Offer serve(Service s) {
            service = s;
            return this;
        }

        /** 别的阵营也可以来用（默认只给自己这一方）。 */
        public Offer toAnyone() {
            anyone = true;
            return this;
        }

        public Set<Channel> channels() {
            return channels;
        }

        @Nullable
        public Service service() {
            return service;
        }

        public boolean forAnyone() {
            return anyone;
        }
    }

    private final List<Offer> list = new ArrayList<>();

    public Offer offer(Res res, long amount) {
        Offer o = new Offer(res, amount);
        if (amount > 0) {
            list.add(o);
        }
        return o;
    }

    public List<Offer> list() {
        return list;
    }
}
