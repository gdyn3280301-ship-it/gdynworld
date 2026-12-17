package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.internal.client.RenderMode;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 「游戏与地形接入」层：额外视图、阴影要画已编译的地形时只经过这里。原版（{@link VanillaTerrain}，读 ViewArea）和
 * Sodium（{@code sodium.SodiumViews}，读 RenderSectionManager 的区段和区域批次）各一份实现；上层（RenderViews、TerrainViews）
 * 和公共接口不知道是哪个后端。以后换 Vulkan 只换各实现里的执行部分。
 */
public interface TerrainAccess {
    /** 能画返回 null，否则原因代号。 */
    @Nullable String viewsUnavailable();

    /**
     * 画进当前已绑好的帧缓冲和视口：已编译的不透明地形（实心、镂空）。{@code viewProj} 相对 {@code origin}。
     * {@code orthoDir} 不为 null 时是正交视图指向光源 / 观察者一侧的方向（同 RenderViews.direction，后端按它做面剔除）。{@code script} 是同一份 BLOCK 着色器的 ID（各后端编自己的版本），
     * null 时用基础程序。{@code geometry} 为 false 只收集方块实体。{@code blocks} 收集可见的方块实体（可为 null）。
     */
    void drawOpaque(Vec3 origin, Matrix4f viewProj, @Nullable Vector3f orthoDir, @Nullable ResourceLocation script, boolean geometry,
                    @Nullable List<BlockEntity> blocks);

    static TerrainAccess current() {
        return RenderMode.terrainBackend() == RenderMode.TerrainBackend.SODIUM ? SodiumTerrain.views() : VanillaTerrain.INSTANCE;
    }

    /** 后端不支持时的空实现。 */
    TerrainAccess NONE = new TerrainAccess() {
        @Override public String viewsUnavailable() { return "terrain_renderer_unsupported"; }
        @Override public void drawOpaque(Vec3 o, Matrix4f m, Vector3f d, ResourceLocation s, boolean g, List<BlockEntity> b) {}
    };
}
