package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Unique;
import com.gaodynasty.gdynworld.internal.client.fx.WorldPass;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.*;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin implements WorldPass.TerrainSource {
    @Unique private RenderHooks.Frame gdynworld$frame;
    @Shadow private ViewArea viewArea;
    @Override public ViewArea gdynworld$area() { return viewArea; }

    @WrapMethod(method="renderLevel")
    private void gdynworld$world(DeltaTracker delta, boolean outline, Camera camera, GameRenderer game,
                                 LightTexture light, Matrix4f view, Matrix4f projection, Operation<Void> original) {
        boolean owner=WorldPass.begin(), completed=false;
        var previous = gdynworld$frame;
        if (owner) com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.frameBegin();
        try {
            gdynworld$frame = owner && RenderHooks.enabled()
                    ? new RenderHooks.Frame(camera.getPosition(), delta.getGameTimeDeltaPartialTick(false)) : null;
            Matrix4f renderProjection=owner ? WorldPass.projection(gdynworld$frame,projection) : projection;
            original.call(delta,outline,camera,game,light,view,renderProjection);
            completed=true;
        } finally {
            gdynworld$frame = previous;
            if (owner) com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.frameEnd();
            if(owner) WorldPass.end(completed);
        }
    }

    // Opaque boundary: the crumbling flush is the last opaque submission before translucent terrain (both fabulous and fancy).
    @Inject(method = "renderLevel", require = 0, at = @At(value = "INVOKE", ordinal = 0, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V"))
    private void gdynworld$opaqueBoundary(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.opaque();
    }

    // Terrain layer programs: swap the shader vanilla is about to apply, bind extra outputs around the section draws.
    @ModifyExpressionValue(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;getShader()Lnet/minecraft/client/renderer/ShaderInstance;"))
    private ShaderInstance gdynworld$terrainShader(ShaderInstance original, RenderType type) {
        return original == null ? null : com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.choose(type, original);
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V", shift = At.Shift.AFTER))
    private void gdynworld$terrainBegin(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.beginDraw();
    }

    @Inject(method = "renderSectionLayer", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
    private void gdynworld$terrainEnd(CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses.endDraw();
    }

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void gdynworld$hideCloudsInControlMode(CallbackInfo ci) {
        if (ControlCamera.isActive()) {
            ci.cancel();
        }
    }

    // After the dimension renderer has declined the sky and vanilla has established fog.
    @Inject(method = "renderSky", require = 0, cancellable = true,
            at = @At(value = "INVOKE", target = "Ljava/lang/Runnable;run()V", ordinal = 0, shift = At.Shift.AFTER))
    private void gdynworld$sky(CallbackInfo ci) {
        if (gdynworld$frame != null && !RenderHooks.SKY.apply(gdynworld$frame, true)) ci.cancel();
    }

    @ModifyExpressionValue(method = "renderSky", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSkyColor(Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$skyColor(Vec3 original) {
        return gdynworld$frame == null ? original : RenderHooks.SKY_COLOR.apply(gdynworld$frame, original);
    }

    @ModifyExpressionValue(method = "renderClouds", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/DimensionSpecialEffects;getCloudHeight()F"))
    private float gdynworld$cloudHeight(float original) {
        if (gdynworld$frame == null || !Float.isFinite(original)) return original;
        if (!RenderHooks.CLOUDS.apply(gdynworld$frame, true)) return Float.NaN;
        return RenderHooks.CLOUD_HEIGHT.active() ? RenderHooks.CLOUD_HEIGHT.apply(gdynworld$frame, original) : original;
    }

    @ModifyExpressionValue(method = "renderClouds", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getCloudColor(F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gdynworld$cloudColor(Vec3 original) {
        return gdynworld$frame == null ? original : RenderHooks.CLOUD_COLOR.apply(gdynworld$frame, original);
    }

    @ModifyExpressionValue(method = "renderSnowAndRain", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getRainLevel(F)F"))
    private float gdynworld$precipitation(float original) {
        return gdynworld$frame == null || !RenderHooks.PRECIPITATION.active() ? original
                : RenderHooks.PRECIPITATION.apply(gdynworld$frame, original);
    }

    // Filter the main world call only. GUI previews and unrelated dispatcher users stay untouched.
    @WrapWithCondition(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private boolean gdynworld$entity(LevelRenderer renderer, Entity entity, double x, double y, double z,
                                     float partialTick, PoseStack pose, MultiBufferSource buffers) {
        return gdynworld$frame == null || !RenderHooks.ENTITY.active() || RenderHooks.ENTITY.apply(entity, true);
    }

    // Object layers: record the geometry of chosen entities / block entities as vanilla draws them (main world only).
    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void gdynworld$recordEntity(LevelRenderer renderer, Entity entity, double x, double y, double z,
                                        float partialTick, PoseStack pose, MultiBufferSource buffers, Operation<Void> original) {
        var wrapped = com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.beginEntity(entity, buffers);
        if (wrapped == buffers) {
            original.call(renderer, entity, x, y, z, partialTick, pose, buffers);
            return;
        }
        try {
            original.call(renderer, entity, x, y, z, partialTick, pose, wrapped);
        } finally {
            com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.end();
        }
    }

    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void gdynworld$recordBlock(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                                       net.minecraft.world.level.block.entity.BlockEntity block, float partialTick, PoseStack pose,
                                       MultiBufferSource buffers, Operation<Void> original) {
        var wrapped = com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.beginBlock(block, buffers);
        if (wrapped == buffers) {
            original.call(dispatcher, block, partialTick, pose, buffers);
            return;
        }
        try {
            original.call(dispatcher, block, partialTick, pose, wrapped);
        } finally {
            com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.end();
        }
    }

    // Spatial data: block and light updates both mark the section dirty here (the 4-arg private overload every path ends in).
    @Inject(method = "setSectionDirty(IIIZ)V", require = 0, at = @At("HEAD"))
    private void gdynworld$sectionDirty(int x, int y, int z, boolean mainThread, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.SpatialIndex.dirty(x, y, z);
    }

    @Unique
    private static ResourceLocation gdynworld$texture(ResourceLocation original, ResourceLocation chosen) {
        if (!chosen.getNamespace().equals(com.gaodynasty.gdynworld.internal.asset.AssetSync.NAMESPACE)) return chosen;
        var loaded = com.gaodynasty.gdynworld.internal.client.asset.ClientAssets.texture(chosen.toString());
        return loaded == null ? original : loaded;
    }

    @ModifyExpressionValue(method = "renderSky", require = 0, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;SUN_LOCATION:Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation gdynworld$sun(ResourceLocation original) {
        return gdynworld$frame == null || !RenderHooks.SUN_TEXTURE.active() ? original :
                gdynworld$texture(original, RenderHooks.SUN_TEXTURE.apply(gdynworld$frame, original));
    }

    @ModifyExpressionValue(method = "renderSky", require = 0, at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;MOON_LOCATION:Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation gdynworld$moon(ResourceLocation original) {
        return gdynworld$frame == null || !RenderHooks.MOON_TEXTURE.active() ? original :
                gdynworld$texture(original, RenderHooks.MOON_TEXTURE.apply(gdynworld$frame, original));
    }

    @ModifyConstant(method = "renderSky", require = 0, constant = @Constant(floatValue = 30f, ordinal = 0))
    private float gdynworld$sunSize(float original) {
        return gdynworld$frame == null || !RenderHooks.SUN_SIZE.active() ? original :
                RenderHooks.SUN_SIZE.apply(gdynworld$frame, original);
    }

    @ModifyConstant(method = "renderSky", require = 0, constant = @Constant(floatValue = 20f, ordinal = 0))
    private float gdynworld$moonSize(float original) {
        return gdynworld$frame == null || !RenderHooks.MOON_SIZE.active() ? original :
                RenderHooks.MOON_SIZE.apply(gdynworld$frame, original);
    }

    @ModifyExpressionValue(method = "renderSky", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getMoonPhase()I"))
    private int gdynworld$phase(int original) {
        return gdynworld$frame == null || !RenderHooks.MOON_PHASE.active() ? original :
                RenderHooks.MOON_PHASE.apply(gdynworld$frame, original);
    }

    @ModifyExpressionValue(method = "renderSky", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getStarBrightness(F)F"))
    private float gdynworld$stars(float original) {
        return gdynworld$frame == null || !RenderHooks.STARS.active() ? original :
                RenderHooks.STARS.apply(gdynworld$frame, original);
    }

    @WrapOperation(method = "tickRain", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void gdynworld$splash(ClientLevel level, ParticleOptions particle, double x, double y, double z,
                                  double vx, double vy, double vz, Operation<Void> original) {
        if (RenderHooks.RAIN_HIT.active() && RenderHooks.enabled()) {
            var choice = RenderHooks.RAIN_HIT.apply(new Vec3(x,y,z), java.util.Optional.of(particle));
            if (choice.isEmpty()) return;
            particle = choice.get();
        }
        original.call(level, particle, x,y,z, vx,vy,vz);
    }
}
