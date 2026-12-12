package com.gaodynasty.gdynworld.internal.mob;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.internal.exec.Branch;
import com.gaodynasty.gdynworld.internal.exec.Executor;
import com.gaodynasty.gdynworld.internal.exec.SharedResources;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 原版和其他模组的 {@link Mob} 的执行器：和 NPC、玩家同一个 {@link Executor}（命令区、常驻区、部位仲裁、守卫、计时……）。
 * 第一次给它下树时才建，同时往它的原版 {@code goalSelector} 里塞两个最高优先级的目标：
 * <ul>
 *   <li>行为树占着腿时占住原版的移动、跳跃、看向控制（原版的游荡、追击这些目标让开）；</li>
 *   <li>命令区有活时占住原版的目标选择（不会自己换目标）。</li>
 * </ul>
 * 没活时两个目标都不生效，原版 AI 照常。只推进有活的。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class MobExec {
    private static final Map<Mob, Executor<Mob>> EXECS = new WeakHashMap<>();
    /** 有活的（每刻推进）。 */
    private static final Set<Mob> ACTIVE = new LinkedHashSet<>();

    private MobExec() {}

    /** 这个生物的执行器（服务端；NPC 用它自己的）。 */
    public static Executor<Mob> of(Mob mob) {
        if (mob instanceof GdynNpc) {
            throw new IllegalArgumentException("NPCs have their own executor");
        }
        Executor<Mob> e = EXECS.get(mob);
        if (e == null) {
            e = new Executor<>(new Host(new WeakReference<>(mob)));
            EXECS.put(mob, e);
            mob.goalSelector.addGoal(Integer.MIN_VALUE + 1, new BodyGoal(mob));
            mob.targetSelector.addGoal(Integer.MIN_VALUE + 1, new OrderGoal(mob));
        }
        ACTIVE.add(mob);
        return e;
    }

    @Nullable
    public static Executor<Mob> ifAny(Mob mob) {
        return EXECS.get(mob);
    }

    /** 被行为树占着的部位。 */
    public static long held(Mob mob) {
        Executor<Mob> e = EXECS.get(mob);
        if (e == null) {
            return 0;
        }
        long m = 0;
        for (Branch<Mob> b : e.commands()) {
            m |= b.held();
        }
        for (Branch<Mob> b : e.residents()) {
            m |= b.held();
        }
        return m;
    }

    private record Host(WeakReference<Mob> ref) implements Executor.Host<Mob> {
        @Override
        public Mob actor() {
            return ref.get();
        }

        @Override
        public long whole() {
            return BodyParts.whole();
        }

        @Override
        public SharedResources shared() {
            Mob m = ref.get();
            return m != null && m.level() instanceof ServerLevel level ? SharedResources.get(level) : null;
        }

        @Override
        public void released(long mask) {
            Mob m = ref.get();
            if (m != null && (mask & BodyParts.LEGS.bit()) != 0) {
                m.getNavigation().stop();   // 交出腿：停下（恢复时节点重新找路）
            }
        }
    }

    /** 行为树占着腿：原版移动类目标让开。 */
    private static final class BodyGoal extends Goal {
        private final Mob mob;

        BodyGoal(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            return (held(mob) & BodyParts.LEGS.bit()) != 0;
        }

        @Override
        public boolean isInterruptable() {
            return false;
        }
    }

    /** 命令区有活：原版的目标选择让开。 */
    private static final class OrderGoal extends Goal {
        private final Mob mob;

        OrderGoal(Mob mob) {
            this.mob = mob;
            setFlags(EnumSet.of(Flag.TARGET));
        }

        @Override
        public boolean canUse() {
            Executor<Mob> e = EXECS.get(mob);
            return e != null && e.hasOrders();
        }

        @Override
        public boolean isInterruptable() {
            return false;
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Mob mob : new ArrayList<>(ACTIVE)) {
            Executor<Mob> e = EXECS.get(mob);
            if (e == null || mob.isRemoved() || !mob.isAlive()) {
                ACTIVE.remove(mob);
                continue;
            }
            if (!e.hasWork()) {
                ACTIVE.remove(mob);   // 没活了：不再每刻看它，下次下树再加回来
                continue;
            }
            e.tick();
        }
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Mob mob) {
            Executor<Mob> e = EXECS.get(mob);
            if (e != null) {
                e.clear();
            }
        }
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof Mob mob && !(mob instanceof GdynNpc)) {
            Executor<Mob> e = EXECS.remove(mob);
            ACTIVE.remove(mob);
            if (e != null) {
                e.clear();   // 卸载、换维度：撤掉（行为树不存档，和 NPC 一样）
            }
        }
    }
}
