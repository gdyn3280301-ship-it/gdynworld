package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;

/**
 * 刚体脚本：挂在一个刚体上的脚本，和 NPC 脚本、建筑脚本平级。车、船、转盘、能开的箱子都写成一个。
 *
 * <pre>{@code
 * public class Cart extends BodyScript {
 *     final Hull hull = new Hull(new Vec3(1.6, 0.4, 3), 4);        // 物理组件，见 BodyPart
 *     final Tyre left = new Tyre(new Vec3(0.8, -0.3, 1)), right = new Tyre(new Vec3(-0.8, -0.3, 1));
 *
 *     @Update(interval = 1) public void drive(RigidBody cart) { ... }
 * }
 * Bodies.assemble(level, "mypack:Cart", pos, new Quaterniond());
 * }</pre>
 *
 * {@link Bodies#assemble} 先问脚本自己和每个组件要形状（{@link #plan}），拼成一个存档的刚体，再挂上脚本。
 * 重启、重载脚本以后会重新挂上（{@link #onAttach}），刚体还是原来那个，形状不会重新拼。
 * {@code @Update} 的参数是 {@link RigidBody}，区块没加载时不跑。
 */
public abstract class BodyScript extends ScriptBase {
    /** 造的时候调一次，加上脚本自己的形状。这时还没有刚体，参数（{@code Param}）也还没读。 */
    public void plan(BodyPlan plan) {}

    /** 挂上时，组件都装好以后。 */
    public void onAttach(RigidBody body) {}

    /** 摘掉时：重载、关服、刚体没了（那时 {@code body.active()} 是 false）。 */
    public void onDetach(RigidBody body) {}
}
