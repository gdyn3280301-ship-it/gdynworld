package com.gaodynasty.gdynworld.internal.script;

/**
 * 每个 {@code LivingEntity} 身上（mixin 加的字段）：脚本挂载列表、宿主、回调表。NPC 用它自己的存储（{@code GdynNpc.attachments()}），
 * 玩家、原版和模组生物用这里。没挂脚本的实体三个都是 null，回调入口只判一次空。
 */
public interface ScriptCarrier {
    AttachmentList lordera$list();

    void lordera$setList(AttachmentList list);

    Object lordera$host();

    void lordera$setHost(Object host);

    Object[] lordera$hooks();

    void lordera$setHooks(Object[] hooks);

    /** 正在结算的这一下是连击（{@code Parts.RAPID}）：不看也不改受伤后的无敌时间。 */
    void lordera$setRapid(boolean rapid);

    /** 最近十六刻的位置，延迟补偿用；没记过是 null。 */
    double[] lordera$trail();

    void lordera$setTrail(double[] trail);
}
