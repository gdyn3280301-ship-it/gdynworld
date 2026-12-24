package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptPart;

/**
 * 物理组件：{@link BodyScript} 里的一个字段，自己声明形状、质量、摩擦和怎么连上去，换一辆车照样用。
 * 就是普通的脚本组件，参数、{@code @Update}、组件里放组件都一样能用。
 *
 * <ul>
 *   <li>和主体焊在一起的（车壳、座椅）：在 {@link #plan} 里加盒子；</li>
 *   <li>装在主体上的（车轮、门、转子）：在 {@link #attach} 里用 {@link Joints} 连上。另外的刚体用 {@link #child} 造，
 *       它会记住，重载以后还是原来那个；</li>
 *   <li>只出力的（发动机、螺旋桨、气球）：在 {@link #attach} 里 {@code Physics.attach(...)}。</li>
 * </ul>
 */
public abstract class BodyPart extends ScriptPart {
    private RigidBody body;

    /** 造的时候调一次。 */
    public void plan(BodyPlan plan) {}

    /** 刚体有了，把自己连上去。重载脚本以后也会调。 */
    public void attach(RigidBody body) {}

    /** 重载、关服、刚体没了（{@code body.active()} 是 false）。登记在 {@code script()} 名下的不用自己撤。 */
    public void detach(RigidBody body) {}

    /** 玩家点了这个零件（{@link #plan} 里加的盒子）。重写了就会登记。 */
    public void touched(RigidBody.Touch touch) {}

    /** 这个零件挨打了：近战、箭、爆炸。重写了就会登记。 */
    public void damaged(RigidBody.Damage damage) {}

    /** 这个零件的一处连接断了，{@code left()} 是 0 就是掉了。重写了就会登记。 */
    public void loosened(RigidBody.Loose loose) {}

    /** 还在主体上没有。没有自己盒子的组件一直是 false。 */
    public final boolean fitted() {
        return body != null && body.parts().contains(name());
    }

    /** 从主体上掉下来，返回掉下来的那块；已经掉了返回 null。 */
    protected final RigidBody breakOff() {
        return fitted() ? body.breakOff(name()) : null;
    }

    private boolean overrides(String method, Class<?> arg) {
        try {
            return getClass().getMethod(method, arg).getDeclaringClass() != BodyPart.class;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** 装在哪个刚体上，没装上是 null。 */
    public final RigidBody body() {
        return body;
    }

    @Override public final void onAttach(Object owner) {
        if (!(owner instanceof RigidBody b)) throw new IllegalStateException(getClass().getSimpleName() + " only works in a BodyScript");
        body = b;
        if (overrides("touched", RigidBody.Touch.class)) b.onTouch(script(), t -> {
            if (t.part().equals(name())) touched(t);
        });
        if (overrides("damaged", RigidBody.Damage.class)) b.onDamage(script(), d -> {
            if (d.part().equals(name())) damaged(d);
        });
        if (overrides("loosened", RigidBody.Loose.class)) b.onLoose(script(), l -> {
            if (l.part().equals(name())) loosened(l);
        });
        attach(b);
    }

    @Override public final void onDetach(Object owner) {
        if (body == null) return;
        try {
            detach(body);
            if (!body.active()) {
                RigidBody c = child();
                if (c != null) c.close();
            }
        } finally {
            body = null;
        }
    }

    private String key(String k) {
        return script().getClass().getSimpleName() + "." + name() + "." + k;
    }

    /**
     * 这个组件自己的另一个刚体（门、转子）。第一次用 {@code first} 造（记得 {@code keep}），以后都是同一个；主体没了它也没。
     * 已经用 {@link #abandon} 丢下的返回 null。
     */
    protected final RigidBody child(java.util.function.Supplier<RigidBody> first) {
        var data = body.data();
        if (data.getBoolean(key("lost"))) return null;
        RigidBody c = child();
        if (c != null) return c;
        if (data.hasUUID(key("body"))) {   // 造过，但已经不在了
            abandon();
            return null;
        }
        c = first.get();
        data.putUUID(key("body"), c.id());
        return c;
    }

    /** 现在的那个，没有是 null。 */
    protected final RigidBody child() {
        var data = body == null ? null : body.data();
        return data == null || !data.hasUUID(key("body")) ? null : Bodies.find(body.level(), data.getUUID(key("body")));
    }

    /** 不要它了：掉下来的门留在世界里，不再跟着主体。 */
    protected final void abandon() {
        body.data().remove(key("body"));
        body.data().putBoolean(key("lost"), true);
    }
}
