package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.api.script.ScriptDef;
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
import java.util.Map;
import java.util.Set;

/**
 * 保存已加载脚本类的类型、重写的回调和技能。每次加载或重载解析一次，每次挂载创建独立实例。
 */
final class ScriptType {
    /** 宿主种类，也是优先级的第一层：规则 > 维度 > 建筑 / NPC。 */
    enum Kind {
        NPC, BUILDING, DIMENSION, RULE, CHUNK, PLAYER, MOB, LIVING, BODY, BLOCK, ITEM, CONTENT;

        boolean content() { return this == BLOCK || this == ITEM || this == CONTENT; }

        /** 能挂原版回调。 */
        boolean hooks() {
            return !content() && this != BUILDING && this != CHUNK && this != BODY;
        }

        /** 实体脚本（照原版继承分层的四种）。 */
        boolean entity() {
            return this == NPC || this == PLAYER || this == MOB || this == LIVING;
        }

        /** 这种宿主（实体的层）能挂这种脚本吗：NPC 收 NPC / MOB / LIVING，玩家收 PLAYER / LIVING，原版 Mob 收 MOB / LIVING，其余活体收 LIVING。 */
        boolean accepts(Kind script) {
            if (script.content()) return false;
            return this == script || switch (this) {
                case NPC -> script == MOB || script == LIVING;
                case PLAYER, MOB -> script == LIVING;
                default -> false;
            };
        }

        /** 默认启用的这种脚本自动挂到这种宿主上吗：只对 NPC（NPC / MOB / LIVING 层的默认脚本）和玩家（玩家脚本）。 */
        boolean defaults(Kind script) {
            if (script.content()) return false;
            return this == NPC ? accepts(script) : this == script && this != MOB && this != LIVING;
        }
    }

    /** 回调位标记。 */
    static final int ATTACH = 1, DETACH = 1 << 1, TICK = 1 << 2, HURT = 1 << 3, DEATH = 1 << 4, KILL = 1 << 5,
            WORKING = 1 << 6, BROKEN = 1 << 7, RESIDENT_ENTER = 1 << 8, RESIDENT_LEAVE = 1 << 9, PICKUP = 1 << 10, WAKE = 1 << 11,
            THREAT = 1 << 12, RECIPES = 1 << 13, TAGS = 1 << 14, LOOT = 1 << 15, DEAL = 1 << 16, DAMAGED = 1 << 17, BODY_MODEL = 1 << 18;
    /** 有没有哪个脚本写了 {@code onThreat}（没有时预告不去找人通知）。 */
    static volatile boolean anyThreat;

    /** 一个技能定义，可以是脚本方法或 {@link Skill} 内部类。 */
    /** {@code written}：注解里真的写了的项（类文件里只存写了的，没写的是读取时补的默认值；写成和默认值一样的也算写了）。 */
    /** 一个技能：内部类（{@code skillConstructor} 建一份）或字段（{@code field}：就用字段里那份，ID 是字段名）。 */
    record EffectDef(String id, Effect effect, java.util.Set<String> written, @Nullable Constructor<?> skillConstructor, boolean needsOuter,
                     java.lang.reflect.Field @Nullable [] path, @Nullable ScriptInherit.PartRef field) {}

    /** 技能类没写 {@code @Effect} 时的默认声明。 */
    @Effect
    private static final class NoEffect {}

    private static final Effect DEFAULT_EFFECT = NoEffect.class.getAnnotation(Effect.class);

    /** 从类文件读这个类上 {@code @Effect} 写了哪几项。读不到字节码（不该发生）时按「和默认值不同算写了」。 */
    static java.util.Set<String> writtenMembers(Class<?> c, Effect e) {
        byte[] bytes = null;
        if (c.getClassLoader() instanceof ScriptClassLoader l) {
            bytes = l.bytes(c.getName());
        }
        if (bytes == null) {
            try (var in = c.getClassLoader() == null ? null : c.getClassLoader().getResourceAsStream(c.getName().replace('.', '/') + ".class")) {
                bytes = in != null ? in.readAllBytes() : null;
            } catch (java.io.IOException ignored) {
            }
        }
        java.util.Set<String> out = new java.util.HashSet<>();
        if (bytes == null) {
            for (java.lang.reflect.Method m : Effect.class.getDeclaredMethods()) {
                try {
                    if (!java.util.Objects.deepEquals(m.invoke(e), m.getDefaultValue())) {
                        out.add(m.getName());
                    }
                } catch (ReflectiveOperationException ignored) {
                }
            }
            return out;
        }
        String desc = org.objectweb.asm.Type.getDescriptor(Effect.class);
        new org.objectweb.asm.ClassReader(bytes).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
            @Override
            public org.objectweb.asm.AnnotationVisitor visitAnnotation(String d, boolean visible) {
                if (!desc.equals(d)) {
                    return null;
                }
                return new org.objectweb.asm.AnnotationVisitor(org.objectweb.asm.Opcodes.ASM9) {
                    @Override
                    public void visit(String name, Object value) {
                        out.add(name);
                    }

                    @Override
                    public void visitEnum(String name, String descriptor, String value) {
                        out.add(name);
                    }

                    @Override
                    public org.objectweb.asm.AnnotationVisitor visitArray(String name) {
                        out.add(name);
                        return null;
                    }

                    @Override
                    public org.objectweb.asm.AnnotationVisitor visitAnnotation(String name, String descriptor) {
                        out.add(name);
                        return null;
                    }
                };
            }
        }, org.objectweb.asm.ClassReader.SKIP_CODE | org.objectweb.asm.ClassReader.SKIP_DEBUG | org.objectweb.asm.ClassReader.SKIP_FRAMES);
        return java.util.Set.copyOf(out);
    }

    final String name;
    /** 稳定脚本 ID（来源:路径）。 */
    final String id;
    /** 来源：core / 模组 ID / server。 */
    final String origin;
    /** @Script：默认启用、允许多开。 */
    final boolean defaultOn, multi;
    /** @Script 的类型标签、抵消的标签。 */
    Set<String> tags = Set.of(), cancels = Set.of();
    /** 脚本基类的简单名（最近的在前）：技能的语言键子类没写时用基类的。 */
    List<String> ancestors = List.of();
    /** 组件（{@link com.gaodynasty.gdynworld.api.script.ScriptPart} 字段，展开过的）和它们带的特征。 */
    List<ScriptInherit.PartRef> parts = List.of();
    Set<String> partIds = Set.of();
    /** 字段技能的语言键：{@code effect.脚本.字段} 没写时用技能类的（{@code effect.技能类}，再往基类找）。 */
    Map<String, List<String>> skillLang = Map.of();
    /** 写了 {@code processes} 的组件（调度收集供需时只问它们）。 */
    List<ScriptInherit.PartRef> processParts = List.of();
    /** 效果脚本（{@code EffectScript}）的颜色和图标，加载时读一次。 */
    int color;
    String icon = "";
    final Kind kind;
    final Class<? extends ScriptBase> type;
    private final Constructor<? extends ScriptBase> constructor;
    @Nullable final ScriptDef.Definition definition;
    final String sourceId;
    Class<?> effectTarget;
    final int hooks;
    final List<EffectDef> effects;

    /** 一个 {@link com.gaodynasty.gdynworld.api.script.Update} 方法。{@code elem} 是方法拿到的东西的种类。 */
    record UpdateDef(String id, com.gaodynasty.gdynworld.api.script.Update annotation, Method method, Elem elem, int interval,
                     java.lang.reflect.Field @Nullable [] path, ScriptInvoker invoker) {
        UpdateDef(String id, com.gaodynasty.gdynworld.api.script.Update annotation, Method method,
                  Elem elem, int interval, java.lang.reflect.Field[] path) {
            this(id, annotation, method, elem, interval, path, ScriptInvoker.update(method));
        }
        /** GLOBAL：规则 / 维度脚本，参数是服务器 / 维度。 */
        enum Elem { ENTITY, DATA_ONLY, DATA_OR_ENTITY, BUILDING, GLOBAL, CHUNK, SELF }
    }

    final List<UpdateDef> updates;
    /** 挂原版回调的钩子（NPC、规则、维度脚本）。 */
    final List<Hooks.Def> hookDefs;
    /** 改写别的脚本的方法（@Before 等带 #，和 @Remove）。 */
    final List<Hooks.Def> patchDefs;
    /** 可调参数和按钮（{@code @Param} / {@code @Button}）。 */
    final List<ScriptParams.Def> params;

    private ScriptType(String name, String id, String origin, boolean defaultOn, boolean multi, Kind kind, Class<? extends ScriptBase> type, int hooks, List<EffectDef> effects,
                       List<UpdateDef> updates, List<ScriptParams.Def> params, List<ScriptInherit.PartRef> parts) throws NoSuchMethodException {
        constructor = type.getDeclaredConstructor();
        this.definition = null;
        this.sourceId = id;
        this.updates = updates;
        boolean content = kind.content();
        List<Hooks.Def> patches = new ArrayList<>(), hookList = new ArrayList<>();
        if (!content) {
            patches.addAll(Hooks.parsePatches(type));
            for (ScriptInherit.PartRef part : parts) Hooks.parsePatches(part.type()).forEach(d -> patches.add(d.in(part)));
            if (kind.hooks()) {
                hookList.addAll(Hooks.parse(type, kind));
                for (ScriptInherit.PartRef part : parts) Hooks.parse(part.type(), kind).forEach(d -> hookList.add(d.in(part)));
            }
        }
        checkReplaces(type, patches);
        checkReplaces(type, hookList);
        this.patchDefs = List.copyOf(patches);
        this.hookDefs = List.copyOf(hookList);
        this.parts = List.copyOf(parts);
        this.processParts = parts.stream().filter(p -> declaresProcesses(p.type())).toList();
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

    ScriptType(ScriptDef.Definition def, String origin, String sourceId) throws NoSuchMethodException {
        this.sourceId = sourceId;
        constructor = null;
        definition = def;
        name = id = def.id();
        this.origin = origin;
        kind = Kind.valueOf(def.layer().name());
        boolean rule = kind == Kind.RULE;
        type = rule ? DefinedScripts.RuleInstance.class : DefinedScripts.EntityInstance.class;
        defaultOn = def.defaultOn();
        multi = def.multi();
        tags = def.tags();
        cancels = def.cancels();
        hooks = (def.attach() == null ? 0 : ATTACH) | (def.detach() == null ? 0 : DETACH)
                | (def.deal() == null ? 0 : DEAL) | (def.damaged() == null ? 0 : DAMAGED);
        effects = List.of();
        patchDefs = List.of();
        hookDefs = def.hooks().stream().map(h -> Hooks.defined(h, kind)).toList();
        params = ScriptParams.defined(id, def.params());
        if (def.update() == null) {
            updates = List.of();
        } else {
            Method m = type.getDeclaredMethod("update", rule ? net.minecraft.server.MinecraftServer.class : LivingEntity.class);
            updates = List.of(new UpdateDef(id + ".update", m.getAnnotation(com.gaodynasty.gdynworld.api.script.Update.class),
                    m, rule ? UpdateDef.Elem.GLOBAL : UpdateDef.Elem.SELF, def.interval(), null));
        }
    }

    /** 脚本自己的参数和按钮，加上每个组件的（名字前面带组件名）。 */
    private static List<ScriptParams.Def> paramsOf(Class<?> cls, List<ScriptInherit.PartRef> parts, Class<?> owner) throws ReflectiveOperationException {
        List<ScriptParams.Def> out = new ArrayList<>(ScriptParams.parse(cls, owner));
        for (ScriptInherit.PartRef part : parts) {
            for (ScriptParams.Def d : ScriptParams.parse(part.type(), owner)) out.add(d.in(part));
        }
        return List.copyOf(out);
    }

    ScriptBase instantiate() throws ReflectiveOperationException {
        if (definition == null) {
            ScriptBase script = constructor.newInstance();
            if (kind.content() || !parts.isEmpty()) ScriptInherit.attachParts(type, script);
            return script;
        }
        return kind == Kind.RULE ? new DefinedScripts.RuleInstance(definition) : new DefinedScripts.EntityInstance(definition);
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
        Kind kind = kindOf(cls);
        if (kind == null) return null;
        Class<?> effectTarget = effectTarget(cls);
        int hooks = 0;
        if (kind.entity()) {
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, BODY_MODEL, "models");
            if (kind == Kind.PLAYER) hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.PlayerScript.class, BODY_MODEL, "bodyModel");
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, ATTACH, "onAttach", net.minecraft.world.entity.LivingEntity.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, DETACH, "onDetach", net.minecraft.world.entity.LivingEntity.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, THREAT, "onThreat", net.minecraft.world.entity.LivingEntity.class,
                    com.gaodynasty.gdynworld.api.script.Intent.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, DEAL, "onDeal", net.minecraft.world.entity.LivingEntity.class,
                    com.gaodynasty.gdynworld.api.script.Hit.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.LivingScript.class, DAMAGED, "onDamaged", net.minecraft.world.entity.LivingEntity.class,
                    com.gaodynasty.gdynworld.api.script.Hit.class);
            if ((hooks & THREAT) != 0) {
                anyThreat = true;
            }
        } else if (kind == Kind.BUILDING) {
            hooks |= bit(cls, BuildingScript.class, ATTACH, "onAttach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, DETACH, "onDetach", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, TICK, "onTick", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, WORKING, "onWorking", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, BROKEN, "onBroken", ServerLevel.class, BuildingInstance.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_ENTER, "onResidentEnter", ServerLevel.class, BuildingInstance.class, CompoundTag.class);
            hooks |= bit(cls, BuildingScript.class, RESIDENT_LEAVE, "onResidentLeave", ServerLevel.class, BuildingInstance.class, Entity.class);
        } else if (kind == Kind.RULE) {
            // 规则 / 维度脚本的 onAttach / onDetach 也要登记，不然引擎不会调用（core:BasicCombat 靠它登记寻敌反应）
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, ATTACH, "onAttach", net.minecraft.server.MinecraftServer.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, DETACH, "onDetach", net.minecraft.server.MinecraftServer.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, RECIPES, "recipes", com.gaodynasty.gdynworld.api.script.RecipeEdits.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, TAGS, "tags", com.gaodynasty.gdynworld.api.script.TagEdits.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.RuleScript.class, LOOT, "loot", com.gaodynasty.gdynworld.api.script.LootEdit.class);
        } else if (kind == Kind.DIMENSION) {
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.DimensionScript.class, ATTACH, "onAttach", ServerLevel.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.DimensionScript.class, DETACH, "onDetach", ServerLevel.class);
        } else if (kind == Kind.CHUNK) {
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, ATTACH, "onLoad", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, DETACH, "onUnload", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
            hooks |= bit(cls, com.gaodynasty.gdynworld.api.script.ChunkScript.class, WAKE, "onWake", com.gaodynasty.gdynworld.api.script.ChunkArea.class);
        } else if (kind == Kind.BODY) {
            hooks |= ATTACH | DETACH;
        }
        if (kind.content()) {
            return new ScriptType(cls.getSimpleName(), id, origin, false, false, kind,
                    cls.asSubclass(ScriptBase.class), 0, List.of(), List.of(), List.of(), List.of());
        }
        // @Script：最近一层写了的决定默认启用和多开；标签、抵消整条链合起来
        com.gaodynasty.gdynworld.api.script.Script decl = null;
        Set<String> tags = new java.util.LinkedHashSet<>(), cancels = new java.util.LinkedHashSet<>();
        for (Class<?> c : ScriptInherit.chain(cls)) {
            var d = c.getAnnotation(com.gaodynasty.gdynworld.api.script.Script.class);
            if (d == null) continue;
            if (decl == null) decl = d;
            tags.addAll(List.of(d.tags()));
            cancels.addAll(List.of(d.cancels()));
        }
        boolean defaultOn = decl != null && decl.defaultOn() && kind != Kind.BODY, multi = decl != null && decl.multi();
        Class<?> owner = owner(kind);
        List<EffectDef> effects = new ArrayList<>();
        for (Method m : ScriptInherit.methods(cls, mm -> mm.isAnnotationPresent(Effect.class))) throw effectMethod(m);
        // 脚本自己和它的每个组件：技能、@Update 都按同样的规则读，回调发给各自的对象
        List<ScriptInherit.PartRef> parts = ScriptInherit.parts(cls);
        List<ScriptInherit.PartRef> sources = new ArrayList<>();
        sources.add(new ScriptInherit.PartRef(new java.lang.reflect.Field[0], "", cls));
        sources.addAll(parts);
        if (!parts.isEmpty()) hooks |= ATTACH | DETACH;   // 组件的 onAttach / onDetach
        Set<String> skillIds = new java.util.HashSet<>();
        for (ScriptInherit.PartRef src : sources)
        for (Class<?> inner : ScriptInherit.innerClasses(src.type())) {
            Effect effect = inner.getAnnotation(Effect.class);
            if (effect == null) {
                continue;
            }
            boolean needsOuter = !Modifier.isStatic(inner.getModifiers());
            Constructor<?> ctor = skillConstructor(inner, effect, kind);
            ctor.setAccessible(true);
            if (skillIds.add(inner.getSimpleName())) {   // 脚本自己的同名技能优先，其次先写的组件
                effects.add(new EffectDef(inner.getSimpleName(), effect, writtenMembers(inner, effect), ctor, needsOuter, src.path(), null));
            }
        }
        // 字段技能：技能也是组件，字段名就是技能 ID
        Map<String, List<String>> skillLang = new java.util.HashMap<>();
        for (ScriptInherit.PartRef part : parts) {
            if (!Skill.class.isAssignableFrom(part.type())) continue;
            Class<?> declared = ScriptInherit.annotated(part.type(), Effect.class);   // 匿名子类、没写注解的子类用基类的 @Effect
            Effect effect = declared != null ? declared.getAnnotation(Effect.class) : null;
            checkInteract(effect, kind, "skill " + part.name());
            if (!skillIds.add(part.name())) {
                throw new IllegalArgumentException("skill id " + part.name() + " is used twice (an inner skill class has the same name)");
            }
            effects.add(new EffectDef(part.name(), effect != null ? effect : DEFAULT_EFFECT,
                    effect != null ? writtenMembers(declared, effect) : Set.of(), null, false, part.path(), part));
            List<String> from = new ArrayList<>();
            for (Class<?> c : ScriptInherit.chain(part.type())) if (!c.isAnonymousClass()) from.add("effect." + c.getSimpleName());
            skillLang.put("effect." + cls.getSimpleName() + "." + part.name(), List.copyOf(from));
        }
        effects.sort(java.util.Comparator.comparing(EffectDef::id));
        List<UpdateDef> updates = new ArrayList<>();
        for (ScriptInherit.PartRef src : sources)
        for (Method m : ScriptInherit.methods(src.type(), mm -> mm.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Update.class))) {
            var up = m.getAnnotation(com.gaodynasty.gdynworld.api.script.Update.class);
            if (up == null) {
                continue;
            }
            UpdateDef.Elem elem = updateElem(m, up, kind, owner);
            m.setAccessible(true);
            updates.add(new UpdateDef(cls.getSimpleName() + "." + (src.name().isEmpty() ? "" : src.name() + ".") + m.getName(), up, m, elem,
                    up.interval(), src.path()));
        }
        ScriptType t = new ScriptType(cls.getSimpleName(), id, origin, defaultOn, multi, kind, (Class<? extends ScriptBase>) cls, hooks, effects,
                List.copyOf(updates), paramsOf(cls, parts, owner), parts);
        t.tags = Set.copyOf(tags);
        t.cancels = Set.copyOf(cancels);
        List<String> lookups = new ArrayList<>(ScriptInherit.ancestors(cls));   // 技能语言键：基类、组件类写的子类没写时用
        Set<String> partIds = new java.util.LinkedHashSet<>();
        for (ScriptInherit.PartRef part : parts) {
            for (Class<?> c : ScriptInherit.chain(part.type())) {
                if (!lookups.contains(c.getSimpleName())) lookups.add(c.getSimpleName());
            }
            ScriptInherit.partIds(part.type(), partIds);
        }
        t.ancestors = List.copyOf(lookups);
        t.partIds = Set.copyOf(partIds);
        t.skillLang = Map.copyOf(skillLang);
        t.effectTarget = effectTarget;
        if (effectTarget != null) {
            try {
                var proto = (com.gaodynasty.gdynworld.api.script.EffectScript<?>) cls.getDeclaredConstructor().newInstance();
                t.color = proto.color();
                t.icon = proto.icon() == null ? "" : proto.icon();
            } catch (ReflectiveOperationException | RuntimeException ex) {
                throw new IllegalArgumentException("EffectScript " + cls.getSimpleName() + ": color()/icon() failed: " + ex);
            }
        }
        return t;
    }

    // ---- 只看类就能查的，加载（of）和只检查（inspect）共用 ----

    /** 能挂的脚本（或物品、方块这类内容）是哪一种；抽象类、内部类、别的类返回 null。 */
    @Nullable
    static Kind kindOf(Class<?> cls) {
        if (Modifier.isAbstract(cls.getModifiers()) || cls.getEnclosingClass() != null) return null;
        if (com.gaodynasty.gdynworld.api.script.LivingScript.class.isAssignableFrom(cls)) {
            Class<?> target = effectTarget(cls);
            return NpcScript.class.isAssignableFrom(cls) || (target != null && GdynNpc.class.isAssignableFrom(target)) ? Kind.NPC
                    : com.gaodynasty.gdynworld.api.script.PlayerScript.class.isAssignableFrom(cls) ? Kind.PLAYER
                    : com.gaodynasty.gdynworld.api.script.MobScript.class.isAssignableFrom(cls) ? Kind.MOB : Kind.LIVING;
        }
        return BuildingScript.class.isAssignableFrom(cls) ? Kind.BUILDING
                : com.gaodynasty.gdynworld.api.script.RuleScript.class.isAssignableFrom(cls) ? Kind.RULE
                : com.gaodynasty.gdynworld.api.script.DimensionScript.class.isAssignableFrom(cls) ? Kind.DIMENSION
                : com.gaodynasty.gdynworld.api.script.ChunkScript.class.isAssignableFrom(cls) ? Kind.CHUNK
                : com.gaodynasty.gdynworld.api.physics.BodyScript.class.isAssignableFrom(cls) ? Kind.BODY
                : com.gaodynasty.gdynworld.api.script.BlockScript.class.isAssignableFrom(cls) ? Kind.BLOCK
                : com.gaodynasty.gdynworld.api.script.ItemScript.class.isAssignableFrom(cls) ? Kind.ITEM
                : com.gaodynasty.gdynworld.internal.slot.content.StandaloneContent.supports(cls) ? Kind.CONTENT : null;
    }

    @Nullable
    private static Class<?> effectTarget(Class<?> cls) {
        return com.gaodynasty.gdynworld.api.script.EffectScript.class.isAssignableFrom(cls)
                ? com.google.common.reflect.TypeToken.of(cls)
                    .resolveType(com.gaodynasty.gdynworld.api.script.EffectScript.class.getTypeParameters()[0]).getRawType()
                : null;
    }

    private static Class<?> owner(Kind kind) {
        return switch (kind) {
            case NPC -> GdynNpc.class;
            case BUILDING -> BuildingInstance.class;
            case DIMENSION -> ServerLevel.class;
            case RULE -> net.minecraft.server.MinecraftServer.class;
            case CHUNK -> com.gaodynasty.gdynworld.api.script.ChunkArea.class;
            case BODY -> com.gaodynasty.gdynworld.api.physics.RigidBody.class;
            case PLAYER -> net.minecraft.server.level.ServerPlayer.class;
            case MOB -> net.minecraft.world.entity.Mob.class;
            case LIVING -> net.minecraft.world.entity.LivingEntity.class;
            case BLOCK, ITEM, CONTENT -> throw new AssertionError(kind);
        };
    }

    private static IllegalArgumentException effectMethod(Method m) {
        return new IllegalArgumentException("@Effect on method " + m.getName() + ": skills are classes now (an inner class extending Skill)");
    }

    private static void checkInteract(@Nullable Effect effect, Kind kind, String what) {
        if (effect != null && effect.interact() && kind != Kind.BUILDING && kind != Kind.NPC) {
            throw new IllegalArgumentException("@Effect(interact = true) " + what + " must be in a BuildingScript or NpcScript");
        }
    }

    private static Constructor<?> skillConstructor(Class<?> inner, Effect effect, Kind kind) throws NoSuchMethodException {
        checkInteract(effect, kind, "class " + inner.getSimpleName());
        if (!Skill.class.isAssignableFrom(inner) || Modifier.isAbstract(inner.getModifiers())) {
            throw new IllegalArgumentException("@Effect class " + inner.getSimpleName() + " must extend Skill");
        }
        return Modifier.isStatic(inner.getModifiers()) ? inner.getDeclaredConstructor() : inner.getDeclaredConstructor(inner.getEnclosingClass());
    }

    /** {@code @Update} 方法拿到的东西的种类；签名、间隔不对就报错。 */
    private static UpdateDef.Elem updateElem(Method m, com.gaodynasty.gdynworld.api.script.Update up, Kind kind, Class<?> owner) {
        UpdateDef.Elem elem;
        Class<?> single;
        if (kind == Kind.BUILDING) {
            elem = UpdateDef.Elem.BUILDING;
            single = BuildingInstance.class;
        } else if (kind == Kind.CHUNK) {
            elem = UpdateDef.Elem.CHUNK;
            single = com.gaodynasty.gdynworld.api.script.ChunkArea.class;
        } else if (kind == Kind.PLAYER || kind == Kind.MOB || kind == Kind.LIVING || kind == Kind.BODY) {
            elem = UpdateDef.Elem.SELF;   // 参数就是实体本身
            single = owner;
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
        return elem;
    }

    /** 查出来的一处：写错的成员（方法、字段、内部类，或脚本类本身）、它所在的组件（没有是 null）、说明。 */
    record Fault(java.lang.reflect.AnnotatedElement where, @Nullable ScriptInherit.PartRef part, String message) {}

    private interface Step {
        void run() throws ReflectiveOperationException;
    }

    /**
     * 只检查：不建对象、不初始化类、不登记任何东西。要建了对象才知道的（参数 ID 重复、字段里实际放的组件类型、
     * 静态句柄登记的物品和方块）查不出来。
     */
    static List<Fault> inspect(Class<?> cls) {
        List<Fault> out = new ArrayList<>();
        Kind kind = kindOf(cls);
        if (kind == null) return out;
        attempt(out, cls, null, cls::getDeclaredConstructor);
        if (kind.content()) return out;
        Class<?> owner = owner(kind);
        for (Method m : ScriptInherit.methods(cls, mm -> mm.isAnnotationPresent(Effect.class))) out.add(new Fault(m, null, effectMethod(m).getMessage()));
        List<ScriptInherit.PartRef> sources = new ArrayList<>();
        sources.add(null);
        attempt(out, cls, null, () -> sources.addAll(ScriptInherit.declaredParts(cls)));
        List<Hooks.Def> hooks = new ArrayList<>(), patches = new ArrayList<>();
        for (ScriptInherit.PartRef part : sources) {
            Class<?> type = part == null ? cls : part.type();
            java.lang.reflect.Field @Nullable [] path = part == null ? null : part.path();
            for (Class<?> inner : ScriptInherit.innerClasses(type)) {
                Effect effect = inner.getAnnotation(Effect.class);
                if (effect != null) attempt(out, inner, part, () -> skillConstructor(inner, effect, kind));
            }
            if (part != null && Skill.class.isAssignableFrom(type)) attempt(out, path[path.length - 1], null, () -> {
                Class<?> declared = ScriptInherit.annotated(type, Effect.class);
                checkInteract(declared == null ? null : declared.getAnnotation(Effect.class), kind, "skill " + part.name());
            });
            for (java.lang.reflect.Field f : ScriptInherit.fieldsBaseFirst(type)) attempt(out, f, part, () -> ScriptParams.isHandle(f));
            for (Method m : ScriptInherit.methods(type, mm -> mm.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Button.class))) {
                attempt(out, m, part, () -> ScriptParams.checkButton(m, owner));
            }
            for (Method m : ScriptInherit.methods(type, mm -> mm.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Update.class))) {
                attempt(out, m, part, () -> updateElem(m, m.getAnnotation(com.gaodynasty.gdynworld.api.script.Update.class), kind, owner));
            }
            for (Method m : ScriptInherit.methods(type, Hooks::annotated)) attempt(out, m, part, () -> {
                Hooks.Def patch = Hooks.parsePatch(m), hook = kind.hooks() ? Hooks.parse(m, kind) : null;
                if (patch != null) patches.add(new Hooks.Def(patch.op(), null, patch.key(), m, patch.priority(), null, path));
                else if (hook != null) hooks.add(new Hooks.Def(hook.op(), hook.target(), "", m, hook.priority(), null, path));
                else throw new IllegalArgumentException("this hook on " + m.getName() + " does nothing: " + (kind.hooks() ? "" : kind + " scripts have no vanilla callbacks; ")
                            + "the target must be " + (kind.hooks() ? "a callback name, " : "") + "\"script ID#method\" or \"tree:ID\"");
            });
        }
        attempt(out, cls, null, () -> checkReplaces(cls, patches));
        attempt(out, cls, null, () -> checkReplaces(cls, hooks));
        return out;
    }

    /** 客户端脚本类：没有无参构造、参数句柄写错的。 */
    static List<Fault> inspectClient(Class<?> cls) {
        List<Fault> out = new ArrayList<>();
        attempt(out, cls, null, cls::getDeclaredConstructor);
        List<ScriptInherit.PartRef> sources = new ArrayList<>();
        sources.add(null);
        attempt(out, cls, null, () -> sources.addAll(ScriptInherit.declaredParts(cls)));
        for (ScriptInherit.PartRef part : sources) {
            for (java.lang.reflect.Field f : ScriptInherit.fieldsBaseFirst(part == null ? cls : part.type())) attempt(out, f, part, () -> ScriptParams.isHandle(f));
        }
        return out;
    }

    private static void attempt(List<Fault> out, java.lang.reflect.AnnotatedElement where, @Nullable ScriptInherit.PartRef part, Step step) {
        try {
            step.run();
        } catch (NoSuchMethodException e) {
            out.add(new Fault(where, part, "no constructor without parameters: " + e.getMessage().replaceAll("\\.?<init>.*", "")));
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            out.add(new Fault(where, part, e.getMessage()));
        }
    }

    private static int bit(Class<?> cls, Class<?> base, int bit, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params).getDeclaringClass() != base ? bit : 0;
        } catch (NoSuchMethodException e) {
            return 0;
        }
    }

    /**
     * 同一个脚本里同一点、同一优先级的两个 {@code @Replace}：只有一个是另一个的外层（脚本自己、外层组件）时外层生效，
     * 否则谁生效说不清（两个并列的组件、同一个类里两个方法），报错。
     */
    private static void checkReplaces(Class<?> type, List<Hooks.Def> defs) {
        Map<String, Hooks.Def> seen = new java.util.HashMap<>();
        for (Hooks.Def d : defs) {
            if (d.op() != Hooks.Op.REPLACE) continue;
            String at = (d.target() != null ? "hook " + d.target().id() : "point " + d.key()) + "@" + d.priority();
            Hooks.Def first = seen.putIfAbsent(at, d);
            if (first == null) continue;
            String outer = pathName(first.path()), inner = pathName(d.path());
            if (!outer.equals(inner) && (outer.isEmpty() || inner.startsWith(outer + "."))) continue;
            throw new IllegalArgumentException("two @Replace on the same " + (d.target() != null ? "hook " + d.target().name() : "point " + d.key())
                    + " with priority " + d.priority() + " in " + type.getSimpleName() + " (" + describe(first) + ", " + describe(d)
                    + "): give one a higher priority, or replace it on the script itself");
        }
    }

    private static String pathName(java.lang.reflect.Field @Nullable [] path) {
        if (path == null || path.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (java.lang.reflect.Field f : path) {
            if (sb.length() > 0) sb.append('.');
            sb.append(f.getName());
        }
        return sb.toString();
    }

    private static String describe(Hooks.Def d) {
        String where = pathName(d.path());
        String method = d.method() != null ? d.method().getName() : "?";
        return where.isEmpty() ? method : where + "." + method;
    }

    private static boolean declaresProcesses(Class<?> part) {
        return Components.declaresProcesses(part);
    }
}
