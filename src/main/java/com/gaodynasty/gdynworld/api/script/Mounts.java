package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.LivingEntity;

import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * 脚本里启停实体（NPC、玩家、原版和模组生物）的某一份挂载：按挂载实例只增删这一份的脚本对象、技能和回调绑定，不重建这个 NPC 的脚本宿主、不重新编译，
 * 同一个 NPC 的其他脚本、冷却和进行中的任务都不动。启用只调这一份的 {@code onAttach}，关闭只调它的 {@code onDetach}；
 * 同一个脚本多开的几份互不影响。
 * <p>
 * 挂和摘都先经过挂载仲裁（修改点 {@code tree:lordera:script/mount}，参数 {@link MountEdit}）：别的脚本可以拒绝、改时长；
 * 内置规则是 {@code @Script(cancels)} 的抵消。
 * <pre>{@code
 * // 被闪电击中：麻痹 15 刻（是一个原版药水效果，效果栏能看到，/effect clear 能清掉）
 * var effect = EffectScript.of(enemy.level(), "server:combat/LightningParalysis", 15);
 * if (effect != null) enemy.addEffect(effect, caster);
 * // 净化：摘掉全部 debuff
 * for (var rec : Mounts.withTag(npc, "debuff")) Mounts.remove(npc, rec, caster);
 * }</pre>
 */
public final class Mounts {
    private Mounts() {}

    /** 这个 NPC 挂着的某个脚本的那一份（多开的取第一份）；没挂返回 null。 */
    @Nullable
    public static AttachmentList.Rec find(LivingEntity npc, String scriptId) {
        return ScriptRuntime.listOf(npc).find(scriptId);
    }

    /** 这个 NPC 开着的、{@code @Script(tags)} 带这个标签的挂载。 */
    public static List<AttachmentList.Rec> withTag(LivingEntity npc, String tag) {
        return ScriptRuntime.mountsWithTag(npc, tag);
    }

    /** 某个脚本声明的标签。 */
    public static Set<String> tags(String scriptId) {
        return ScriptRuntime.scriptTags(scriptId);
    }

    /** 启用这一份（已经开着就不动）。仲裁拒绝返回 false。 */
    public static boolean enable(LivingEntity npc, AttachmentList.Rec instance, @Nullable Object source) {
        return ScriptRuntime.mount(npc, instance, source);
    }

    /** 关掉这一份（挂载记录留着，参数和冷却都在，之后可以再开）。仲裁拒绝返回 false。 */
    public static boolean disable(LivingEntity npc, AttachmentList.Rec instance, @Nullable Object source) {
        return ScriptRuntime.unmount(npc, instance, false, source);
    }

    /** 关掉并摘掉这一份（净化、驱散用）。仲裁拒绝返回 false。 */
    public static boolean remove(LivingEntity npc, AttachmentList.Rec instance, @Nullable Object source) {
        return ScriptRuntime.unmount(npc, instance, true, source);
    }

    /** 这一份限时挂载的截止游戏刻（只是记录，不是限时的返回 -1）。 */
    public static long until(AttachmentList.Rec instance) {
        return instance.state.contains("lordera:until") ? instance.state.getLong("lordera:until") : -1;
    }

    @Nullable
    public static AttachmentList.Rec find(LivingEntity entity, ScriptDef def) {
        return find(entity, def.id());
    }

    /** Shared NPC columns declared by the currently loaded definition. */
    public static List<Column> columns(String id) {
        return ScriptRuntime.scriptColumns(id);
    }

    public static boolean enable(LivingEntity entity, ScriptDef def, @Nullable Object source) {
        return ScriptRuntime.mount(entity, def.id(), source) != null;
    }

    /** Returns the exact attachment, including for multi-instance definitions. */
    @Nullable
    public static AttachmentList.Rec add(LivingEntity entity, ScriptDef def, @Nullable Object source) {
        return ScriptRuntime.mount(entity, def.id(), source);
    }

    public static boolean disable(LivingEntity entity, ScriptDef def, @Nullable Object source) {
        var rec = find(entity, def);
        return rec != null && disable(entity, rec, source);
    }

    public static boolean remove(LivingEntity entity, ScriptDef def, @Nullable Object source) {
        var rec = find(entity, def);
        return rec != null && remove(entity, rec, source);
    }
}
