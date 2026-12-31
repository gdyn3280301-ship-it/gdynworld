package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

/** Host callback ordering and resources belonging to one attachment.
 * Whole-host shutdown dispatches every detach hook before releasing resources. */
final class ScriptLifecycle {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private ScriptLifecycle() {}

    static void detachOne(ScriptHost host, ScriptHost.Attached a) {
        if (a.type().has(ScriptType.DETACH)) {
            try {
                detach(host, a);
            } catch (Throwable t) {
                if (com.gaodynasty.gdynworld.api.script.ScriptFaults.record(a.script().getClass(),"onDetach",host.owner,t)) LOGGER.error("Script {} failed in onDetach", a.type().name, t);
            }
        }
        release(a);
    }

    static void release(ScriptHost.Attached a) {
        try {
            a.script().engineCloseOwned();
        } finally {
            ScriptParams.release(a);
        }
    }

    /** 实体脚本的 onAttach / onDetach（类型参数擦除后都是 LivingEntity；挂载时已按层检查过实体类型）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void attachLiving(com.gaodynasty.gdynworld.api.script.LivingScript s, LivingEntity e, boolean attach) {
        if (attach) {
            s.onAttach(e);
        } else {
            s.onDetach(e);
        }
    }

    static void attach(ScriptHost.Attached a, ScriptHost host) {
        if (host.owner instanceof LivingEntity e && a.script() instanceof com.gaodynasty.gdynworld.api.script.LivingScript<?> s) {
            attachLiving(s, e, true);
        } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
            s.onAttach(host.level, b);
        } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
            s.onAttach(server);
        } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
            s.onAttach(level);
        } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
            s.onLoad(chunk);
        }
        for (ScriptInherit.PartRef part : a.type().parts) {
            Components.onAttach(part.of(a.script()), host.owner);
        }
        // 刚体脚本要用装好的轮子、转子
        if (host.owner instanceof BodyBase body && a.script() instanceof com.gaodynasty.gdynworld.api.physics.BodyScript s) s.onAttach(body);
    }

    private static void detachParts(ScriptHost.Attached a, ScriptHost host) {
        for (ScriptInherit.PartRef part : a.type().parts) {
            try {
                Object o = part.of(a.script());
                try {
                    Components.onDetach(o, host.owner);
                } finally {
                    Components.unbind(o);
                }
            } catch (Throwable failure) {
                LOGGER.error("Failed to detach component of {}", a.type().name, failure);
            }
        }
    }

    static void detach(ScriptHost host, ScriptHost.Attached a) {
        try {
            if (host.owner instanceof LivingEntity e && a.script() instanceof com.gaodynasty.gdynworld.api.script.LivingScript<?> s) {
                attachLiving(s, e, false);
            } else if (host.owner instanceof BuildingInstance b && a.script() instanceof BuildingScript s) {
                s.onDetach(host.level, b);
            } else if (host.owner instanceof MinecraftServer server && a.script() instanceof com.gaodynasty.gdynworld.api.script.RuleScript s) {
                s.onDetach(server);
            } else if (host.owner instanceof ServerLevel level && a.script() instanceof com.gaodynasty.gdynworld.api.script.DimensionScript s) {
                s.onDetach(level);
            } else if (host.owner instanceof com.gaodynasty.gdynworld.api.script.ChunkArea chunk && a.script() instanceof com.gaodynasty.gdynworld.api.script.ChunkScript s) {
                s.onUnload(chunk);
            } else if (host.owner instanceof BodyBase body && a.script() instanceof com.gaodynasty.gdynworld.api.physics.BodyScript s) {
                s.onDetach(body);
            }
        } finally {
            detachParts(a, host);
        }
    }
}
