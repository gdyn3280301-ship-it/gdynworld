package com.gaodynasty.gdynworld.internal.client.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.api.script.Particles;
import com.gaodynasty.gdynworld.internal.client.asset.ClientAssets;
import com.gaodynasty.gdynworld.internal.registry.GdynParticles;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

import java.util.HashMap;
import java.util.Map;

/** 贴图粒子（{@link Particles.Sprite}）：一张贴图一种渲染类型（原版粒子引擎按渲染类型分批画）。贴图还没下载好的那一个不画。 */
public final class SpriteParticle extends SingleQuadParticle {
    private static final Map<String, ParticleRenderType> TYPES = new HashMap<>();
    private final Particles.Sprite spec;
    private final ParticleRenderType type;
    private final float baseAlpha;

    private SpriteParticle(ClientLevel level, double x, double y, double z, double vx, double vy, double vz,
                           Particles.Sprite spec, ResourceLocation texture) {
        super(level, x, y, z, vx, vy, vz);
        this.spec = spec;
        this.type = typeFor(texture, spec.glow());
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.lifetime = spec.life();
        this.gravity = spec.gravity();
        this.quadSize = spec.size();
        this.hasPhysics = false;
        this.friction = 0.96F;
        int c = spec.color();
        this.alpha = baseAlpha = ((c >>> 24) & 0xFF) / 255F;
        this.rCol = ((c >> 16) & 0xFF) / 255F;
        this.gCol = ((c >> 8) & 0xFF) / 255F;
        this.bCol = (c & 0xFF) / 255F;
        this.roll = this.oRoll = (float) (Math.random() * Math.PI * 2);
    }

    @Override
    public void tick() {
        super.tick();
        oRoll = roll;
        roll += spec.spin();
        if (spec.fade() && age > lifetime * 2 / 3) {
            alpha = baseAlpha * (1F - (age - lifetime * 2F / 3F) / (lifetime / 3F));
        }
    }

    private int frame() {
        return spec.frames() <= 1 ? 0 : Math.min(spec.frames() - 1, age * spec.frames() / Math.max(1, lifetime));
    }

    @Override protected float getU0() { return 0F; }
    @Override protected float getU1() { return 1F; }
    @Override protected float getV0() { return frame() / (float) spec.frames(); }
    @Override protected float getV1() { return (frame() + 1) / (float) spec.frames(); }

    @Override
    protected int getLightColor(float partialTick) {
        return spec.glow() ? 0xF000F0 : super.getLightColor(partialTick);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return type;
    }

    private static ParticleRenderType typeFor(ResourceLocation tex, boolean glow) {
        return TYPES.computeIfAbsent(tex + (glow ? "#glow" : ""), k -> new ParticleRenderType() {
            @Override
            public BufferBuilder begin(Tesselator tesselator, TextureManager textures) {
                RenderSystem.setShader(GameRenderer::getParticleShader);
                RenderSystem.setShaderTexture(0, tex);
                RenderSystem.enableBlend();
                if (glow) {
                    RenderSystem.depthMask(false);
                    RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                } else {
                    RenderSystem.depthMask(true);
                    RenderSystem.defaultBlendFunc();
                }
                return tesselator.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            }

            @Override
            public boolean isTranslucent() {
                return true;
            }

            @Override
            public String toString() {
                return GdynWorld.MOD_ID + ":sprite[" + k + "]";
            }
        });
    }

    @EventBusSubscriber(modid = GdynWorld.MOD_ID, value = Dist.CLIENT)
    static final class Setup {
        @SubscribeEvent
        static void onProviders(RegisterParticleProvidersEvent event) {
            event.registerSpecial(GdynParticles.SPRITE.get(), (spec, level, x, y, z, vx, vy, vz) -> {
                ResourceLocation tex = ClientAssets.texture(spec.texture());
                return tex == null ? null : new SpriteParticle(level, x, y, z, vx, vy, vz, spec, tex);
            });
        }
    }
}
