package com.gaodynasty.gdynworld.api.render;

import com.gaodynasty.gdynworld.internal.client.fx.SceneLightTable;
import java.util.Collection;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * 光源与场景数据提交（客户端脚本用）。脚本按批提交光源，核心每帧合并（连同 GLB 模型的发光部件）、裁剪、排序，
 * 上传到一张缓冲纹理；光型、衰减、阴影、分簇算法都写在着色器里。
 *
 * <p>着色器里声明 {@code uniform samplerBuffer LightBuffer; uniform int LightCount;}，第 i 盏灯占 4 个纹素：
 * <ol start="0">
 *   <li>位置（相对镜头）xyz、范围</li>
 *   <li>方向 xyz、遮罩（{@code int(texel.w)}，24 位以内）</li>
 *   <li>颜色 rgb（线性，可大于 1）、来源（0 脚本、1 模型发光）</li>
 *   <li>四个参数（脚本自定，例如光型、锥角、软度、阴影视图编号）</li>
 * </ol>
 * 地形、对象通道和世界后处理都能读。默认裁剪：在视锥里、离镜头不超过 {@code 范围 + 渲染距离}，按距离由近到远，最多 {@link #max()} 盏。
 */
public final class SceneLights {
    private SceneLights() {}

    /** 一盏灯。{@code pos} 是世界坐标。 */
    public record Light(Vec3 pos, Vec3 dir, float r, float g, float b, float range, float p0, float p1, float p2, float p3, int mask) {
        /** 点光：颜色 0xRRGGBB 乘强度。 */
        public static Light point(Vec3 pos, int rgb, float intensity, float range) {
            return new Light(pos, Vec3.ZERO, ((rgb >> 16) & 255) / 255f * intensity, ((rgb >> 8) & 255) / 255f * intensity,
                    (rgb & 255) / 255f * intensity, range, 0, 0, 0, 0, 1);
        }

        public Light withDir(Vec3 dir) { return new Light(pos, dir, r, g, b, range, p0, p1, p2, p3, mask); }
        public Light withParams(float a, float b2, float c, float d) { return new Light(pos, dir, r, g, b, range, a, b2, c, d, mask); }
        public Light withMask(int m) { return new Light(pos, dir, r, g, b, range, p0, p1, p2, p3, m); }
    }

    /** 裁剪时的视图：镜头世界坐标、相对镜头的视图投影矩阵、渲染距离（格）。 */
    public record View(Vec3 camera, Matrix4fc viewProjection, float renderDistance) {}

    /** 可替换的分区与裁剪：从全部候选里挑出要上传的（顺序就是着色器里的编号），最多 {@code max} 盏。 */
    @FunctionalInterface
    public interface Culler {
        List<Light> select(List<Light> candidates, View view, int max);
    }

    /** 一批光源（同 ID 再取是同一批）。脚本重载时自动撤掉。 */
    public interface Batch extends AutoCloseable {
        String id();
        /** 换成这些灯（下一帧生效）。 */
        void set(Collection<Light> lights);
        void clear();
        @Override void close();
    }

    public static Batch batch(String id) { return SceneLightTable.batch(id); }

    /** 换掉默认裁剪；最后登记的生效，撤掉后回到默认。 */
    public static RenderHooks.Binding culler(Culler culler) { return SceneLightTable.culler(culler); }

    /** 每帧最多上传几盏（默认 256，1～4096）。 */
    public static void max(int max) { SceneLightTable.max(max); }

    public static int max() { return SceneLightTable.max(); }

    /** 上一帧实际上传了几盏。 */
    public static int count() { return SceneLightTable.count(); }

    /** 是否把 GLB 模型的发光部件也算进来（默认是）。 */
    public static void includeModelLights(boolean on) { SceneLightTable.includeModels(on); }
}
