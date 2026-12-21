package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.gaodynasty.gdynworld.internal.config.GdynClientConfig.TextureFiltering;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.opengl.GL;

import java.util.HashSet;
import java.util.Set;

import static org.lwjgl.opengl.EXTTextureFilterAnisotropic.*;
import static org.lwjgl.opengl.GL30C.*;

/** Immutable GLB image. The texture manager owns its lifetime, the model owns sampling. */
final class GlbTexture extends DynamicTexture {
    private static final Set<GlbTexture> LIVE = new HashSet<>();
    private static float deviceLimit;
    private final int lastLevel;
    private boolean generated;

    GlbTexture(NativeImage pixels) {
        super(pixels);
        lastLevel = 31 - Integer.numberOfLeadingZeros(Math.max(pixels.getWidth(), pixels.getHeight()));
        try {
            apply(GdynClientConfig.glbTextureFiltering());
            LIVE.add(this);
        } catch (RuntimeException ex) {
            close();
            throw ex;
        }
    }

    static void refresh() {
        RenderSystem.assertOnRenderThread();
        int previous = glGetInteger(GL_TEXTURE_BINDING_2D);
        try {
            var mode = GdynClientConfig.glbTextureFiltering();
            for (var texture : LIVE) texture.apply(mode);
        } finally {
            GlStateManager._bindTexture(previous);
        }
    }

    private void apply(TextureFiltering mode) {
        RenderSystem.assertOnRenderThreadOrInit();
        bind();
        boolean smooth = mode != TextureFiltering.OFF;
        int levels = smooth ? lastLevel : 0;
        // TextureUtil.prepareImage initializes both limits to zero. Raising only MAX_LEVEL
        // creates the chain but leaves the sampler clamped to its base image.
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, levels);
        glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MIN_LOD, 0);
        glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_LOD, levels);
        if (levels > 0 && !generated) {
            glGenerateMipmap(GL_TEXTURE_2D);
            generated = true;
        }
        int min = !smooth ? GL_NEAREST : levels == 0 ? GL_LINEAR :
                mode == TextureFiltering.BILINEAR ? GL_LINEAR_MIPMAP_NEAREST : GL_LINEAR_MIPMAP_LINEAR;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, min);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, smooth ? GL_LINEAR : GL_NEAREST);
        var caps = GL.getCapabilities();
        if (caps.GL_EXT_texture_filter_anisotropic || caps.GL_ARB_texture_filter_anisotropic || caps.OpenGL46) {
            if (deviceLimit == 0) deviceLimit = Math.max(1, glGetFloat(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT));
            int requested = switch (mode) {
                case ANISO_4X -> 4;
                case ANISO_8X -> 8;
                case ANISO_16X -> 16;
                default -> 1;
            };
            glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(deviceLimit, requested));
        }
    }

    // Vanilla render layers otherwise reset the same model texture on each bind.
    @Override public void setFilter(boolean blur, boolean mipmap) {}

    @Override public void close() {
        LIVE.remove(this);
        super.close();
    }
}
