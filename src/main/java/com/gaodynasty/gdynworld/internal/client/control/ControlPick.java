package com.gaodynasty.gdynworld.internal.client.control;

import com.gaodynasty.gdynworld.internal.building.ClientBuildings;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * 控制模式里「鼠标指着哪座建筑」的统一判断。默认按点中的方块找包含它的建筑；
 * 开了「建筑优先」（默认 Caps Lock 切换）就按射线和建筑范围求交，选最近的一座，建筑塌了、方块空了也能点中。
 * 左键选中、右键、长按交互菜单、悬停提示、瞄准都用这里。
 */
public final class ControlPick {
    private static boolean buildingFirst;

    private ControlPick() {}

    public static boolean buildingFirst() {
        return buildingFirst;
    }

    public static void toggle() {
        buildingFirst = !buildingFirst;
        ControlToasts.local(buildingFirst ? "message.gdynworld.building_first.on" : "message.gdynworld.building_first.off");
    }

    /** 屏幕坐标 (x, y) 指着的建筑；{@code block} 是已经算好的指着的方块（可以是 null）。 */
    @Nullable
    public static ClientBuildings.View building(double x, double y, int width, int height, @Nullable BlockPos block) {
        if (buildingFirst) {
            return ClientBuildings.alongRay(ViewProjector.cameraPosition(), ViewProjector.rayDirection(x, y, width, height), 256);
        }
        return block != null ? ClientBuildings.at(block) : null;
    }
}
