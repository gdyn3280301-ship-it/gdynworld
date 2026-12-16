package com.gaodynasty.gdynworld.api.script;

/** 能带 {@link Param} 的脚本（服务端脚本、客户端脚本）：引擎在这里记它在每一列里的槽位。 */
public abstract class ParamHolder {
    /** 参数的槽位（引擎挂载时分配，-1 = 没挂）。 */
    int paramSlot = -1;
    /** 参数初始值（{@link #with}）：没有存档值时用它，不用句柄的默认值。 */
    @org.jetbrains.annotations.Nullable
    java.util.Map<Param<?>, Double> presets;

    /**
     * 给这份的参数一个初始值（组件、字段技能在声明处用）：{@code final Fireball meteor = new Fireball().with(Fireball.POWER, 5.0);}
     * 玩家在面板上改过的（存档里有的）照样用存档值。按范围、步长修正。可以连着写好几个。
     */
    @SuppressWarnings("unchecked")
    public final <T, S extends ParamHolder> S with(Param<T> param, T value) {
        Param.enginePreset(this, param, param.engineToNumber(value));
        return (S) this;
    }
}
