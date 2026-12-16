package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.network.AnimPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * 服务端放动作动画（进食、挖掘、施法、趴下……）。NPC、玩家都行（玩家用原版人形模型，按同样的骨骼名
 * {@code head} {@code body} {@code right_arm} {@code left_arm} {@code right_leg} {@code left_leg} 套；程序动画只给 NPC）。只同步动画 ID、起始刻、实例号；动画本身（骨骼轨道、优先级）由客户端脚本注册
 * （{@code ClientAnimations.register}）。空闲、走路这类默认姿势客户端按状态自己算，不用放。
 * <pre>{@code
 * int inst = NpcAnimation.play(npc, ResourceLocation.parse("gdynworld:npc/eat_right"), 32);   // 32 刻后自己结束
 * NpcAnimation.stop(npc, inst);                                                                 // 或者提前停
 * }</pre>
 * 只在变化时发给正在看这个实体的玩家（玩家自己也收）；开始看见时补发它正在放的。要配原版姿势（爬行、游泳）和身体部位占用，用 {@link Actions}。
 */
public final class NpcAnimation {
    /** 一个正在放的动作：动画 ID、起始游戏刻、实例号（同一动画放两次也分得开）、结束刻（-1 = 等 stop）、定义版本（0 = 客户端本地的动画）。 */
    public record Playing(ResourceLocation id, long start, int instance, long end, int version) {}

    private static int nextInstance = 1;

    private NpcAnimation() {}

    /** NPC 以外的实体正在放的（两端各一份，实体没了自己丢）。 */
    private static final java.util.Map<LivingEntity, List<Playing>> OTHERS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** 这个实体正在放的动作（可能含刚过期的）。 */
    public static List<Playing> of(LivingEntity e) {
        return e instanceof GdynNpc npc ? npc.playingAnimations : OTHERS.getOrDefault(e, List.of());
    }

    /** 引擎用：换掉整份列表（服务端放 / 客户端收到同步）。 */
    public static void set(LivingEntity e, List<Playing> list) {
        if (e instanceof GdynNpc npc) {
            npc.playingAnimations = list;
        } else if (list.isEmpty()) {
            OTHERS.remove(e);
        } else {
            OTHERS.put(e, list);
        }
    }

    /** 放一个动作动画，{@code durationTicks} 后自动结束（≤ 0 就一直放到 stop）。返回实例号。 */
    public static int play(LivingEntity npc, ResourceLocation id, int durationTicks) {
        long now = npc.level().getGameTime();
        int instance = nextInstance++;
        List<Playing> list = live(npc, now);
        list.add(new Playing(id, now, instance, durationTicks > 0 ? now + durationTicks : -1, AnimationDefs.version(id)));   // 服务端声明的带上版本
        set(npc, List.copyOf(list));
        AnimPayload.send(npc);
        return instance;
    }

    /**
     * 持续做的动作（挖掘、施法）：每刻调一次。没在放就开始放；在放就延长同一个实例（不从头开始，不会一顿一顿），
     * 快到期才发一次同步。不再调用以后最多 {@code ticks} 刻自己结束。
     */
    public static void keep(LivingEntity npc, ResourceLocation id, int ticks) {
        long now = npc.level().getGameTime();
        List<Playing> list = live(npc, now);
        for (int i = 0; i < list.size(); i++) {
            Playing p = list.get(i);
            if (p.id().equals(id)) {
                if (p.end() >= 0 && p.end() - now < 5) {   // 快到期：延长，发一次
                    list.set(i, new Playing(id, p.start(), p.instance(), now + ticks, p.version()));
                    set(npc, List.copyOf(list));
                    AnimPayload.send(npc);
                }
                return;
            }
        }
        play(npc, id, ticks);
    }

    /** 停掉一个实例。 */
    public static void stop(LivingEntity npc, int instance) {
        List<Playing> list = live(npc, npc.level().getGameTime());
        if (list.removeIf(p -> p.instance() == instance)) {
            set(npc, List.copyOf(list));
            AnimPayload.send(npc);
        }
    }

    /** 停掉这个动画的所有实例。 */
    public static void stop(LivingEntity npc, ResourceLocation id) {
        List<Playing> list = live(npc, npc.level().getGameTime());
        if (list.removeIf(p -> p.id().equals(id))) {
            set(npc, List.copyOf(list));
            AnimPayload.send(npc);
        }
    }

    /** 还没到期的（顺手清掉过期的）。 */
    private static List<Playing> live(LivingEntity npc, long now) {
        List<Playing> list = new ArrayList<>();
        for (Playing p : of(npc)) {
            if (p.end() < 0 || p.end() > now) {
                list.add(p);
            }
        }
        return list;
    }
}
