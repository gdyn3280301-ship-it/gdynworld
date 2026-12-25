package com.gaodynasty.gdynworld.internal.mixin.client;

import com.gaodynasty.gdynworld.internal.client.fx.terrain.MeshRuns;
import com.mojang.blaze3d.vertex.MeshData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** 区块编译线程算好的分段跟着网格走。 */
@Mixin(MeshData.class)
public abstract class MeshDataMixin implements MeshRuns.Holder {
    @Unique private MeshRuns gdynworld$runs;

    @Override public MeshRuns gdynworld$runs() { return gdynworld$runs; }

    @Override public void gdynworld$runs(MeshRuns runs) { gdynworld$runs = runs; }
}
