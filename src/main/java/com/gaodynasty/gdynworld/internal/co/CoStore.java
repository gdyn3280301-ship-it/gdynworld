package com.gaodynasty.gdynworld.internal.co;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** 协程存档及重载后找新方法的接入点（实现见 {@link CoSaves}）。 */
public interface CoStore {
    record Target(CoBody body, long shape, int locals) {}

    /** 拥有者卸载：存下来等它回来。返回 false 表示存不了（取消）。 */
    boolean sleep(CoTask task);

    /** 实体进世界：它的协程接着跑。 */
    void wake(ServerLevel level, Entity entity);

    /** 服务端脚本（重新）装好了：读档后等着的协程接着跑。 */
    void scriptsReloaded();

    /** 关服。 */
    void clear();

    /** 现在这一代脚本里的静态协程方法；找不到返回 null。 */
    @Nullable Target target(String method);
}
