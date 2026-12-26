package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.CompressionEncoder;
import net.minecraft.network.VarInt;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.zip.Deflater;

/** 保留协议、长度上限和原版小包路径。JDK zlib 直接从 Netty 单段缓冲读写。 */
@Mixin(CompressionEncoder.class)
abstract class CompressionEncoderMixin {
    @Shadow @Final private Deflater deflater;
    @Shadow private int threshold;
    @Unique private boolean gdynworld$fast;

    @Inject(method = "encode(Lio/netty/channel/ChannelHandlerContext;Lio/netty/buffer/ByteBuf;Lio/netty/buffer/ByteBuf;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void gdynworld$compress(ChannelHandlerContext ctx, ByteBuf input, ByteBuf output, CallbackInfo ci) {
        int size = input.readableBytes();
        if (size < threshold || size == 0 || size > 8388608) return;
        boolean fast = input.nioBufferCount() == 1 && output.nioBufferCount() == 1 && GdynServerConfig.fastCompression();
        if (fast != gdynworld$fast) {
            deflater.setLevel(fast ? Deflater.BEST_SPEED : Deflater.DEFAULT_COMPRESSION);
            gdynworld$fast = fast;
        }
        if (!fast) return;
        VarInt.write(output, size);
        try {
            deflater.setInput(input.nioBuffer(input.readerIndex(), size));
            deflater.finish();
            while (!deflater.finished()) {
                output.ensureWritable(8192);
                int offset = output.writerIndex();
                int written = deflater.deflate(output.nioBuffer(offset, output.writableBytes()));
                output.writerIndex(offset + written);
            }
            input.skipBytes(size);
        } finally {
            deflater.reset();
        }
        ci.cancel();
    }
}
