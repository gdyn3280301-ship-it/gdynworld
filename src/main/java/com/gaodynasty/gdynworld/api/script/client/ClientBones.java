package com.gaodynasty.gdynworld.api.script.client;



import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * 玩家和人形 NPC 模型上的点在这一帧的世界坐标（动画、挥手都算进去），刀光贴着武器尖端、特效挂在手上用。
 * 只有画出来的 NPC 才有；第一次问某个 NPC 后的一秒内每帧都记（没人问的不算），所以第一次可能拿到 null。
 * 骨骼：{@code head}（头顶）、{@code eyes}、{@code body}（胸口）、{@code right_hand} / {@code left_hand}（握持点）、
 * {@code right_tip} / {@code left_tip}（手持物品前端，约一把剑长）、{@code right_foot} / {@code left_foot}。
 * 换了外观模型（{@code NpcLook.model}）的拿不到。
 * <pre>{@code
 * Vec3 tip = ClientBones.of(npc, "right_tip");
 * if (tip != null) trail.add(tip);
 * }</pre>
 */
public final class ClientBones {
    private record Frame(long frame, Map<String, Vec3> points) {}

    private static final Map<Integer, Frame> LAST = new HashMap<>();
    private static final Map<Integer, Long> WANTED = new HashMap<>();
    private static final long WANT_MILLIS = 1000;

    private ClientBones() {}

    /** 这一帧（或上一帧）这个骨骼点的世界坐标；没有返回 null。 */
    @Nullable
    public static Vec3 of(Entity entity, String bone) {
        WANTED.put(entity.getId(), net.minecraft.Util.getMillis());
        Frame f = LAST.get(entity.getId());
        if (f == null || frame() - f.frame > 2) {
            return null;
        }
        return f.points.get(bone);
    }

    /** World-space GLB node axes, with forward along local -Z. */
    public record Socket(Vec3 position,Vec3 forward,Vec3 up) {}

    /** Request a named GLB node on a mounted model. First call may return null. */
    @Nullable
    public static Socket socket(net.minecraft.world.entity.LivingEntity entity,String modelId,String nodeName) {
        if(!ClientPlayerModels.attached(entity,modelId)) return null;
        return com.gaodynasty.gdynworld.internal.client.asset.GlbSockets.request(entity,modelId,nodeName,currentFrame);
    }

    private static long currentFrame;
    public static void nextFrame() {
        currentFrame++;
        com.gaodynasty.gdynworld.internal.client.asset.GlbSockets.frame(currentFrame);
    }
    private static long frame() { return currentFrame; }

    /** 引擎用：这个 NPC 这一帧要不要记。 */
    public static boolean wanted(Entity npc) {
        Long at = WANTED.get(npc.getId());
        if (at == null) {
            return false;
        }
        if (net.minecraft.Util.getMillis() - at > WANT_MILLIS) {
            WANTED.remove(npc.getId());
            LAST.remove(npc.getId());
            return false;
        }
        return true;
    }

    /**
     * 引擎用（人形渲染器最后一层调）：{@code base} 是实体渲染开始时的姿势矩阵（原点 = 实体脚下），{@code model} 是模型空间的矩阵。
     */
    public static void capture(Entity npc, Matrix4f base, Matrix4f model, HumanoidModel<?> m, Vec3 feet) {
        Matrix4f toLocal = new Matrix4f(base).invert();
        Map<String, Vec3> out = new HashMap<>(12);
        out.put("head", point(toLocal, model, m.head, 0, -8.5F, 0, feet));
        out.put("eyes", point(toLocal, model, m.head, 0, -4, -4, feet));
        out.put("body", point(toLocal, model, m.body, 0, 4, 0, feet));
        out.put("right_hand", point(toLocal, model, m.rightArm, -1, 10, -2, feet));
        out.put("left_hand", point(toLocal, model, m.leftArm, 1, 10, -2, feet));
        out.put("right_tip", point(toLocal, model, m.rightArm, -1, 9, -16, feet));
        out.put("left_tip", point(toLocal, model, m.leftArm, 1, 9, -16, feet));
        out.put("right_foot", point(toLocal, model, m.rightLeg, 0, 12, 0, feet));
        out.put("left_foot", point(toLocal, model, m.leftLeg, 0, 12, 0, feet));
        LAST.put(npc.getId(), new Frame(frame(), out));
    }

    /** 部件里的一点（像素），先按部件的位置、旋转摆好，再换到世界坐标。 */
    private static Vec3 point(Matrix4f toLocal, Matrix4f model, ModelPart part, float px, float py, float pz, Vec3 feet) {
        Matrix4f m = new Matrix4f(model);
        m.translate(part.x / 16F, part.y / 16F, part.z / 16F);
        if (part.xRot != 0 || part.yRot != 0 || part.zRot != 0) {
            m.rotateZYX(part.zRot, part.yRot, part.xRot);
        }
        Vector3f v = m.transformPosition(new Vector3f(px / 16F, py / 16F, pz / 16F));
        toLocal.transformPosition(v);
        return feet.add(v.x, v.y, v.z);
    }

    /** 引擎用：换世界时清空。 */
    public static void clear() {
        LAST.clear();
        WANTED.clear();
        com.gaodynasty.gdynworld.internal.client.asset.GlbSockets.clear();
    }
}
