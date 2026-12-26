package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.LevelRenderer;
import com.gaodynasty.gdynworld.internal.client.physics.BreakBurst;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 仅在未安装 Sodium 时应用的原版 {@link LevelRenderer} 地形渲染与区块脏标挂点。
 * Sodium 会 {@code @Overwrite} {@code renderSectionLayer} / {@code setSectionDirty}，导致任何注入器在准备阶段直接抛出
 * {@code InvalidInjectionException}，因此由 {@link com.gaodynasty.gdynworld.internal.mixin.GdynMixinPlugin} 在检测到 Sodium 时跳过。
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererVanillaTerrainMixin {
    @Inject(method = "allChanged", at = @At("HEAD"))
    private void gdynworld$clearTiles(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.terrain.LocalMesh.clear();
        com.gaodynasty.gdynworld.internal.client.fx.terrain.DepthHierarchy.invalidate();
    }

    @org.spongepowered.asm.mixin.Shadow private net.minecraft.client.renderer.chunk.SectionRenderDispatcher sectionRenderDispatcher;
    @org.spongepowered.asm.mixin.Unique private int gdynworld$remaining = -1;

    // Apply backpressure before a compile task owns any buffers. Leave deferred sections dirty.
    @Inject(method = "compileSections", at = @At("HEAD"), require = 0)
    private void gdynworld$startBudget(CallbackInfo ci) {
        gdynworld$remaining = -1;
        if (!Regions.on() || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.terrainBudget()) return;
        int queued = sectionRenderDispatcher.getToBatchCount() + sectionRenderDispatcher.getToUpload();
        gdynworld$remaining = queued > 96 ? 4 : queued > 32 ? 12 : 32;
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "compileSections", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;isDirty()Z"))
    private boolean gdynworld$admit(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection section,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Boolean> original,
            net.minecraft.client.Camera camera) {
        if (!original.call(section)) return false;
        if (gdynworld$remaining < 0 || section.isDirtyFromPlayer()
                || section.getOrigin().distSqr(camera.getBlockPosition()) <= 48 * 48) return true;
        if (gdynworld$remaining == 0) return false;
        // Unlit sections must not exhaust the allowance and starve the rest of the list.
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level != null && level.getLightEngine().lightOnInSection(net.minecraft.core.SectionPos.of(section.getOrigin())))
            gdynworld$remaining--;
        return true;
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "compileSections", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;rebuildSectionSync(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;Lnet/minecraft/client/renderer/chunk/RenderRegionCache;)V"))
    private void gdynworld$burst(net.minecraft.client.renderer.chunk.SectionRenderDispatcher dispatcher,
            net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection section,
            net.minecraft.client.renderer.chunk.RenderRegionCache cache,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (BreakBurst.active() && BreakBurst.mask(section.getOrigin()) != null)
            section.rebuildSectionAsync(dispatcher,cache);
        else original.call(dispatcher,section,cache);
    }

    @org.spongepowered.asm.mixin.Shadow @org.spongepowered.asm.mixin.Final
    private it.unimi.dsi.fastutil.objects.ObjectArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> visibleSections;

    /** 排这帧区段时的编号；中间插进来画了别的视图就重排。 */
    @org.spongepowered.asm.mixin.Unique private int gdynworld$listed;

    // Terrain layer programs: swap the shader vanilla is about to apply, bind extra outputs around the section draws.
    @ModifyExpressionValue(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getShader()Lnet/minecraft/client/renderer/ShaderInstance;"))
    private ShaderInstance gdynworld$terrainShader(ShaderInstance original, RenderType type) {
        return original == null ? null : com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.choose(type, original);
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V", shift = At.Shift.AFTER))
    private void gdynworld$terrainBegin(RenderType type, double x, double y, double z, org.joml.Matrix4f view, org.joml.Matrix4f projection, CallbackInfo ci,
                                        @com.llamalad7.mixinextras.sugar.Local ShaderInstance shader) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.beginDraw();
        if (!Regions.on() || Regions.layer(type) < 0) return;
        if (type == RenderType.solid() || !Regions.still(gdynworld$listed)) {
            gdynworld$listed = Regions.begin();
            for (var section : visibleSections) Regions.add(section);
        }
        var offset = shader.CHUNK_OFFSET;
        Regions.draw(type, new net.minecraft.world.phys.Vec3(x, y, z), null, (a, b, c) -> {
            if (offset == null) return;
            offset.set(a, b, c);
            offset.upload();
        });
    }

    // Opaque layers were already drawn in batches above, so vanilla has nothing left to loop over.
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;listIterator(I)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
    private it.unimi.dsi.fastutil.objects.ObjectListIterator<?> gdynworld$batched(it.unimi.dsi.fastutil.objects.ObjectArrayList<?> sections, int from,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<it.unimi.dsi.fastutil.objects.ObjectListIterator<?>> original,
            @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) RenderType type) {
        return Regions.on() && Regions.layer(type) >= 0 ? it.unimi.dsi.fastutil.objects.ObjectIterators.EMPTY_ITERATOR : original.call(sections, from);
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
    private void gdynworld$terrainEnd(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.endDraw();
    }

    // Spatial data: block and light updates both mark the section dirty here (the 4-arg private overload every path ends in).
    @Inject(method = "setSectionDirty(IIIZ)V", require = 0, at = @At("HEAD"))
    private void gdynworld$sectionDirty(int x, int y, int z, boolean mainThread, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.dirty(x, y, z);
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.world(x, y, z);
    }
}
