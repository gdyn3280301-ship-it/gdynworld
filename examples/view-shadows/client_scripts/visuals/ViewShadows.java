package visuals;

import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.RenderViews;
import com.gaodynasty.gdynworld.api.render.SkyState;
import com.gaodynasty.gdynworld.api.render.SpatialData;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.script.client.ClientShaders;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * 光影核心第三批验收（13、14）：三级太阳阴影共用一张 2048 的深度图集（近的每帧、中的隔帧、远的每 4 帧），后处理按级联采样压暗阴影；
 * 另订阅相机周围的区段，左上角显示还没处理的区段数、已处理的区段、发光方块数和不透光方块数。
 * 「显示」：0 阴影、1 按级联着色（红近 / 绿中 / 蓝远）、2 右下角看图集。「区段统计」关掉就撤订阅。
 */
public final class ViewShadows extends ClientScript {
    static final Param.Int MODE = Param.integer("mode", 0).range(0, 2);
    static final Param.Bool VOXELS = Param.bool("voxels", true);
    private static final float[] EXTENT = {12, 36, 96};

    private final List<RenderHooks.Binding> views = new ArrayList<>();
    private SpatialData.Subscription sub;
    private long post;
    private int shown = -1, sections, emitters, solid;

    @Override
    public void init() {
        String why = RenderViews.unavailable();
        if (why != null) {
            LogUtils.getLogger().warn("ViewShadows views inactive: {}", why);
            return;
        }
        for (int i = 0; i < 3; i++) {
            views.add(RenderViews.view("demo:cascade" + i)
                    .orthographic(ViewShadows::towardLight, EXTENT[i])
                    .resolution(1024)
                    .atlas("demo:shadows", 2048, (i & 1) * 1024, (i >> 1) * 1024)
                    .every(1 << i)
                    .publish("Cascade" + i)
                    .install());
        }
    }

    /** 白天跟太阳，夜里跟月亮（都在地平线下时视图照画，着色器按 PInfo 判断）。 */
    private static Vector3f towardLight() {
        SkyState sky = SkyState.current();
        Vec3 d = sky.sun().y > 0.05 ? sky.sun() : sky.moon();
        return new Vector3f((float) d.x, (float) Math.max(d.y, 0.05), (float) d.z);
    }

    @Override
    public void tick() {
        int mode = MODE.get(this);
        if (!views.isEmpty() && mode != shown) {
            shown = mode;
            if (post != 0) ClientShaders.stop(post);
            post = ClientShaders.screen("server:view_shadows", Shaders.screen().loop()
                    .uniform("WorldPost", 1).uniform("PostOrder", 150).uniform("Mode", mode));
        }
        boolean voxels = VOXELS.get(this);
        if (voxels && sub == null) {
            sub = SpatialData.subscribe(() -> Minecraft.getInstance().gameRenderer.getMainCamera().getPosition(), 3, 2, 2);
            sections = emitters = solid = 0;
        } else if (!voxels && sub != null) {
            sub.close();
            sub = null;
        }
        if (sub != null) sub.poll(key -> {
            var s = SpatialData.section(key);
            if (s.state() != SpatialData.State.DATA) return;
            sections++;
            emitters += s.emitters().length;
            for (long bits : s.solid()) solid += Long.bitCount(bits);
        }, 32);
    }

    @Override
    public void renderHud(GuiGraphics g, float partialTick) {
        if (sub == null) return;
        g.drawString(Minecraft.getInstance().font, Component.translatable("hud.ViewShadows.stats",
                sub.pending(), sections, emitters, solid), 4, 4, 0xFFFFFF, true);
    }

    @Override
    public void close() {
        if (post != 0) ClientShaders.stop(post);
        post = 0;
        shown = -1;
        for (var v : views) v.close();
        views.clear();
        if (sub != null) sub.close();
        sub = null;
    }
}
