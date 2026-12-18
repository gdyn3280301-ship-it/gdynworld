package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.internal.physics.SableBodies;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

/** 服务器线程上的临时刚体。无自动渲染、MC 实体、同步或存档。长度用格，时间用秒。 */
public final class RigidBodies {
    private RigidBodies() {}

    public interface Box extends Handle {
        /** 最近一次服务端采样的位置和朝向。四元数写入调用方的对象。 */
        Vec3 position();
        Quaterniond orientation(Quaterniond dest);
        Vec3 velocity();
        /** 以刚体局部坐标施加一次线冲量，单位为质量乘格/秒。 */
        void impulse(Vec3 localImpulse);
        /** 作用点为相对质心的局部偏移。 */
        void impulseAt(Vec3 localPoint, Vec3 localImpulse);
    }

    /** 在维度已加载后查询。静态物理管线不支持独立盒体。 */
    public static boolean available(ServerLevel level) { return SableBodies.available(level); }

    /** owner 传入脚本实例 this，按轴指定半尺寸（0..64 格，不含 0），质量必须为正。 */
    public static Box box(ScriptBase owner, ServerLevel level, Vec3 center, Vec3 halfExtents, double mass) {
        return box(owner,level,center,halfExtents,mass,new Quaterniond());
    }

    public static Box box(ScriptBase owner, ServerLevel level, Vec3 center, Vec3 halfExtents,
                          double mass, Quaterniondc orientation) {
        return SableBodies.create(owner,level,center,halfExtents,mass,orientation);
    }

    /** 锁定当前相对姿态，关闭返回的连接可独立拆分。任意一端释放时同步解除。 */
    public static Handle fix(ScriptBase owner, Box a, Box b) {
        return SableBodies.fix(owner,a,b);
    }

    public interface Hinge extends Handle {
        /** 相对初始姿态的角度范围，单位度，范围 [-180,180]。 */
        void limits(double minDegrees,double maxDegrees);
        /** 位置伺服。目标角以度表示，刚度、阻尼和最大扭矩使用物理后端单位。 */
        void servo(double degrees,double stiffness,double damping,double maxTorque);
    }

    /** 通过世界空间中的轴心和轴向连接两个盒体。以创建时相对姿态为零角。 */
    public static Hinge hinge(ScriptBase owner,Box a,Box b,Vec3 pivot,Vec3 axis) {
        return SableBodies.hinge(owner,a,b,pivot,axis);
    }
}
