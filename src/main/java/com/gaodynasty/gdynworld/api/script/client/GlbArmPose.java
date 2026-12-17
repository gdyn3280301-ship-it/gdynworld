package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.script.ScriptOwner;
import com.mojang.logging.LogUtils;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;

import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Predicate;

/** 仅在指定挂载存在时调整第三人称玩家的肩关节。左右分开，未调用 rotation 的一侧保留原动作。 */
public final class GlbArmPose {
    private GlbArmPose() {}

    @FunctionalInterface public interface Controller {
        void pose(AbstractClientPlayer player, HumanoidArm side, Control out);
    }
    /** 单次回调内有效。头部与肩部角度均为度。 */
    public interface Control {
        double yaw();
        double pitch();
        /** 原版肩关节父坐标中的目标欧拉角。0 保持当前动作，1 完全采用目标。 */
        void rotation(double xDeg, double yDeg, double zDeg, double weight);
    }

    private record Binding(String id, Controller controller) {}
    private static final LinkedHashMap<String,Binding> bindings = new LinkedHashMap<>();
    private static final ScriptOwner.Tags<String> owners = ScriptOwner.Tags.byKey();
    private static Binding[] active = new Binding[0];
    private static Scope current;
    private static final Scope shared = new Scope();

    /** 在 init 注册。同 ID 替换，多份挂载按登记顺序混合。 */
    public static void register(String modelId, Controller controller) {
        if (modelId.length()>160 || !modelId.contains(":") || ResourceLocation.tryParse(modelId)==null)
            throw new IllegalArgumentException(modelId);
        var binding = new Binding(modelId, Objects.requireNonNull(controller));
        bindings.put(owners.tag(modelId),binding);
        active = bindings.values().toArray(Binding[]::new);
    }
    public static void unregister(String id) {
        owners.forget(id);
        if (bindings.remove(id)!=null) active = bindings.values().toArray(Binding[]::new);
    }
    public static void clear() { owners.clear(); bindings.clear(); active = new Binding[0]; }
    public static void purge(Predicate<Class<?>> stale) { owners.purge(stale,GlbArmPose::unregister); }

    /** 供玩家渲染器内部使用。第一人称手臂渲染也会调用 setupAnim，不在该作用域内。 */
    public static Scope begin(AbstractClientPlayer player) {
        if (active.length==0 && current==null) return null;
        Scope next = current==null ? shared : new Scope();
        next.previous = current;
        next.player = player;
        return current = next;
    }
    public static void apply(PlayerModel<?> model, AbstractClientPlayer player, float yaw, float pitch) {
        var scope = current;
        if (scope==null || scope.player!=player || scope.applied || player.isSpectator()) return;
        scope.applied = true;
        scope.right.reset(yaw,pitch);
        scope.left.reset(yaw,pitch);
        for (var b:active) {
            if (!ClientPlayerModels.attached(player,b.id)) continue;
            try {
                b.controller.pose(player,HumanoidArm.RIGHT,scope.right);
                b.controller.pose(player,HumanoidArm.LEFT,scope.left);
                scope.right.commit(model.rightArm,model.rightSleeve);
                scope.left.commit(model.leftArm,model.leftSleeve);
            } catch (RuntimeException ex) {
                if (bindings.get(b.id)==b) unregister(b.id);
                LogUtils.getLogger().error("Disabled shoulder controller {}",b.id,ex);
            } finally {
                scope.right.weight = scope.left.weight = 0;
            }
        }
    }

    public static final class Scope implements AutoCloseable {
        private Scope() {}
        private Scope previous;
        private AbstractClientPlayer player;
        private boolean applied;
        private final Side left = new Side(), right = new Side();
        @Override public void close() {
            left.restore();
            right.restore();
            current = previous;
            previous = null;
            player = null;
            applied = false;
        }
    }

    static final class Side implements Control {
        private double yaw, pitch, x, y, z, weight;
        private ModelPart arm, sleeve;
        private float ax, ay, az, sx, sy, sz;
        void reset(double yaw, double pitch) { this.yaw=yaw; this.pitch=pitch; weight=0; }
        public double yaw() { return yaw; }
        public double pitch() { return pitch; }
        public void rotation(double x, double y, double z, double weight) {
            if (!(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && weight>=0 && weight<=1))
                throw new IllegalArgumentException("Invalid shoulder rotation or weight");
            this.x=x; this.y=y; this.z=z; this.weight=weight;
        }
        private float mix(float from, double degrees) {
            double to = Math.toRadians(degrees%360);
            return (float)(from + Math.IEEEremainder(to-from,2*Math.PI)*weight);
        }
        void commit(ModelPart a, ModelPart s) {
            if (weight==0) return;
            if (arm==null) {
                arm=a; sleeve=s;
                ax=a.xRot; ay=a.yRot; az=a.zRot;
                sx=s.xRot; sy=s.yRot; sz=s.zRot;
            }
            a.setRotation(mix(a.xRot,x),mix(a.yRot,y),mix(a.zRot,z));
            s.setRotation(a.xRot,a.yRot,a.zRot);
        }
        void restore() {
            if (arm==null) return;
            arm.setRotation(ax,ay,az);
            sleeve.setRotation(sx,sy,sz);
            arm=null; sleeve=null;
        }
    }
}
