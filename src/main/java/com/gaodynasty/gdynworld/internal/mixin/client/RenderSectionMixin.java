package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.terrain.Regions;
import com.gaodynasty.gdynworld.internal.client.fx.terrain.Slice;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** 不透明的几层换成放在共用缓冲里的一段。 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class RenderSectionMixin implements Regions.Section {
    @Unique private static final Slice[] gdynworld$NONE = {};
    @Shadow @Final private Map<RenderType, VertexBuffer> buffers;
    @Unique private Slice[] gdynworld$slices = gdynworld$NONE;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gdynworld$share(CallbackInfo ci) {
        if (Regions.on()) gdynworld$slices = Regions.slices((SectionRenderDispatcher.RenderSection) (Object) this, buffers);
    }

    @Override public Slice[] gdynworld$slices() { return gdynworld$slices; }
}
