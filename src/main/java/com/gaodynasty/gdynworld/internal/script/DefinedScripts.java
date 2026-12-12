package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Hit;
import com.gaodynasty.gdynworld.api.script.LivingScript;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.ScriptDef;
import com.gaodynasty.gdynworld.api.script.Update;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Field declarations share code, never a live script instance. */
final class DefinedScripts {
    private DefinedScripts() {}

    static List<ScriptType> collect(Class<?> owner, String origin, String sourceId) throws ReflectiveOperationException {
        var result = new ArrayList<ScriptType>();
        scan(owner, origin, sourceId, result);
        return result;
    }

    private static void scan(Class<?> owner, String origin, String sourceId, List<ScriptType> result) throws ReflectiveOperationException {
        for (var field : owner.getDeclaredFields()) {
            int flags = field.getModifiers();
            if (field.getType() != ScriptDef.class || !Modifier.isPublic(flags)
                    || !Modifier.isStatic(flags) || !Modifier.isFinal(flags)) continue;
            field.setAccessible(true);
            ScriptDef value = (ScriptDef) field.get(null);
            if (value == null) throw new IllegalArgumentException("Null ScriptDef: " + field);
            result.add(new ScriptType(value.snapshot(), origin, sourceId));
        }
        for (var nested : owner.getDeclaredClasses()) scan(nested, origin, sourceId, result);
    }

    static final class EntityInstance extends LivingScript<LivingEntity> {
        private final ScriptDef.Definition def;
        EntityInstance(ScriptDef.Definition def) { this.def = def; }

        @Override public void onAttach(LivingEntity self) { def.attach().accept(this, self); }
        @Override public void onDetach(LivingEntity self) { def.detach().accept(this, self); }
        @Override public void onDeal(LivingEntity self, Hit hit) { def.deal().accept(this, self, hit); }
        @Override public void onDamaged(LivingEntity self, Hit hit) { def.damaged().accept(this, self, hit); }
        @Update public void update(LivingEntity self) { def.update().accept(this, self); }
    }

    static final class RuleInstance extends RuleScript {
        private final ScriptDef.Definition def;
        RuleInstance(ScriptDef.Definition def) { this.def = def; }

        @Override public void onAttach(MinecraftServer server) { def.attach().accept(this, null); }
        @Override public void onDetach(MinecraftServer server) { def.detach().accept(this, null); }
        @Update public void update(MinecraftServer server) { def.update().accept(this, null); }
    }
}
