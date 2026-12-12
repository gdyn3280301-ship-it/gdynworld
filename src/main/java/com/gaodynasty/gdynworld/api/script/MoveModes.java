package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.move.FlyMode;
import com.gaodynasty.gdynworld.internal.npc.ai.move.GroundMode;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 移动方式（{@link MoveMode}）的登记和切换。服务端。
 * <pre>{@code
 * MoveModes.set(npc, MoveModes.FLY);      // 飞起来：移动命令、攻击接近、技能接近都按飞行找路
 * MoveModes.set(npc, MoveModes.GROUND);   // 落回地面
 * }</pre>
 * 切换时先调旧方式的 {@code exit}、再调新方式的 {@code enter}；正在走的移动子树下一刻重新找路。移动方式跟着 NPC 存档。
 */
public final class MoveModes {
    public static final String GROUND = "lordera:ground";
    public static final String FLY = "lordera:fly";

    private static final Map<String, MoveMode> MODES = new ConcurrentHashMap<>();

    static {
        register(GroundMode.INSTANCE);
        register(FlyMode.INSTANCE);
    }

    private MoveModes() {}

    /** 登记一种移动方式（同 ID 覆盖）。 */
    public static void register(MoveMode mode) {
        MODES.put(mode.id(), mode);
    }

    @Nullable
    public static MoveMode get(String id) {
        return MODES.get(id);
    }

    /** 默认（地面）。 */
    public static MoveMode ground() {
        return GroundMode.INSTANCE;
    }

    public static MoveMode of(GdynNpc npc) {
        return npc.moveMode();
    }

    /** 换移动方式。ID 没登记返回 false。 */
    public static boolean set(GdynNpc npc, String id) {
        MoveMode mode = MODES.get(id);
        if (mode == null) {
            return false;
        }
        npc.setMoveMode(mode);
        return true;
    }
}
