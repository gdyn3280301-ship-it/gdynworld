package com.gaodynasty.gdynworld.internal.client.asset;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** Match the visible surface written by the base pass, including cutout holes. */
final class GlbEmission extends RenderType {
    private GlbEmission(String name, VertexFormat format, VertexFormat.Mode mode, int size,
                        boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name,format,mode,size,crumbling,sort,setup,clear);
    }

    static RenderType layer(ResourceLocation texture) {
        return create("gdynworld_glb_emission",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,
                4096,false,false,CompositeState.builder()
                        .setShaderState(RENDERTYPE_EYES_SHADER)
                        .setTextureState(new TextureStateShard(texture,false,false))
                        .setTransparencyState(ADDITIVE_TRANSPARENCY)
                        .setDepthTestState(EQUAL_DEPTH_TEST)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));
    }
}
