package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.space.Aboard;
import com.gaodynasty.gdynworld.internal.physics.space.FarZone;
import com.gaodynasty.gdynworld.internal.physics.space.Ship;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/** {@link Aboard} 的客户端一半：对船上的方块动手时，把本地玩家的位置和朝向换算过去，做完还原。 */
public final class ClientAboard {
    private ClientAboard() {}

    public static <T> T on(BlockPos at, Function<@Nullable Ship, T> action) {
        var p = Minecraft.getInstance().player;
        Ship s = p == null || !FarZone.far(at) || FarZone.far(p.blockPosition()) ? null : FarZone.ship(p.level(), at);
        if (!(s instanceof ClientPieces.Piece)) return action.apply(null);   // 零件不换算，人留在原地
        var real = Aboard.Stance.of(p);
        Aboard.Stance.enter(p, s);
        try {
            return action.apply(s);
        } finally {
            real.put(p);
        }
    }
}
