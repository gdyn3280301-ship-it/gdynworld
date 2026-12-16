package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.slot.dimension.DimensionSlots;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 脚本维度（壳子，第七十二批）：脚本类里的静态句柄，重载脚本时扫描，按 ID 在运行中建一个原版维度（{@link ServerLevel}），不用重启。
 * <pre>{@code
 * static final ScriptDimension SKY = ScriptDimension.define("mypack:sky").terrainLike(Level.OVERWORLD);
 * // 进去：Dimensions.teleport(player, SKY.key(), new Vec3(0, 100, 0));
 * }</pre>
 * 维度类型（高度、天空、亮度……）是注册表内容，只能启动时注册，所以走空位池（{@code gdynworld:dimension_slot_N}）。
 * 现在每个空位都是主世界那套参数；按句柄改参数、地形生成器构建器、外观同步、卸载都还没做。
 */
public final class ScriptDimension {
    private final String id;
    private ResourceKey<Level> terrainLike = Level.OVERWORLD;

    private ScriptDimension(String id) {
        this.id = id;
    }

    public static ScriptDimension define(String id) {
        ResourceLocation.parse(id);
        return new ScriptDimension(id);
    }

    /** 地形照抄哪个已有维度的生成器（默认主世界）。只影响以后新生成的区块。 */
    public ScriptDimension terrainLike(ResourceKey<Level> level) {
        this.terrainLike = level;
        return this;
    }

    public String id() {
        return id;
    }

    public ResourceKey<Level> terrainLike() {
        return terrainLike;
    }

    public ResourceKey<Level> key() {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(id));
    }

    /** 建好的世界（还没建、空位满了是 null）。 */
    @Nullable
    public ServerLevel level() {
        return DimensionSlots.level(this);
    }
}
