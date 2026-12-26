package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.internal.client.control.ControlCamera;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import com.gaodynasty.gdynworld.internal.client.physics.BreakBurst;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.CloudStatus;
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
public abstract class LevelRendererMixin implements WorldPass.TerrainSource, com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.Culling, com.gaodynasty.gdynworld.internal.client.fx.WorldView.Host {
    @Shadow private net.minecraft.client.renderer.culling.Frustum cullingFrustum;
    @Shadow private double xTransparentOld;
    @Shadow private double yTransparentOld;
    @Shadow private double zTransparentOld;
    @Override public java.util.List<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> gdynworld$visible() { return visibleSections; }
    @Override public ViewArea gdynworld$sections() { return viewArea; }
    @Override public net.minecraft.client.renderer.culling.Frustum gdynworld$frustum() { return cullingFrustum; }
    @Override public void gdynworld$frustum(net.minecraft.client.renderer.culling.Frustum to) { cullingFrustum = to; }
    @Override public double[] gdynworld$sorted() { return new double[]{xTransparentOld, yTransparentOld, zTransparentOld}; }
    @Override public void gdynworld$sorted(double[] to) {
        xTransparentOld = to[0];
        yTransparentOld = to[1];
        zTransparentOld = to[2];
    }

    /** 另一个机位的画面自己挑区段，不动主画面那份。 */
    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;setupRender(Lnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;ZZ)V"))
    private void gdynworld$portalSections(LevelRenderer self, Camera camera, net.minecraft.client.renderer.culling.Frustum frustum, boolean captured, boolean spectator, Operation<Void> original) {
        if (com.gaodynasty.gdynworld.internal.client.fx.WorldView.sections(this)) return;
        original.call(self, camera, frustum, captured, spectator);
        com.gaodynasty.gdynworld.internal.client.fx.WorldView.settled(this, camera);
    }

    @Shadow private double prevCamRotX;
    @Override public void gdynworld$recull() { prevCamRotX = Double.NaN; }
    /** 第二份画面不画发光描边，留着主画面的。 */
    @com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "shouldShowEntityOutlines", at = @At("RETURN"))
    private boolean gdynworld$zoomOutlines(boolean original) { return original && !com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active(); }

    @Unique private RenderHooks.Frame gdynworld$frame;
    @Shadow private ViewArea viewArea;
    @Override public ViewArea gdynworld$area() { return viewArea; }

    @WrapMethod(method="renderLevel")
    private void gdynworld$world(DeltaTracker delta, boolean outline, Camera camera, GameRenderer game,
                                 LightTexture light, Matrix4f view, Matrix4f projection, Operation<Void> original) {
        if (com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.active()) {
            var main = gdynworld$frame;
            try {
                gdynworld$frame = RenderHooks.enabled() ? new RenderHooks.Frame(camera.getPosition(), delta.getGameTimeDeltaPartialTick(false)) : null;
                original.call(delta, outline, camera, game, light, view, projection);
            } finally {
                gdynworld$frame = main;
            }
            return;
        }
        com.gaodynasty.gdynworld.internal.client.fx.WorldView.begin(new com.gaodynasty.gdynworld.internal.client.fx.WorldView.Main(this, camera, view, projection,
                (eye, turned, cut) -> ((LevelRenderer) (Object) this).renderLevel(delta, false, eye, game, light, turned, cut)));
        com.gaodynasty.gdynworld.internal.client.fx.ZoomPass.remember(view, projection);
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

    /** 船上方块的黑框跟着船。 */
    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderHitOutline(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void gdynworld$outlineAboard(LevelRenderer self, PoseStack stack, com.mojang.blaze3d.vertex.VertexConsumer to, Entity e, double x, double y, double z,
                                         net.minecraft.core.BlockPos at, net.minecraft.world.level.block.state.BlockState state, Operation<Void> vanilla) {
        if (!com.gaodynasty.gdynworld.internal.physics.space.FarZone.far(at)) {
            vanilla.call(self, stack, to, e, x, y, z, at, state);
            return;
        }
        var lines = net.minecraft.client.renderer.RenderType.lines();
        var buffers = net.minecraft.client.Minecraft.getInstance().renderBuffers().bufferSource();
        com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.each(at, new Vec3(x, y, z),
                () -> gdynworld$outline(self, stack, buffers.getBuffer(lines), e, x, y, z, at, state, vanilla), () -> buffers.endBatch(lines));
    }

    @Unique
    private static void gdynworld$outline(LevelRenderer self, PoseStack stack, com.mojang.blaze3d.vertex.VertexConsumer to, Entity e, double x, double y, double z,
                                          net.minecraft.core.BlockPos at, net.minecraft.world.level.block.state.BlockState state, Operation<Void> vanilla) {
        // 两种都是原版画的，只是先把坐标系挪到物体上
        Vec3 cam = new Vec3(x, y, z);
        Runnable draw = () -> vanilla.call(self, stack, to, e, (double) at.getX(), (double) at.getY(), (double) at.getZ(), at, state);
        if (com.gaodynasty.gdynworld.internal.client.physics.ClientBodies.outline(stack, at, cam, draw)) return;
        if (!com.gaodynasty.gdynworld.internal.client.physics.ClientPieces.enter(stack, at, cam)) {
            vanilla.call(self, stack, to, e, x, y, z, at, state);
            return;
        }
        draw.run();
        stack.popPose();
    }

    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"))
    private int gdynworld$burstLight(net.minecraft.world.level.lighting.LevelLightEngine engine, Operation<Integer> original) {
        if (!BreakBurst.active() || BreakBurst.budgeting()) return original.call(engine);
        BreakBurst.beginLight();
        try { return original.call(engine); }
        finally { BreakBurst.endLight(); }
    }

    @Shadow private VertexBuffer cloudBuffer;
    @Shadow private boolean generateClouds;
    @Shadow private int prevCloudX;
    @Shadow private int prevCloudY;
    @Shadow private int prevCloudZ;
    @Shadow private Vec3 prevCloudColor;
    @Shadow private CloudStatus prevCloudsType;

    @Unique private VertexBuffer gdynworld$otherClouds;
    @Unique private int gdynworld$otherX, gdynworld$otherY, gdynworld$otherZ;
    @Unique private Vec3 gdynworld$otherColor = Vec3.ZERO;
    @Unique private CloudStatus gdynworld$otherType;
    @Unique private boolean gdynworld$cloudPass;

    @Inject(method = {"close", "allChanged"}, at = @At("HEAD"))
    private void gdynworld$releaseClouds(CallbackInfo ci) {
        if (gdynworld$otherClouds != null) gdynworld$otherClouds.close();
        gdynworld$otherClouds = null;
    }

    @WrapMethod(method = "renderClouds")
    private void gdynworld$cloudFog(PoseStack stack, Matrix4f view, Matrix4f projection, float partial, double x, double y, double z, Operation<Void> original) {
        if (ControlCamera.isActive()) return;
        boolean secondary = com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing();
        if (!secondary) {
            com.gaodynasty.gdynworld.internal.client.far.FarTerrain.clouds(() -> original.call(stack, view, projection, partial, x, y, z));
            return;
        }
        if (gdynworld$cloudPass || !com.gaodynasty.gdynworld.internal.config.GdynClientConfig.secondaryClouds()) return;
        VertexBuffer primary = cloudBuffer;
        int px = prevCloudX, py = prevCloudY, pz = prevCloudZ;
        Vec3 color = prevCloudColor;
        CloudStatus type = prevCloudsType;
        boolean dirty = generateClouds;
        gdynworld$cloudPass = true;
        cloudBuffer = gdynworld$otherClouds;
        generateClouds = cloudBuffer == null;
        prevCloudX = gdynworld$otherX;
        prevCloudY = gdynworld$otherY;
        prevCloudZ = gdynworld$otherZ;
        prevCloudColor = gdynworld$otherColor;
        prevCloudsType = gdynworld$otherType;
        try {
            com.gaodynasty.gdynworld.internal.client.far.FarTerrain.clouds(() -> original.call(stack, view, projection, partial, x, y, z));
        } finally {
            gdynworld$otherClouds = cloudBuffer;
            gdynworld$otherX = prevCloudX;
            gdynworld$otherY = prevCloudY;
            gdynworld$otherZ = prevCloudZ;
            gdynworld$otherColor = prevCloudColor;
            gdynworld$otherType = prevCloudsType;
            cloudBuffer = primary;
            generateClouds = dirty;
            prevCloudX = px;
            prevCloudY = py;
            prevCloudZ = pz;
            prevCloudColor = color;
            prevCloudsType = type;
            gdynworld$cloudPass = false;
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

    /** 站在歪着的船上的 TNT、下落的方块、船、矿车：贴着甲板歪。 */
    @WrapOperation(method = "renderEntity", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void gdynworld$lean(net.minecraft.client.renderer.entity.EntityRenderDispatcher to, Entity entity, double x, double y, double z, float yaw, float partial,
                                PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        boolean pushed = com.gaodynasty.gdynworld.internal.client.physics.DropPose.tilt(entity, x, y, z, partial, pose);
        original.call(to, entity, x, y, z, yaw, partial, pose, buffers, light);
        if (pushed) pose.popPose();
    }

    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
    private boolean gdynworld$behindWalls(net.minecraft.client.renderer.entity.EntityRenderDispatcher to, Entity entity, net.minecraft.client.renderer.culling.Frustum frustum,
                                          double x, double y, double z, Operation<Boolean> original) {
        return original.call(to, entity, frustum, x, y, z) && (com.gaodynasty.gdynworld.internal.client.fx.WorldView.drawing() ? !com.gaodynasty.gdynworld.internal.client.fx.WorldView.inside(entity) : !com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen.hides(entity, new Vec3(x, y, z)));
    }

    @Shadow @org.spongepowered.asm.mixin.Final private it.unimi.dsi.fastutil.objects.ObjectArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> visibleSections;

    // Resting chests, beds and the like are kept as one mesh per section.
    @Inject(method = "renderLevel", require = 0, at = @At(value = "CONSTANT", args = "stringValue=blockentities"))
    private void gdynworld$stillBlocks(DeltaTracker delta, boolean outline, Camera camera, GameRenderer game, LightTexture light, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
        com.gaodynasty.gdynworld.internal.client.fx.terrain.StillBlocks.prepare(visibleSections, camera.getPosition());
    }

    // Object layers: record the geometry of chosen entities / block entities as vanilla draws them (main world only).
    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void gdynworld$recordEntity(LevelRenderer renderer, Entity entity, double x, double y, double z,
                                        float partialTick, PoseStack pose, MultiBufferSource buffers, Operation<Void> original) {
        var wrapped = com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.beginEntity(entity, buffers);
        com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.begin();
        try {
            original.call(renderer, entity, x, y, z, partialTick, pose, wrapped);
        } finally {
            com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.end();
            if (wrapped != buffers) com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.end();
        }
    }

    @WrapOperation(method = "renderLevel", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;render(Lnet/minecraft/world/level/block/entity/BlockEntity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
    private void gdynworld$recordBlock(net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher dispatcher,
                                       net.minecraft.world.level.block.entity.BlockEntity block, float partialTick, PoseStack pose,
                                       MultiBufferSource buffers, Operation<Void> original) {
        if (buffers instanceof MultiBufferSource.BufferSource && com.gaodynasty.gdynworld.internal.client.fx.terrain.StillBlocks.done(block)) return;   // 正在挖的那个照样画，裂纹在它上面
        if (buffers instanceof MultiBufferSource.BufferSource
                && com.gaodynasty.gdynworld.internal.client.fx.terrain.Unseen.hidesBlock(block,
                net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())) return;
        var wrapped = com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.beginBlock(block, buffers);
        com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.begin();
        try {
            original.call(dispatcher, block, partialTick, pose, wrapped);
        } finally {
            com.gaodynasty.gdynworld.internal.client.fx.EntityBatch.end();
            if (wrapped != buffers) com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses.end();
        }
    }

    @Unique
    private static ResourceLocation gdynworld$texture(ResourceLocation original, ResourceLocation chosen) {
        if (!com.gaodynasty.gdynworld.internal.asset.AssetSync.external(chosen.getNamespace())) return chosen;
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
