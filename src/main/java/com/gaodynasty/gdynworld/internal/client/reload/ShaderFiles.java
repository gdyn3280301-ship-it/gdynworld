package com.gaodynasty.gdynworld.internal.client.reload;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/** 着色器文件一个字都没变，就接着用编好的那些，不重编。 */
public final class ShaderFiles {
    private static @Nullable Map<ResourceLocation, ByteBuffer> built, reading;
    /** 上次 {@link #takeChanged} 以后变过没有。换到一半失败时后面的步骤没跑，要一直记到有人取走。 */
    private static boolean changed = true;

    private ShaderFiles() {}

    /** 和正在用的那些一样吗。 */
    public static boolean same(ResourceProvider from) {
        reading = GdynClientConfig.quietReload() && from instanceof GameRenderer.ResourceCache c ? read(c) : null;
        boolean same = reading != null && reading.equals(built);
        if (!same) changed = true;
        return same;
    }

    /** 着色器文件变过没有（取走就清掉）。原版那一步排在各模组的前面，所以换资源时问到的是这一次的。 */
    public static boolean takeChanged() {
        boolean c = changed;
        changed = false;
        return c;
    }

    /** 按刚才读的编好了。 */
    public static void built() {
        built = reading;
        reading = null;
    }

    private static @Nullable Map<ResourceLocation, ByteBuffer> read(GameRenderer.ResourceCache c) {
        var out = new HashMap<ResourceLocation, ByteBuffer>();
        for (var e : c.cache().entrySet()) {
            try (var in = e.getValue().open()) {
                out.put(e.getKey(), ByteBuffer.wrap(in.readAllBytes()));
            } catch (IOException ex) {
                return null;
            }
        }
        return out;
    }
}
