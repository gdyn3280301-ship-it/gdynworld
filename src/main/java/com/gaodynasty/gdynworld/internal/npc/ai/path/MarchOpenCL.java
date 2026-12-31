package com.gaodynasty.gdynworld.internal.npc.ai.path;

import com.gaodynasty.gdynworld.internal.gpu.OpenClKernel;
import java.io.IOException;
import java.nio.ByteBuffer;

final class MarchOpenCL implements AutoCloseable {
    private final OpenClKernel kernel;
    MarchOpenCL() throws IOException {
        kernel = new OpenClKernel("march",MarchGpu.IN_BYTES,MarchGpu.OUT_BYTES);
    }
    ByteBuffer compute(ByteBuffer mask) { return kernel.compute(mask,1); }
    @Override public void close() { kernel.close(); }
}
