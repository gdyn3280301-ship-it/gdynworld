package com.gaodynasty.gdynworld.api.script;

/** 能带 {@link Param} 的脚本（服务端脚本、客户端脚本）：引擎在这里记它在每一列里的槽位。 */
public abstract class ParamHolder {
    /** 参数的槽位（引擎挂载时分配，-1 = 没挂）。 */
    int paramSlot = -1;
}
