package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.nbt.Bulk;
import net.minecraft.nbt.NbtAccounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.io.DataInput;
import java.io.IOException;

@Mixin(targets = "net.minecraft.nbt.LongArrayTag$1")
abstract class LongArrayTypeMixin {
    /**
     * @author Lord Era
     * @reason 一批一批读，结果和原版一样
     */
    @Overwrite
    private static long[] readAccounted(DataInput in, NbtAccounter accounter) throws IOException {
        accounter.accountBytes(24L);
        int n = in.readInt();
        accounter.accountBytes(8L, n);
        long[] out = new long[n];
        Bulk.read(in, out);
        return out;
    }
}
