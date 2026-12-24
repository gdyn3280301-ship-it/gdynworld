package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.physics.ClientFlow;
import net.minecraft.world.phys.Vec3;

/** 客户端看到的气流：风，加上附近的船、飞机把空气推开、拖在身后。自己画的粒子每刻照它挪，就会绕着机翼走。 */
public final class Airflow {
    private Airflow() {}

    /** 这一点的空气往哪走，格/秒。 */
    public static Vec3 at(Vec3 world) {
        return ClientFlow.still() ? Vec3.ZERO : ClientFlow.at(world);
    }

    /** 附近一点风都没有，不用一个个问。 */
    public static boolean still() {
        return ClientFlow.still();
    }
}
