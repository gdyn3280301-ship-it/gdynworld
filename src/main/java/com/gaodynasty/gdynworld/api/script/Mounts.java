package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.script.AttachmentList;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import org.jetbrains.annotations.Nullable;

/**
 * 脚本里启停 NPC 的某一份挂载：按挂载实例只增删这一份的脚本对象、技能和回调绑定，不重建这个 NPC 的脚本宿主、不重新编译，
 * 同一个 NPC 的其他脚本、冷却和进行中的任务都不动。启用只调这一份的 {@code onAttach}，关闭只调它的 {@code onDetach}；
 * 同一个脚本多开的几份互不影响。
 * <pre>{@code
 * // 被闪电击中：麻痹 15 刻；再次击中只刷新截止刻
 * Mounts.enableFor(enemy, "server:combat/LightningParalysis", 15);
 * }</pre>
 */
public final class Mounts {
    private Mounts() {}

    /** 这个 NPC 挂着的某个脚本的那一份（多开的取第一份）；没挂返回 null。 */
    @Nullable
    public static AttachmentList.Rec find(GdynNpc npc, String scriptId) {
        return npc.attachments().find(scriptId);
    }

    /** 启用这一份（已经开着就不动）。 */
    public static boolean enable(GdynNpc npc, AttachmentList.Rec instance) {
        return ScriptRuntime.enableInstance(npc, instance);
    }

    /** 关掉这一份（挂载记录留着，参数和冷却都在，之后可以再开）。 */
    public static boolean disable(GdynNpc npc, AttachmentList.Rec instance) {
        return ScriptRuntime.disableInstance(npc, instance);
    }

    /**
     * 限时启用一个脚本：没挂就挂一份，开着就只把截止刻刷新为现在起 {@code ticks} 刻（之前登记的较早到期不会提前关掉它）。
     * 到期后关掉并摘掉这份临时挂载。返回这一份挂载。
     */
    public static AttachmentList.Rec enableFor(GdynNpc npc, String scriptId, int ticks) {
        return ScriptRuntime.enableFor(npc, scriptId, ticks);
    }

    /** 这一份限时挂载的截止游戏刻（不是限时的返回 -1）。 */
    public static long until(AttachmentList.Rec instance) {
        return instance.state.contains("lordera:until") ? instance.state.getLong("lordera:until") : -1;
    }
}
