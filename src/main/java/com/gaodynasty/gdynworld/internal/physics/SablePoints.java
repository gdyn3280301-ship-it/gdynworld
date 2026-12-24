package com.gaodynasty.gdynworld.internal.physics;

import com.mojang.logging.LogUtils;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** 装了 Sable 时，原版射线命中它船上的方块给的是存储坐标，换成看到的位置再比远近。没装就原样返回。 */
public final class SablePoints {
    private SablePoints() {}

    private static final MethodHandle PROJECT=resolve();

    private static MethodHandle resolve() {
        if(!ModList.get().isLoaded("sable")) return null;
        try {
            Object helper=Class.forName("dev.ryanhcode.sable.Sable").getField("HELPER").get(null);
            return MethodHandles.publicLookup().findVirtual(helper.getClass(),"projectOutOfSubLevel",
                    MethodType.methodType(Vec3.class,Level.class,Vec3.class)).bindTo(helper);
        } catch(ReflectiveOperationException | LinkageError e) {
            LogUtils.getLogger().error("Could not bind Sable coordinate projection",e);
            return null;
        }
    }

    public static Vec3 world(Level level,Vec3 point) {
        if(PROJECT==null) return point;
        try { return (Vec3)PROJECT.invokeExact(level,point); }
        catch(RuntimeException | Error e) { throw e; }
        catch(Throwable e) { throw new IllegalStateException("Sable coordinate projection failed",e); }
    }
}
