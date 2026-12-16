package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.IntentTable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 一个正在进行的预告（「要打这里了，还有几刻落下」）的句柄。数据在核心的表里，句柄只是槽位号加代数：预告结束、槽位给了别人以后，
 * 旧句柄 {@link #alive()} 是 false，读到的都是空值，不会读到别人的。可以放心存着、放进 lambda 里。
 * <p>
 * 改动（{@link #move}、{@link #retime}……）攒到这一刻末尾一起同步、一起通知 AI，同一刻改几次只发一次。
 */
public record Intent(long handle) {
    /** 为什么结束。 */
    public enum End { IMPACT, WITHDRAWN }

    public boolean alive() {
        return IntentTable.alive(handle);
    }

    @Nullable
    public IntentSpec spec() {
        return IntentTable.spec(handle);
    }

    public PartSet tags() {
        IntentSpec s = spec();
        return s != null ? s.tags() : PartSet.EMPTY;
    }

    public boolean hasTag(String tag) {
        return tags().has(tag);
    }

    @Nullable
    public ServerLevel level() {
        return IntentTable.level(handle);
    }

    /** 施放者（不在了是 null）。 */
    @Nullable
    public Entity caster() {
        return IntentTable.caster(handle);
    }

    /** 指定的目标（单体技能；没有是 null）。 */
    @Nullable
    public LivingEntity target() {
        return IntentTable.target(handle);
    }

    /** 现在的位置（跟着实体的就是实体脚下）。 */
    public Vec3 pos() {
        return IntentTable.pos(handle);
    }

    /** 朝向（单位向量）。 */
    public Vec3 dir() {
        return IntentTable.dir(handle);
    }

    /** 线的终点（{@code pos + dir × 长度}；不是线就是 pos）。 */
    public Vec3 end() {
        return IntentTable.end(handle);
    }

    /** 开始、落地的游戏刻。 */
    public long start() {
        return IntentTable.start(handle);
    }

    public long impactAt() {
        return IntentTable.impact(handle);
    }

    public int ticksLeft() {
        return IntentTable.ticksLeft(handle);
    }

    /** 0 刚预告 → 1 落地。 */
    public float progress() {
        return IntentTable.progress(handle);
    }

    /** 第 {@code i}（0~3）个运行时参数（同步给客户端，着色器 / 客户端脚本按需用）。 */
    public float param(int i) {
        return IntentTable.param(handle, i);
    }

    /** 这个实体在范围里吗（或者就是指定的目标）。 */
    public boolean covers(Entity e) {
        return IntentTable.covers(handle, e);
    }

    /** 现在范围里的活体（落地时算命中用；和画的、AI 判断的是同一个形状）。 */
    public List<LivingEntity> hits() {
        return IntentTable.hits(handle, e -> true);
    }

    public List<LivingEntity> hits(Predicate<LivingEntity> filter) {
        return IntentTable.hits(handle, filter);
    }

    /** 范围里施放者的敌人（{@link Sides#enemy}；没有施放者时是全部）。 */
    public List<LivingEntity> hitEnemies() {
        Entity c = caster();
        return hits(e -> c == null ? e.isAlive() : Sides.enemy(c, e));
    }

    // ---- 改 ----

    /** 挪到这里（不再跟着实体）。 */
    public Intent move(Vec3 at) {
        IntentTable.move(handle, at);
        return this;
    }

    public Intent face(Vec3 dir) {
        IntentTable.face(handle, dir);
        return this;
    }

    /** 跟着这个实体走（位置取它脚下）。 */
    public Intent follow(Entity e) {
        IntentTable.follow(handle, e);
        return this;
    }

    /** 不跟了，停在现在的位置（「先追着你，最后锁定」）。 */
    public Intent lock() {
        IntentTable.move(handle, pos());
        return this;
    }

    public Intent target(@Nullable LivingEntity e) {
        IntentTable.target(handle, e);
        return this;
    }

    /** 改成从现在起 {@code ticks} 刻后落地（已经约好的反应跟着挪）。 */
    public Intent retime(int ticks) {
        IntentTable.retime(handle, ticks);
        return this;
    }

    public Intent param(int i, double value) {
        IntentTable.param(handle, i, (float) value);
        return this;
    }

    /** 落地时（核心到点调；也可以 {@link #impactNow}）。回调里句柄还有效，回调完才结束。 */
    public Intent onImpact(Consumer<Intent> action) {
        IntentTable.onEnd(handle, End.IMPACT, action);
        return this;
    }

    /** 被撤回时（施放被打断、脚本撤回）。 */
    public Intent onWithdraw(Consumer<Intent> action) {
        IntentTable.onEnd(handle, End.WITHDRAWN, action);
        return this;
    }

    /** 撤回：客户端收掉，约好的反应取消。 */
    public void withdraw() {
        IntentTable.end(handle, End.WITHDRAWN);
    }

    /** 现在就落地（弹道提前打中了之类）。 */
    public void impactNow() {
        IntentTable.end(handle, End.IMPACT);
    }

    /**
     * 约一个反应：落地前 {@code lead} 刻做 {@code action}（已经不到 {@code lead} 刻就下一刻做）。预告撤回、改时间、{@code who} 没了都跟着处理；
     * 同一个人对同一个预告再约一次是替换。到点时还在不在范围里由脚本自己判断（{@link #covers}）。返回约上没有（预告已经结束是 false）。
     */
    public boolean react(LivingEntity who, int lead, Runnable action) {
        return react("", who, lead, action);
    }

    /** 同上，{@code key} 区分同一个人的几种反应（躲、挡、喊人）。 */
    public boolean react(String key, LivingEntity who, int lead, Runnable action) {
        return IntentTable.react(handle, key, who, lead, action);
    }

    /** 拿着一个预告的格子：行为树里先预告、后面的步骤再用它（见 {@link Intents#during}）。 */
    public static final class Ref {
        @Nullable
        private Intent intent;

        @Nullable
        public Intent get() {
            return intent;
        }

        public void set(@Nullable Intent intent) {
            this.intent = intent;
        }

        /** 有、而且还没结束。 */
        public boolean alive() {
            return intent != null && intent.alive();
        }
    }
}
