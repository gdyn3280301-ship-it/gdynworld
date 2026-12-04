package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.Skill;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * 保存已加载脚本类的类型、重写的回调和技能。每次加载或重载解析一次，每次挂载创建独立实例。
 */
final class ScriptType {
    /** 宿主种类，也是优先级的第一层：规则 > 维度 > 建筑 / NPC。 */
    enum Kind { NPC, BUILDING, DIMENSION, RULE, CHUNK, PLAYER }

    /** 回调位标记。 */
    static final int ATTACH = 1, DETACH = 1 << 1, TICK = 1 << 2, HURT = 1 << 3, DEATH = 1 << 4, KILL = 1 << 5,
            WORKING = 1 << 6, BROKEN = 1 << 7, RESIDENT_ENTER = 1 << 8, RESIDENT_LEAVE = 1 << 9, PICKUP = 1 << 10, WAKE = 1 << 11;

    /** 一个技能定义，可以是脚本方法或 {@link Skill} 内部类。 */
    record EffectDef(String id, Effect effect, @Nullable Method method, @Nullable Method when,
                     @Nullable Constructor<?> skillConstructor, boolean needsOuter) {}

    final String name;
    /** 稳定脚本 ID（来源:路径）。 */
    final String id;
    /** 来源：core / 模组 ID / server。 */
    final String origin;
    /** @Script：默认启用、允许多开。 */
    final boolean defaultOn, multi;
    final Kind kind;
    final Class<? extends ScriptBase> type;
    final int hooks;
    final List<EffectDef> effects;

    /** 一个 {@link com.gaodynasty.gdynworld.api.script.Update} 方法。{@code elem} 是方法拿到的东西的种类。 */
    record UpdateDef(String id, com.gaodynasty.gdynworld.api.script.Update annotation, Method method, @Nullable Method when, Elem elem) {
        /** GLOBAL：规则 / 维度脚本，参数是服务器 / 维度。 */
        enum Elem { ENTITY, DATA_ONLY, DATA_OR_ENTITY, BUILDING, GLOBAL, CHUNK, PLAYER }
    }

    final List<UpdateDef> updates;
    /** 挂原版回调的钩子（NPC、规则、维度脚本）。 */
    final List<Hooks.Def> hookDefs;
    /** 改写别的脚本的方法（@Before 等带 #，和 @Remove）。 */
    final List<Hooks.Def> patchDefs;
    /** 可调参数和按钮（{@code @Param} / {@code @Button}）。 */
    final List<ScriptParams.Def> params;

    private ScriptType(String name, String id, String origin, boolean defaultOn, boolean multi, Kind kind, Class<? extends ScriptBase> type, int hooks, List<EffectDef> effects,
                       List<UpdateDef> updates, List<ScriptParams.Def> params) {
        this.updates = updates;
        this.patchDefs = List.copyOf(Hooks.parsePatches(type));
        this.hookDefs = kind == Kind.BUILDING || kind == Kind.CHUNK || kind == Kind.PLAYER ? List.of() : List.copyOf(Hooks.parse(type, GdynNpc.class));
        this.params = params;
        this.name = name;
        this.id = id;
        this.origin = origin;
        this.defaultOn = defaultOn;
        this.multi = multi;
        this.kind = kind;
        this.type = type;
        this.hooks = hooks;
        this.effects = effects;
    }

    boolean has(int hook) {
        return (hooks & hook) != 0;
    }

    /** 解析已编译的脚本类。抽象类和不属于 NpcScript 或 BuildingScript 的类返回 null。 */
    @Nullable
    @SuppressWarnings("unchecked")
    static ScriptType of(Class<?> cls, String id, String origin) throws ReflectiveOperationException {
        if (Modifier.isAbstract(cls.getModifiers()) || cls.getEnclosingClass() != null) {
            return null;
        }
        Kind kind;
        int hooks = 0;
        if (NpcScript.class.isAssignableFrom(cls)) {
            kind = Kind.NPC;
            hooks |= bit(cls, NpcScript.class, ATTACH, "onAttach", GdynNpc.class);
            hooks |= bit(cls, NpcScript.class, DETACH, "onDetach", GdynNpc.class);
        } else if (BuildingScript.class.isAssignableFrom(cls)) {
            kind = Kind.BUILDING;
            hooks |= bit(cls, BuildingScript.class, ATTACH, "onAttach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, DETACH, "onDetach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, TICK, "onTick", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, WORKING, "onWorking", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, BROKEN, "onBroken", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_ENTER, "onResidentEnter", ServerLevel.class, BuildingInstance.class, CompoundTag.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_LEAVE, "onResidentLeave", ServerLevel.class, BuildingInstance.class, Entity.class);
        } else if (com.gaodynasty.gdynworld.api.script.RuleScript.class.isAssignableFrom(cls)) {
            kind = Kind.RULE;
            // 规则 / 维度脚本的 onAttach / onDetach 也要登记，不然引擎不会调用（core:BasicCombat 靠它登记寻敌反应）
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, ATTACH, "onAttach", net.minecraft.server.MinecraftServer.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, DETACH, "onDetach", net.minecraft.server.MinecraftServer.class);
        } else if (com.gaodynasty.gdynworld.api.script.DimensionScript.class.isAssignableFrom(cls)) {
            kind = Kind.DIMENSION;
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.DimensionScript.class, ATTACH, "onAttach", ServerLevel.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.DimensionScript.class, DETACH, "onDetach", ServerLevel.class);
        } else if (com.gaodynasty.gdynworld.api.script.PlayerScript.class.isAssignableFrom(cls)) {
            kind = Kind.PLAYER;
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.PlayerScript.class, ATTACH, "onAttach", net.minecraft.server.level.ServerPlayer.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.PlayerScript.class, DETACH, "onDetach", net.minecraft.server.level.ServerPlayer.class);
        } else if (com.gaodynasty.gdynworld.api.script.ChunkScript.class.isAssignableFrom(cls)) {
            kind = Kind.CHUNK;
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, ATTACH, "onLoad", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, DETACH, "onUnload", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, WAKE, "onWake", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
        } else {
            return null;
        }
        var decl = cls.getAnnotation(com.gaodynasty.gdynworld.api.script.Script.class);
        boolean defaultOn = decl != null && decl.defaultOn(), multi = decl != null && decl.multi();
        Class<?> owner = switch (kind) {
            case NPC -> GdynNpc.class;
            case BUILDING -> BuildingInstance.class;
            case DIMENSION -> ServerLevel.class;
            case RULE -> net.minecraft.server.MinecraftServer.class;
            case CHUNK -> com.gaodynasty.gdynworld.api.script.ChunkArea.class;
            case PLAYER -> net.minecraft.server.level.ServerPlayer.class;
        };
        List<EffectDef> effects = new ArrayList<>();
        for (Method m : cls.getDeclaredMethods()) {
            Effect effect = m.getAnnotation(Effect.class);
            if (effect == null) {
                continue;
            }
            if (effect.auto()) {
                throw new IllegalArgumentException("@Effect(auto = true) requires a Skill class: " + m.getName());
            }
            // 技能只认一个 SkillTarget：执行者（target.actor）、参与者、被选参数都在里面。交互（建筑或 NPC 提供、选中的 NPC 执行）也一样
            if (effect.interact() && kind != Kind.BUILDING && kind != Kind.NPC) {
                throw new IllegalArgumentException("@Effect(interact = true) " + m.getName() + " must be in a BuildingScript or NpcScript");
            }
            if (m.getParameterCount() != 1 || m.getParameterTypes()[0] != com.gaodynasty.gdynworld.api.script.SkillTarget.class) {
                throw new IllegalArgumentException("@Effect method " + m.getName() + " must take (SkillTarget); the actor is target.actor(...)");
            }
            if (m.getReturnType() != void.class && !com.gaodynasty.gdynworld.internal.npc.task.NpcTask.class.isAssignableFrom(m.getReturnType())) {
                throw new IllegalArgumentException("@Effect method " + m.getName() + " must return void or NpcTask");
            }
            m.setAccessible(true);
            Method when = null;
            if (!effect.when().isEmpty()) {
                when = cls.getDeclaredMethod(effect.when(), owner);   // 根节点的条件：按技能所在的对象（交互是提供者）
                if (when.getReturnType() != com.gaodynasty.gdynworld.api.script.Usable.class) {
                    throw new IllegalArgumentException("when-method " + effect.when() + " must return Usable");
                }
                when.setAccessible(true);
            }
            effects.add(new EffectDef(m.getName(), effect, m, when, null, false));
        }
        for (Class<?> inner : cls.getDeclaredClasses()) {
            Effect effect = inner.getAnnotation(Effect.class);
            if (effect == null) {
                continue;
            }
            if (effect.interact() && kind != Kind.BUILDING && kind != Kind.NPC) {
                throw new IllegalArgumentException("@Effect(interact = true) class " + inner.getSimpleName() + " must be in a BuildingScript or NpcScript");
            }
            if (!Skill.class.isAssignableFrom(inner) || Modifier.isAbstract(inner.getModifiers())) {
                throw new IllegalArgumentException("@Effect class " + inner.getSimpleName() + " must extend Skill");
            }
            boolean needsOuter = !Modifier.isStatic(inner.getModifiers());
            Constructor<?> ctor = needsOuter ? inner.getDeclaredConstructor(cls) : inner.getDeclaredConstructor();
            ctor.setAccessible(true);
            effects.add(new EffectDef(inner.getSimpleName(), effect, null, null, ctor, needsOuter));
        }
        effects.sort(java.util.Comparator.comparing(EffectDef::id));
        List<UpdateDef> updates = new ArrayList<>();
        for (Method m : cls.getDeclaredMethods()) {
            var up = m.getAnnotation(com.gaodynasty.gdynworld.api.script.Update.class);
            if (up == null) {
                continue;
            }
            UpdateDef.Elem elem;
            Class<?> single;
            if (kind == Kind.BUILDING) {
                elem = UpdateDef.Elem.BUILDING;
                single = BuildingInstance.class;
            } else if (kind == Kind.CHUNK) {
                elem = UpdateDef.Elem.CHUNK;
                single = com.gaodynasty.gdynworld.api.script.ChunkArea.class;
            } else if (kind == Kind.PLAYER) {
                elem = UpdateDef.Elem.PLAYER;
                single = net.minecraft.server.level.ServerPlayer.class;
            } else if ((kind == Kind.RULE || kind == Kind.DIMENSION) && (m.getParameterCount() == 1 || m.getParameterCount() == 2 && m.getParameterTypes()[1] == int.class)
                    && (m.getParameterTypes()[0] == net.minecraft.server.MinecraftServer.class || m.getParameterTypes()[0] == ServerLevel.class)) {
                elem = UpdateDef.Elem.GLOBAL;
                single = m.getParameterTypes()[0];
            } else {
                elem = switch (up.state()) {
                    case ENTITY -> UpdateDef.Elem.ENTITY;
                    case DATA -> UpdateDef.Elem.DATA_ONLY;
                    case BOTH -> UpdateDef.Elem.DATA_OR_ENTITY;
                };
                single = elem == UpdateDef.Elem.ENTITY ? GdynNpc.class : com.gaodynasty.gdynworld.api.script.NpcData.class;
            }
            Class<?> want = up.region() > 0 ? List.class : single;
            boolean withDelta = m.getParameterCount() == 2 && m.getParameterTypes()[1] == int.class;
            if ((m.getParameterCount() != 1 && !withDelta) || m.getParameterTypes()[0] != want) {
                throw new IllegalArgumentException("@Update method " + m.getName() + " must take ("
                        + (up.region() > 0 ? "List<" + single.getSimpleName() + ">" : single.getSimpleName()) + "[, int deltaTime])");
            }
            if (up.interval() <= 0) {
                throw new IllegalArgumentException("@Update method " + m.getName() + ": interval must be > 0");
            }
            m.setAccessible(true);
            Method when = null;
            if (!up.when().isEmpty()) {
                when = cls.getDeclaredMethod(up.when(), single);
                if (when.getReturnType() != boolean.class) {
                    throw new IllegalArgumentException("when-method " + up.when() + " must return boolean");
                }
                when.setAccessible(true);
            }
            updates.add(new UpdateDef(cls.getSimpleName() + "." + m.getName(), up, m, when, elem));
        }
        return new ScriptType(cls.getSimpleName(), id, origin, defaultOn, multi, kind, (Class<? extends ScriptBase>) cls, hooks, effects,
                List.copyOf(updates), ScriptParams.parse(cls, owner));
    }

    private static int bit(Class<?> cls, Class<?> base, int bit, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params).getDeclaringClass() != base ? bit : 0;
        } catch (NoSuchMethodException e) {
            return 0;
        }
    }
}
