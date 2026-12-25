package com.gaodynasty.gdynworld.internal.client.profile;

import com.gaodynasty.gdynworld.api.render.GpuResources;
import com.gaodynasty.gdynworld.api.render.RenderMetrics;
import com.gaodynasty.gdynworld.internal.client.asset.GlbBloom;
import com.gaodynasty.gdynworld.internal.client.fx.ObjectPasses;
import com.gaodynasty.gdynworld.internal.client.fx.TerrainPasses;
import com.gaodynasty.gdynworld.internal.client.fx.ZoomPass;
import com.gaodynasty.gdynworld.internal.profile.Leaks;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntPredicate;

/** {@link Leaks} 的客户端部分：客户端的登记表、显存估算、显卡上真正还在的对象。 */
public final class LeaksClient {
    /** 连着这么多个编号都没有，就当后面也没有了。 */
    private static final int GAP = 4096;

    private LeaksClient() {}

    /** 哪个线程调都行，在渲染线程上数。 */
    public static Map<String, Long> count() {
        var mc = Minecraft.getInstance();
        return mc == null ? Map.of() : mc.submit(LeaksClient::gather).join();
    }

    private static Map<String, Long> gather() {
        var out = new TreeMap<String, Long>();
        Leaks.scan(true, out);
        Leaks.put(out, "GPU bytes in script resources", GpuResources.bytes());
        Leaks.put(out, "GPU bytes in render targets", RenderMetrics.current().targetBytes());
        Leaks.put(out, "GPU bytes in object passes", ObjectPasses.bytes());
        Leaks.put(out, "GPU bytes in terrain passes", TerrainPasses.bytes());
        Leaks.put(out, "GPU bytes in zoom views", ZoomPass.bytes());
        Leaks.put(out, "GPU bytes in bloom", GlbBloom.bytes());
        // 不管谁建的都数得到，连原版的在内
        Leaks.put(out, "GL textures", alive(GL11C::glIsTexture));
        Leaks.put(out, "GL buffers", alive(GL15C::glIsBuffer));
        Leaks.put(out, "GL queries", alive(GL15C::glIsQuery));
        Leaks.put(out, "GL programs", alive(GL20C::glIsProgram));
        Leaks.put(out, "GL shaders", alive(GL20C::glIsShader));
        Leaks.put(out, "GL framebuffers", alive(GL30C::glIsFramebuffer));
        Leaks.put(out, "GL renderbuffers", alive(GL30C::glIsRenderbuffer));
        Leaks.put(out, "GL vertex arrays", alive(GL30C::glIsVertexArray));
        return out;
    }

    private static long alive(IntPredicate is) {
        long n = 0;
        for (int id = 1, last = 0; id - last <= GAP; id++) {
            if (is.test(id)) {
                n++;
                last = id;
            }
        }
        return n;
    }
}
