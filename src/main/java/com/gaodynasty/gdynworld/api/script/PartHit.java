package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.damagesource.DamageSource;

/**
 * 打中多体节 NPC 的某一节（修改点 {@code tree:lordera:body/hurt} 的参数）：{@link #amount} 已经乘过这节的倍率，
 * 钩子可以改它、{@link #cancel} 不让这一下打到本体。之后按原版受伤流程转给本体。
 * <pre>{@code
 * @Before("tree:lordera:body/hurt")
 * public void wings(GdynNpc npc, Args args) {
 *     PartHit hit = args.get(0);
 *     if (hit.part().startsWith("wing") && ++wingHits >= 5) MoveModes.set(npc, MoveModes.GROUND);   // 翅膀挨够了就飞不动
 * }
 * }</pre>
 */
public final class PartHit {
    private final GdynNpc npc;
    private final String part;
    private final int index;
    private final DamageSource source;
    private float amount;
    private boolean cancelled;

    public PartHit(GdynNpc npc, String part, int index, DamageSource source, float amount) {
        this.npc = npc;
        this.part = part;
        this.index = index;
        this.source = source;
        this.amount = amount;
    }

    public GdynNpc npc() { return npc; }
    /** 节的名字。 */
    public String part() { return part; }
    /** 第几节。 */
    public int index() { return index; }
    public DamageSource source() { return source; }
    public float amount() { return amount; }
    public void amount(float v) { amount = Math.max(0, v); }
    public void cancel() { cancelled = true; }
    public boolean cancelled() { return cancelled; }
}
