package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.EffectScript;
import com.gaodynasty.gdynworld.api.script.SkillTags;
import com.gaodynasty.gdynworld.internal.slot.effect.EffectSlots;
import com.gaodynasty.gdynworld.internal.slot.effect.SlotEffect;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 限时挂载 = 原版药水效果。脚本自己不计时：效果开始（加上、刷新）时挂上这份脚本，效果结束（到期、{@code /effect clear}、牛奶、
 * 被驱散……原版所有移除都走 {@code LivingEntity.onEffectRemoved}）时摘掉。挂载实例里的截止刻只是记录，不用来结束。
 * <p>
 * 脚本按 {@code @Script(tags)} 进增益（{@code buff}）、减益（{@code debuff} 及下级，比如 {@code control}）或中性池，
 * 名字是脚本名，颜色和图标是 {@link EffectScript#color()} / {@link EffectScript#icon()}。
 */
public final class ScriptEffects {
    /** 这份挂载是效果带来的：效果结束时连挂载记录一起摘掉。 */
    static final String TEMPORARY = "lordera:temporary";

    private ScriptEffects() {}

    /** 一个脚本当效果显示的样子。 */
    public record Look(String name, int color, String icon) {}

    public static Look look(String scriptId) {
        ScriptType t = ScriptRuntime.type(scriptId);
        if (t == null) {
            return new Look(scriptId.substring(scriptId.lastIndexOf('/') + 1), 0, "");
        }
        return new Look(t.name, t.color, t.icon);
    }

    /** 这个脚本该进哪个池子。 */
    static EffectSlots.Pool poolOf(String scriptId) {
        ScriptType t = ScriptRuntime.type(scriptId);
        if (t != null) {
            for (String tag : t.tags) {
                if (SkillTags.is(tag, SkillTags.DEBUFF)) {
                    return EffectSlots.Pool.HARMFUL;
                }
            }
            for (String tag : t.tags) {
                if (SkillTags.is(tag, SkillTags.BUFF)) {
                    return EffectSlots.Pool.BENEFICIAL;
                }
            }
        }
        return EffectSlots.Pool.NEUTRAL;
    }

    /** 供酿造用，复用同一个效果的分类和存档映射。 */
    @Nullable
    public static SlotEffect claim(net.minecraft.server.MinecraftServer server, String scriptId) {
        ScriptType type = ScriptRuntime.type(scriptId);
        return type == null || type.effectTarget == null ? null : EffectSlots.claim(server, type.id, poolOf(type.id));
    }

    @Nullable
    private static Holder<MobEffect> holder(LivingEntity e, String scriptId) {
        if (e.getServer() == null) {
            return null;
        }
        ScriptType t = ScriptRuntime.type(scriptId);
        SlotEffect s = EffectSlots.find(e.getServer(), t != null ? t.id : scriptId);
        return s == null ? null : s.pool.holder(s.index);
    }

    /** 这个实体身上这个脚本的效果（没有返回 null）：等级、剩余时间都在里面。 */
    @Nullable
    public static MobEffectInstance instance(LivingEntity e, String scriptId) {
        Holder<MobEffect> h = holder(e, scriptId);
        return h == null ? null : e.getEffect(h);
    }

    static boolean present(LivingEntity e, String scriptId) {
        return instance(e, scriptId) != null;
    }

    /** 原版免疫检查通过后，对已绑定的效果运行挂载仲裁。返回 null 代表拒绝。 */
    @Nullable
    public static MobEffectInstance prepare(LivingEntity entity, MobEffectInstance instance, @Nullable Entity source) {
        if (entity.level().isClientSide || !(instance.getEffect().value() instanceof SlotEffect slot)) {
            return instance;
        }
        String id = slot.boundId();
        ScriptType type = id == null ? null : ScriptRuntime.type(id);
        if (type == null || type.effectTarget == null || !type.effectTarget.isInstance(entity)) {
            return null;
        }
        var edit = ScriptRuntime.arbitrateEnable(entity, id, instance.getDuration(), source);
        if (edit.rejected()) {
            return null;
        }
        int ticks = edit.ticks();
        if (ticks == instance.getDuration()) {
            return instance;
        }
        return new MobEffectInstance(instance.getEffect(), ticks == -1 ? -1 : Math.max(1, ticks),
                instance.getAmplifier(), instance.isAmbient(), instance.isVisible(), instance.showIcon());
    }

    /** 效果加上（{@code fresh}）或被原版换成新的：没挂就挂上一份临时的，记下截止刻，调效果脚本的开始 / 刷新。 */
    public static void started(LivingEntity e, SlotEffect effect, MobEffectInstance inst, boolean fresh) {
        String id = effect.boundId();
        var server = e.getServer();
        if (id == null || server == null || inst != e.getEffect(inst.getEffect())) {
            return;
        }
        AttachmentList list = ScriptRuntime.listOf(e);
        AttachmentList.Rec rec = list.find(id);
        if (rec == null) {
            rec = list.add(server, id, false);
            rec.on = false;
            rec.state.putBoolean(TEMPORARY, true);
        }
        if (!inst.isInfiniteDuration()) {
            rec.state.putLong(ScriptRuntime.UNTIL_KEY, ((ServerLevel) e.level()).getGameTime() + inst.getDuration());
        } else {
            rec.state.remove(ScriptRuntime.UNTIL_KEY);
        }
        boolean wasOn = rec.on && attached(e, rec) != null;
        if (!wasOn) {
            ScriptRuntime.enableInstance(e, rec);
        }
        if (attached(e, rec) instanceof EffectScript s) {
            try {
                if (wasOn && !fresh) {
                    s.onRefresh(e, inst);
                } else {
                    s.onStart(e, inst);
                }
            } catch (Throwable t) {
                ScriptRuntime.LOGGER.error("Effect script {} failed in onStart/onRefresh", id, t);
            }
        }
    }

    /** 效果没了（任何原因）：调效果脚本的结束，摘掉效果带来的那份，常驻的那份只是关掉。 */
    public static void ended(LivingEntity e, SlotEffect effect, MobEffectInstance inst) {
        String id = effect.boundId();
        if (id == null) {
            return;
        }
        AttachmentList list = ScriptRuntime.listOf(e);
        AttachmentList.Rec rec = list.find(id);
        if (rec == null) {
            return;
        }
        if (attached(e, rec) instanceof EffectScript s) {
            try {
                s.onEnd(e, inst, !inst.isInfiniteDuration() && inst.getDuration() <= 0);
            } catch (Throwable t) {
                ScriptRuntime.LOGGER.error("Effect script {} failed in onEnd", id, t);
            }
        }
        ScriptRuntime.disableInstance(e, rec);
        rec.state.remove(ScriptRuntime.UNTIL_KEY);
        if (rec.state.getBoolean(TEMPORARY)) {
            list.remove(rec.id);
        }
    }

    /** 摘掉一份（驱散、抵消、{@code Mounts.remove}）：效果带来的连效果一起去掉，这样效果栏和脚本一致。 */
    static void drop(LivingEntity e, AttachmentList.Rec rec) {
        if (rec.state.getBoolean(TEMPORARY)) {
            Holder<MobEffect> h = holder(e, rec.script);
            if (h != null && e.hasEffect(h)) {
                e.removeEffect(h);   // 走原版移除，ended 摘脚本
            }
        }
        AttachmentList list = ScriptRuntime.listOf(e);
        if (list.recs().contains(rec)) {   // 移除被别的模组拦下了，或者本来就不是效果带来的
            ScriptRuntime.disableInstance(e, rec);
            list.remove(rec.id);
        }
    }

    /** 读档、重建宿主时：效果带来的那份，效果已经不在了就不挂。 */
    static boolean stale(LivingEntity e, AttachmentList.Rec rec) {
        return rec.state.getBoolean(TEMPORARY) && !present(e, rec.script);
    }

    /** 该效果脚本是否允许被牛奶等原版治愈方式清除（默认 true）。 */
    public static boolean isCurable(String scriptId) {
        ScriptType t = ScriptRuntime.type(scriptId);
        if (t == null || t.effectTarget == null) {
            return true;
        }
        try {
            if (t.type.getDeclaredConstructor().newInstance() instanceof EffectScript<?> es) {
                return es.curable();
            }
        } catch (Throwable ignored) {}
        return true;
    }

    /** 这一份挂着的脚本对象（没挂返回 null）。 */
    @Nullable
    private static Object attached(LivingEntity e, AttachmentList.Rec rec) {
        ScriptHost host = ScriptRuntime.hostOf(e);
        if (host != null) {
            for (ScriptHost.Attached a : host.attached) {
                if (a.rec() == rec) {
                    return a.script();
                }
            }
        }
        return null;
    }
}
