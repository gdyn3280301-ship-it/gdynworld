package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.config.GdynServerConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 物理里可以单独开关的拟真部分，都在服务端设置「拟真」里，默认全关。脚本用 {@link #on} 问，用 {@link #force} 临时改。
 * 三档预设一次改一批，{@link #TERRAIN} 不跟着预设走。
 */
public enum PhysicsRule {
    /** 船身会被压断、扭断。 */
    STRESS(1),
    /** 挖一半停手、被炸到没碎的方块留着裂纹。 */
    DAMAGE(1),
    /** 撞击打坏物体身上的方块，够狠就打穿。 */
    IMPACT(1),
    /** 撞击也打坏地图上的方块。建筑里的不算。 */
    TERRAIN(9),
    /** 箭和炮弹擦着硬东西会弹开。 */
    RICOCHET(1),
    /** 坏掉的地方冒烟、起火苗。 */
    SCARS(1),
    /** 活着的被撞狠了会翻滚倒地，过一会儿自己爬起来。 */
    KNOCKDOWN(2),
    /** 摩擦发热，烧红，胀开，烧红了泼水会裂。 */
    HEAT(2),
    /** 热的东西点着旁边能烧的，烧焦、烧塌。 */
    FIRE(2),
    /** 密封的房间有自己的温度、气压和氧气。 */
    ROOMS(2),
    /** 贴地升力、旋转的球拐弯、跟在后面省力、桨后面的风。 */
    AERO(1),
    /** 高空破舱会往外吸人。 */
    SUCTION(2),
    /** 石头抗压不抗拉。 */
    TENSION(2),
    /** 磁铁互相推拉、吸铁，见 {@link Magnets}。 */
    MAGNETS(2),
    /** 引力源：小行星、斥力罩、人工重力、失重舱，见 {@link Gravity}。 */
    GRAVITY(2),
    /** 受压面持续相对滑动时磨损较软的一侧。地图还需 TERRAIN。 */
    WEAR(9),
    /** 允许内置规则脚本在天然树干断开后提起上部树冠。 */
    FALLING_TREES(9);

    /** 从第几档预设开始打开，9 = 不跟预设。 */
    public final int tier;
    private final List<Forced> forced = new ArrayList<>(0);

    private record Forced(boolean on) {}

    PhysicsRule(int tier) {
        this.tier = tier;
    }

    /** 设置里的键，也是语言键的末尾。 */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean on() {
        return forced.isEmpty() ? GdynServerConfig.rule(this) : forced.get(forced.size() - 1).on;
    }

    /** 两边都能问，客户端按服务端说的。 */
    public boolean on(net.minecraft.world.level.Level level) {
        return level.isClientSide ? (com.gaodynasty.gdynworld.internal.physics.RulesPayload.client >> ordinal() & 1) != 0 : on();
    }

    /** 这个脚本在的时候强行打开或关上，不改设置。最后来的算数，脚本没了自动撤掉。 */
    public Handle force(ScriptBase owner, boolean on) {
        var f = new Forced(on);
        forced.add(f);
        return owner.own(new Handle() {
            private boolean live = true;

            @Override public void close() {
                if (!live) return;
                live = false;
                forced.removeIf(x -> x == f);
                owner.disown(this);
            }

            @Override public boolean active() {
                return live;
            }
        });
    }
}
