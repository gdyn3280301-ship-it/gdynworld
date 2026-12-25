package com.gaodynasty.gdynworld.internal.mixin;

import com.gaodynasty.gdynworld.internal.nbt.Bulk;
import net.minecraft.nbt.IntArrayTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.io.DataOutput;
import java.io.IOException;

@Mixin(IntArrayTag.class)
abstract class IntArrayTagMixin {
    @Shadow private int[] data;

    /**
     * @author Lord Era
     * @reason 一批一批写，字节和原版一样
     */
    @Overwrite
    public void write(DataOutput out) throws IOException {
        out.writeInt(data.length);
        Bulk.write(out, data);
    }
}
