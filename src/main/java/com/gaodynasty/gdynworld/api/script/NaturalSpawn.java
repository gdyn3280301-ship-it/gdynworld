package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 一次自然刷新（包里 {@code spawns/*.json} 的规则命中了），刷之前交给修改点 {@code tree:lordera:spawn/natural}：
 * 规则脚本、维度脚本 {@code @Around("tree:lordera:spawn/natural")} 可以换模板、改数量、改阵营或 {@link #cancel}。
 * 按游戏进度调刷什么、刷多少都写在这里。
 */
public final class NaturalSpawn {
    public static final String HOOK = "lordera:spawn/natural";

    static {
        HookPoints.declare(HOOK, "hook.gdynworld.spawn_natural");
    }

    private final ServerLevel level;
    private final String rule;
    private final boolean vanilla;
    private Vec3 pos;
    private String template;
    private int count;
    @Nullable private DyeColor faction;
    private boolean factionSet;
    private boolean cancelled;

    public NaturalSpawn(ServerLevel level, String rule, boolean vanilla, Vec3 pos, String template, int count,
                        boolean factionSet, @Nullable DyeColor faction) {
        this.level = level;
        this.rule = rule;
        this.vanilla = vanilla;
        this.pos = pos;
        this.template = template;
        this.count = count;
        this.factionSet = factionSet;
        this.faction = faction;
    }

    public ServerLevel level() { return level; }
    /** 规则 ID：{@code 包:文件路径}。 */
    public String rule() { return rule; }
    /** 走原版刷怪的（每次一个，组的大小由原版定）还是独立刷怪器的。 */
    public boolean vanilla() { return vanilla; }
    public Vec3 pos() { return pos; }
    public String template() { return template; }
    public int count() { return count; }
    @Nullable public DyeColor faction() { return faction; }
    public boolean factionSet() { return factionSet; }
    public boolean cancelled() { return cancelled; }

    public NaturalSpawn pos(Vec3 p) { this.pos = p; return this; }
    public NaturalSpawn template(String id) { this.template = id; return this; }
    public NaturalSpawn count(int n) { this.count = Math.max(0, Math.min(n, 32)); return this; }
    public NaturalSpawn faction(@Nullable DyeColor c) { this.faction = c; this.factionSet = true; return this; }
    public void cancel() { this.cancelled = true; }
}
