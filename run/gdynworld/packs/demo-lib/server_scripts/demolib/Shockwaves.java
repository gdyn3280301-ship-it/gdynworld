package demolib;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 库包示例：不是脚本，只是给别的包用的普通类。别的包在 pack.json 里写 {@code "depends": {"demo-lib": "^1.0.0"}}
 * 才能 import 它；没写依赖就用会报编译错误。
 */
public final class Shockwaves {
    private Shockwaves() {}

    /** 以 center 为中心把半径内（除了 source）的活体往外推，返回推到了几个。 */
    public static int push(ServerLevel level, LivingEntity source, Vec3 center, double radius, double strength) {
        int n = 0;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(radius), e -> e != source)) {
            Vec3 away = e.position().subtract(center);
            double d = away.length();
            if (d > radius || d < 1e-4) continue;
            Vec3 v = away.scale(strength * (1 - d / radius) / d).add(0, 0.25, 0);
            e.push(v.x, v.y, v.z);
            e.hurtMarked = true;
            n++;
        }
        return n;
    }
}
