package com.gaodynasty.gdynworld.api.physics;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import com.gaodynasty.gdynworld.internal.physics.PhysicsEngine;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

/**
 * 物理框架的核心服务（服务端）。核心只管：每刻一步、给来源同一份只读快照、把力 / 加速度 / 冲量合成一次、
 * 在原版移动之前写回速度增量（原版照常算重力、摩擦、水流、碰撞和落地）、登记的生命周期和统计。
 * 风场、阻力、浮力、目标速度控制器这些具体的东西写在脚本里，见示例 {@code examples/physics}。
 *
 * <pre>{@code
 * Region wind = Physics.region(level, box, (body, out) -> {
 *     Vec3 air = breeze.at(body.position(), body.time());        // 脚本自己的风场
 *     out.force(air.subtract(body.velocity()).scale(2));          // 线性阻力 F = k (u - v)
 * });
 * Handle push = Physics.attach(npc, (body, out) -> out.accel(0, 4, 0));
 * Physics.impulse(box, new Vec3(0, 30, 0));                       // 一次性冲量，下一步消费一次
 * wind.close();                                                   // 撤销
 * }</pre>
 *
 * 每一步的合成：{@code Δv = (Σa + ΣF / m) × dt + ΣJ / m + ΣΔv}，同一物体的来源按登记先后相加（结果和顺序无关，只是浮点稳定）。
 * 没被任何来源影响的实体完全不经过这里。本地玩家的移动由客户端算，增量发给本人的客户端加上。
 */
public final class Physics {
    /** 一步的时长（秒）。物理按游戏刻走，服务器卡了也不放大。 */
    public static final double DT = 0.05;
    /** 区域每条边最长（格）。超大范围的场请用全局的写法：挂到关心的物体上。 */
    public static final double MAX_REGION = 512;

    /** 质量属性 {@code gdynworld:mass}（所有活体都有，默认 1）。装备、药水、负重用属性修饰改，不要覆盖基础值。 */
    public static final net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> MASS =
            com.gaodynasty.gdynworld.internal.registry.GdynAttributes.MASS;

    private Physics() {}

    /** 只作用于这一个实体。实体离开世界（死亡、卸载、换维度）时撤掉。 */
    public static Handle attach(Entity entity, ForceSource source) {
        return PhysicsEngine.attach(entity, source);
    }

    /** 只作用于这个刚体，力加在质心。刚体没了就撤掉。睡着的受到不变的力不会被一直叫醒。 */
    public static Handle attach(RigidBody body, ForceSource source) {
        return PhysicsEngine.attach(body, source);
    }

    /** 作用于范围里的实体和刚体（默认去掉旁观者和 {@code noPhysics} 的）。 */
    public static Region region(ServerLevel level, AABB bounds, ForceSource source) {
        return PhysicsEngine.region(level, bounds, PhysicsEngine.DEFAULT_FILTER, source);
    }

    /** 作用于范围里满足条件的实体，不含刚体。 */
    public static Region region(ServerLevel level, AABB bounds, Predicate<Entity> filter, ForceSource source) {
        return PhysicsEngine.region(level, bounds, filter, source);
    }

    /** 一次性冲量（质量单位 × 格/秒），下一步消费一次，按质量换成速度。 */
    public static void impulse(Entity entity, Vec3 impulse) {
        PhysicsEngine.impulse(entity, impulse, true);
    }

    /** 一次性速度增量（格/秒），不看质量。 */
    public static void kick(Entity entity, Vec3 deltaV) {
        PhysicsEngine.impulse(entity, deltaV, false);
    }

    /** 质量。活体读属性 {@code gdynworld:mass}，玩家再乘服务端设置「玩家体重」；别的实体用 {@link #mass(Entity, double)} 设的值，没设是 1。 */
    public static double mass(Entity entity) {
        return PhysicsEngine.mass(entity);
    }

    /** 给非活体（掉落物、矿车、投射物）设质量，存在内存里，实体没了就忘。活体请用属性修饰。 */
    public static void mass(Entity entity, double mass) {
        PhysicsEngine.setMass(entity, mass);
    }

    /** 速度（格/秒）。 */
    public static Vec3 velocity(Entity entity) {
        return entity.getDeltaMovement().scale(1 / DT);
    }

    /**
     * 单个活体的重力倍率，走原版属性 {@code minecraft:gravity} 的临时修饰（{@code ADD_MULTIPLIED_TOTAL}，值 = 倍率 - 1）。
     * 属性会同步给客户端，玩家自己的客户端照这个算下落和跳跃，没有一刻延迟，所以玩家优先用它；
     * 区域、非活体（掉落物、船）用力源（脚本库 {@code physics/GravityScale}）。同一 id 再调是替换；
     * 不存档，实体重新加载就没了。倍率 0 是失重，负数是往上掉。
     */
    public static Handle gravityScale(LivingEntity entity, ResourceLocation id, double scale) {
        if (!Double.isFinite(scale)) throw new IllegalArgumentException("scale must be finite: " + scale);
        AttributeInstance attr = entity.getAttribute(Attributes.GRAVITY);
        if (attr == null) throw new IllegalStateException("entity has no gravity attribute: " + entity);
        attr.addOrUpdateTransientModifier(new AttributeModifier(id, scale - 1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        return new Handle() {
            @Override
            public void close() {
                attr.removeModifier(id);
            }

            @Override
            public boolean active() {
                return attr.hasModifier(id);
            }
        };
    }

    /** 一片风，吹得动刚体（船、飞机、气球），不直接推生物。{@code area} 以外没有。 */
    public static Handle wind(com.gaodynasty.gdynworld.api.script.ScriptBase owner, ServerLevel level, AABB area, WindField field) {
        return com.gaodynasty.gdynworld.internal.physics.air.Aero.wind(owner, level, () -> area, field);
    }

    /** 同上，范围会动：风扇、螺旋桨后面的风。 */
    public static Handle wind(com.gaodynasty.gdynworld.api.script.ScriptBase owner, ServerLevel level, java.util.function.Supplier<AABB> area, WindField field) {
        return com.gaodynasty.gdynworld.internal.physics.air.Aero.wind(owner, level, area, field);
    }

    /** 这里的风，格/秒，几片叠在一起的加起来。 */
    public static Vec3 wind(ServerLevel level, Vec3 at) {
        return com.gaodynasty.gdynworld.internal.physics.air.Aero.wind(level, at);
    }

    /** 空气多浓：海平面以下是 1，越高越稀，每高 300 格剩三分之一多一点。升力、阻力、热气球的提升都乘它。 */
    public static double airDensity(net.minecraft.world.level.Level level, double y) {
        return com.gaodynasty.gdynworld.internal.physics.air.Aero.thin(level, y);
    }

    /** 最近一步的统计。 */
    public static Stats stats() {
        return PhysicsEngine.stats();
    }

    /**
     * @param bodies   上一步受影响的物体数
     * @param samples  上一步调用来源的次数
     * @param attached 登记在单个实体上的来源数
     * @param regions  区域来源数
     * @param rejected 累计拒收的贡献（非有限数、来源抛错）
     * @param nanos    上一步所有维度合计耗时
     * @param lastError 最近一次拒收的原因（来源类名和原因），没有是空串
     */
    public record Stats(int bodies, int samples, int attached, int regions, long rejected, long nanos, String lastError) {}
}
