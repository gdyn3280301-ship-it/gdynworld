package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link Bodies.Builder} 里只有引擎看得懂的那几样，公共接口上不露出来。每个 Builder 都是它。 */
public final class BodySpec extends Bodies.Builder {
    /** 能放方块的平面。 */
    public final List<BuildArea> areas = new ArrayList<>(0);
    /** 零件靠哪几处装着，和没有碰撞盒的零件。 */
    public final List<Hold> holds = new ArrayList<>(0);
    public final Map<String, Hold.Tack> tacks = new HashMap<>();
    /** 零件自己的外观。 */
    public final Map<String, PartLook> looks = new LinkedHashMap<>();
    /** 挖得动的零件。 */
    public final Map<String, PartDig> digs = new LinkedHashMap<>();

    public BodySpec(ScriptBase owner, ServerLevel level, Colliders.Shape shape) {
        super(owner, level, shape);
    }

    public static BodySpec of(Bodies.Builder b) { return (BodySpec) b; }
}
