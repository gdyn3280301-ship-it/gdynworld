package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.nbt.Bulk;
import net.minecraft.nbt.NbtAccounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

import java.io.DataInput;
import java.io.IOException;

@Mixin(targets = "net.minecraft.nbt.IntArrayTag$1")
abstract class IntArrayTypeMixin {
    /**
     * @author Lord Era
     * @reason 一批一批读，结果和原版一样
     */
    @Overwrite
    private static int[] readAccounted(DataInput in, NbtAccounter accounter) throws IOException {
        accounter.accountBytes(24L);
        int n = in.readInt();
        accounter.accountBytes(4L, n);
        int[] out = new int[n];
        Bulk.read(in, out);
        return out;
    }
}
