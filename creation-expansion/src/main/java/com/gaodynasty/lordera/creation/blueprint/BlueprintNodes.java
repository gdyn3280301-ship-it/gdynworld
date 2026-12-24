package com.gaodynasty.lordera.creation.blueprint;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * UE 风格双引脚蓝图节点注册表（白色执行流 {@link PinType#EXEC} + 彩色类型化数据流）。
 * <p>
 * 每个节点自带声明式代码发射器（{@link EventEmitter} / {@link ExecEmitter} / {@link ValueEmitter}），
 * 与 {@link BlueprintCodegen} 彻底解耦：外部脚本或库包可直接调用 {@link #register(Def)} 扩展新节点，
 * 无需修改编辑器或编译器源码。
 */
public final class BlueprintNodes {
    public enum PinType {
        EXEC(0xFFF2F2F2),
        NUMBER(0xFF4CD964),
        BOOL(0xFFFF453A),
        STRING(0xFFFF66CC),
        ENTITY(0xFF4DA6FF),
        VEC3(0xFFFFD60A);

        public final int color;

        PinType(int color) {
            this.color = color;
        }
    }

    public enum Category {
        EVENT(0xFF8B1E24),
        FLOW(0xFF4A4F5A),
        ACTION(0xFF1F4E79),
        PURE(0xFF235D3A);

        public final int headerColor;

        Category(int headerColor) {
            this.headerColor = headerColor;
        }
    }

    /** 通用代码生成上下文：提供给节点发射器读取引脚表达式与继续发射下游执行流。 */
    public interface EmitContext {
        void line(String code);
        void raw(String code);
        void indent();
        void dedent();
        void emitExec(BlueprintGraph.Node node, String outputPin);
        String evalEntity(BlueprintGraph.Node node, String inputPin, String fallback);
        String evalNumber(BlueprintGraph.Node node, String inputPin, double fallback);
        String evalBool(BlueprintGraph.Node node, String inputPin, boolean fallback);
        String evalString(BlueprintGraph.Node node, String inputPin, String fallback);
        int parseInt(String raw, int fallback);
        int parseColor(String raw, int fallback);
    }

    @FunctionalInterface
    public interface EventEmitter {
        void emit(EmitContext ctx, BlueprintGraph.Node node, int eventIndex);
    }

    @FunctionalInterface
    public interface ExecEmitter {
        void emit(EmitContext ctx, BlueprintGraph.Node node);
    }

    @FunctionalInterface
    public interface ValueEmitter {
        String eval(EmitContext ctx, BlueprintGraph.Node node, String outputPin);
    }

    public record Pin(String id, String label, PinType type, String defaultValue) {}

    public record Def(
            String type,
            String title,
            Category category,
            List<Pin> inputs,
            List<Pin> outputs,
            EventEmitter eventEmitter,
            ExecEmitter execEmitter,
            ValueEmitter valueEmitter) {

        public Pin input(String id) {
            for (Pin p : inputs) if (p.id.equals(id)) return p;
            return null;
        }

        public Pin output(String id) {
            for (Pin p : outputs) if (p.id.equals(id)) return p;
            return null;
        }
    }

    private static final Map<String, Def> REGISTRY = new LinkedHashMap<>();

    static {
        // ---- 事件入口（红色标题栏）----
        registerEvent("event.on_hurt", "事件 · 受到攻击",
                List.of(),
                List.of(
                        pin("exec", "执行", PinType.EXEC, null),
                        pin("attacker", "攻击者", PinType.ENTITY, null),
                        pin("damage", "伤害值", PinType.NUMBER, null)),
                (ctx, ev, idx) -> {
                    ctx.line("@After(\"hurt\")");
                    ctx.line("public boolean onBpHurt" + idx + "(GdynNpc self, Args args, boolean done) {");
                    ctx.indent();
                    ctx.line("if (done) bpHurt" + idx + "(self, args);");
                    ctx.line("return done;");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.line("private void bpHurt" + idx + "(GdynNpc self, Args args) {");
                    ctx.indent();
                    ctx.line("if (!(self.level() instanceof ServerLevel level)) return;");
                    ctx.line("LivingEntity _ev_" + ev.id + "_attacker = args.<DamageSource>get(0).getEntity() instanceof LivingEntity le ? le : null;");
                    ctx.line("double _ev_" + ev.id + "_damage = args.<Float>get(1);");
                    ctx.emitExec(ev, "exec");
                    ctx.dedent();
                    ctx.line("}");
                },
                (ctx, ev, outPin) -> "_ev_" + ev.id + "_" + outPin);

        registerEvent("event.on_kill", "事件 · 击杀目标",
                List.of(),
                List.of(
                        pin("exec", "执行", PinType.EXEC, null),
                        pin("victim", "被杀者", PinType.ENTITY, null)),
                (ctx, ev, idx) -> {
                    ctx.line("@After(\"killedEntity\")");
                    ctx.line("public boolean onBpKill" + idx + "(GdynNpc self, Args args, boolean done) {");
                    ctx.indent();
                    ctx.line("if (done) bpKill" + idx + "(self, args);");
                    ctx.line("return done;");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.line("private void bpKill" + idx + "(GdynNpc self, Args args) {");
                    ctx.indent();
                    ctx.line("if (!(self.level() instanceof ServerLevel level)) return;");
                    ctx.line("LivingEntity _ev_" + ev.id + "_victim = args.<LivingEntity>get(1);");
                    ctx.emitExec(ev, "exec");
                    ctx.dedent();
                    ctx.line("}");
                },
                (ctx, ev, outPin) -> "_ev_" + ev.id + "_" + outPin);

        registerEvent("event.on_tick", "事件 · 定时触发",
                List.of(pin("interval", "间隔(刻)", PinType.NUMBER, "40")),
                List.of(
                        pin("exec", "执行", PinType.EXEC, null),
                        pin("target", "当前仇恨", PinType.ENTITY, null)),
                (ctx, ev, idx) -> {
                    int interval = Math.max(1, ctx.parseInt(ev.values.get("interval"), 40));
                    ctx.line("@Update(interval = " + interval + ")");
                    ctx.line("public void onBpTick" + idx + "(GdynNpc self) {");
                    ctx.indent();
                    ctx.line("if (!(self.level() instanceof ServerLevel level) || !self.isAlive()) return;");
                    ctx.line("LivingEntity _ev_" + ev.id + "_target = self.getTarget();");
                    ctx.emitExec(ev, "exec");
                    ctx.dedent();
                    ctx.line("}");
                },
                (ctx, ev, outPin) -> "_ev_" + ev.id + "_" + outPin);

        registerEvent("event.skill", "事件 · 主动技能",
                List.of(
                        pin("name", "技能名", PinType.STRING, "蓝图绝技"),
                        pin("cooldown", "冷却(刻)", PinType.NUMBER, "100")),
                List.of(
                        pin("exec", "执行", PinType.EXEC, null),
                        pin("target", "目标", PinType.ENTITY, null)),
                (ctx, ev, idx) -> {
                    int cd = Math.max(10, ctx.parseInt(ev.values.get("cooldown"), 100));
                    ctx.line("@Effect(cooldown = " + cd + ", tags = {\"attack\"})");
                    ctx.line("public static final class " + skillName(ev.values.get("name"), idx) + " extends Skill<GdynNpc> {");
                    ctx.indent();
                    ctx.line("@Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.enemyUnits(\"target\")); }");
                    ctx.line("@Override public Node task(SkillTarget to) {");
                    ctx.indent();
                    ctx.line("cast(to.actor(GdynNpc.class), to.entity() != null || to.args().entities(\"target\").isEmpty() ? to.entity() : to.args().entities(\"target\").getFirst());");
                    ctx.line("return null;");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.line("private static void cast(GdynNpc self, Entity aim) {");
                    ctx.indent();
                    ctx.line("if (!(self.level() instanceof ServerLevel level)) return;");
                    ctx.line("LivingEntity _ev_" + ev.id + "_target = aim instanceof LivingEntity le ? le : self.getTarget();");
                    ctx.emitExec(ev, "exec");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.dedent();
                    ctx.line("}");
                },
                (ctx, ev, outPin) -> "_ev_" + ev.id + "_" + outPin);

        // ---- 流程控制（深灰标题栏）----
        registerFlow("flow.branch", "流程 · If 分支",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("cond", "条件", PinType.BOOL, "true")),
                List.of(
                        pin("true", "为真", PinType.EXEC, null),
                        pin("false", "为假", PinType.EXEC, null)),
                (ctx, n) -> {
                    ctx.line("if (" + ctx.evalBool(n, "cond", true) + ") {");
                    ctx.indent();
                    ctx.emitExec(n, "true");
                    ctx.dedent();
                    ctx.line("} else {");
                    ctx.indent();
                    ctx.emitExec(n, "false");
                    ctx.dedent();
                    ctx.line("}");
                });

        registerFlow("flow.delay", "流程 · 延迟等待",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("ticks", "刻数(20=1秒)", PinType.NUMBER, "20")),
                List.of(pin("exec", "完成后", PinType.EXEC, null)),
                (ctx, n) -> {
                    String ticks = "(int) Math.max(1, Math.round(" + ctx.evalNumber(n, "ticks", 20) + "))";
                    ctx.line("Gdyn.later(level, " + ticks + ", () -> {");
                    ctx.indent();
                    ctx.line("if (!self.isAlive()) return;");
                    ctx.emitExec(n, "exec");
                    ctx.dedent();
                    ctx.line("});");
                });

        registerFlow("flow.sequence", "流程 · 顺序执行",
                List.of(pin("exec", "进入", PinType.EXEC, null)),
                List.of(
                        pin("then0", "步骤 1", PinType.EXEC, null),
                        pin("then1", "步骤 2", PinType.EXEC, null)),
                (ctx, n) -> {
                    ctx.emitExec(n, "then0");
                    ctx.emitExec(n, "then1");
                });

        // ---- 动作节点（深蓝标题栏）----
        registerAction("action.damage", "动作 · 造成伤害",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("target", "目标", PinType.ENTITY, null),
                        pin("amount", "伤害", PinType.NUMBER, "8.0")),
                (ctx, n) -> {
                    ctx.line("{");
                    ctx.indent();
                    ctx.line("LivingEntity _t = " + ctx.evalEntity(n, "target", "self.getTarget()") + ";");
                    ctx.line("if (_t != null && _t.isAlive()) _t.hurt(level.damageSources().mobAttack(self), (float)(" + ctx.evalNumber(n, "amount", 8.0) + "));");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.heal", "动作 · 回复生命",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("target", "目标(空=自身)", PinType.ENTITY, null),
                        pin("amount", "血量", PinType.NUMBER, "6.0")),
                (ctx, n) -> {
                    ctx.line("{");
                    ctx.indent();
                    ctx.line("LivingEntity _t = " + ctx.evalEntity(n, "target", "self") + ";");
                    ctx.line("if (_t != null && _t.isAlive()) _t.heal((float)(" + ctx.evalNumber(n, "amount", 6.0) + "));");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.message", "动作 · 发送台词",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("text", "台词内容", PinType.STRING, "看招！")),
                (ctx, n) -> {
                    ctx.line("level.players().forEach(p -> { if (p.distanceToSqr(self) <= 1024) p.sendSystemMessage(Component.literal(" + ctx.evalString(n, "text", "") + ")); });");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.sound", "动作 · 播放音效",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("sound", "音效 ID", PinType.STRING, "minecraft:entity.blaze.shoot"),
                        pin("volume", "音量", PinType.NUMBER, "1.0"),
                        pin("pitch", "音调", PinType.NUMBER, "1.0")),
                (ctx, n) -> {
                    ctx.line("Sounds.at(level, self.position(), " + ctx.evalString(n, "sound", "minecraft:entity.blaze.shoot")
                            + ", SoundSource.HOSTILE, (float)(" + ctx.evalNumber(n, "volume", 1.0)
                            + "), (float)(" + ctx.evalNumber(n, "pitch", 1.0) + "));");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.beam_fx", "动作 · 发射光束特效",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("target", "终点实体", PinType.ENTITY, null),
                        pin("color", "颜色 ARGB", PinType.STRING, "0xFF5CEBFF"),
                        pin("width", "宽度", PinType.NUMBER, "0.14")),
                (ctx, n) -> {
                    int color = ctx.parseColor(n.values.get("color"), 0xFF5CEBFF);
                    ctx.line("{");
                    ctx.indent();
                    ctx.line("LivingEntity _t = " + ctx.evalEntity(n, "target", "self.getTarget()") + ";");
                    ctx.line("if (_t != null) Shaders.beam(level, self.getEyePosition(), _t.getBoundingBox().getCenter(), \"gdynworld:energy_beam\", Shaders.beam("
                            + ctx.evalNumber(n, "width", 0.14) + ").ticks(8).color(" + String.format("0x%08X", color) + "));");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.explosion", "动作 · 释放爆炸",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("target", "中心实体", PinType.ENTITY, null),
                        pin("radius", "半径", PinType.NUMBER, "3.5"),
                        pin("damage", "伤害", PinType.NUMBER, "12.0")),
                (ctx, n) -> {
                    ctx.line("{");
                    ctx.indent();
                    ctx.line("LivingEntity _t = " + ctx.evalEntity(n, "target", "self") + ";");
                    ctx.line("Vec3 _p = _t != null ? _t.position() : self.position();");
                    ctx.line("Explosions.at(level, _p).source(self).sphere((float)(" + ctx.evalNumber(n, "radius", 3.5)
                            + ")).damage((float)(" + ctx.evalNumber(n, "damage", 12.0) + ")).breaksBlocks(false).detonate();");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.emitExec(n, "exec");
                });

        registerAction("action.push", "动作 · 击退/击飞",
                List.of(
                        pin("exec", "进入", PinType.EXEC, null),
                        pin("target", "目标", PinType.ENTITY, null),
                        pin("power", "推力", PinType.NUMBER, "1.0"),
                        pin("up", "向上推力", PinType.NUMBER, "0.4")),
                (ctx, n) -> {
                    ctx.line("{");
                    ctx.indent();
                    ctx.line("LivingEntity _t = " + ctx.evalEntity(n, "target", "self.getTarget()") + ";");
                    ctx.line("if (_t != null) {");
                    ctx.indent();
                    ctx.line("Vec3 _d = _t.position().subtract(self.position());");
                    ctx.line("Vec3 _h = _d.horizontalDistanceSqr() > 1e-4 ? new Vec3(_d.x, 0, _d.z).normalize().scale(" + ctx.evalNumber(n, "power", 1.0) + ") : Vec3.ZERO;");
                    ctx.line("_t.push(_h.x, " + ctx.evalNumber(n, "up", 0.4) + ", _h.z);");
                    ctx.line("_t.hurtMarked = true;");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.dedent();
                    ctx.line("}");
                    ctx.emitExec(n, "exec");
                });

        // ---- 纯数据/计算节点（翠绿标题栏）----
        registerPure("pure.self", "数据 · 自身 NPC",
                List.of(),
                List.of(pin("entity", "自身", PinType.ENTITY, null)),
                (ctx, n, out) -> "self");

        registerPure("pure.health", "数据 · 获取血量",
                List.of(pin("entity", "实体(空=自身)", PinType.ENTITY, null)),
                List.of(
                        pin("hp", "当前血量", PinType.NUMBER, null),
                        pin("max_hp", "最大血量", PinType.NUMBER, null)),
                (ctx, n, out) -> {
                    String e = ctx.evalEntity(n, "entity", "self");
                    return "(" + e + " != null ? (double)(" + e + ")." + (out.equals("max_hp") ? "getMaxHealth()" : "getHealth()") + " : 0.0)";
                });

        registerPure("pure.distance", "数据 · 两点距离",
                List.of(
                        pin("a", "实体 A(空=自身)", PinType.ENTITY, null),
                        pin("b", "实体 B", PinType.ENTITY, null)),
                List.of(pin("dist", "距离(格)", PinType.NUMBER, null)),
                (ctx, n, out) -> {
                    String a = ctx.evalEntity(n, "a", "self");
                    String b = ctx.evalEntity(n, "b", "self.getTarget()");
                    return "((" + a + ") != null && (" + b + ") != null ? (" + a + ").distanceTo(" + b + ") : 999.0)";
                });

        registerPure("pure.compare", "计算 · 数值比较",
                List.of(
                        pin("a", "A", PinType.NUMBER, "0"),
                        pin("op", "运算符(< <= > >= ==)", PinType.STRING, "<"),
                        pin("b", "B", PinType.NUMBER, "10")),
                List.of(pin("result", "结果", PinType.BOOL, null)),
                (ctx, n, out) -> {
                    String a = ctx.evalNumber(n, "a", 0);
                    String b = ctx.evalNumber(n, "b", 10);
                    String op = n.values.getOrDefault("op", "<").trim();
                    if (!List.of("<", "<=", ">", ">=", "==", "!=").contains(op)) op = "<";
                    return "((" + a + ") " + op + " (" + b + "))";
                });
    }

    /** 技能按类名显示，把作者写的名字整理成能当类名的样子。 */
    private static String skillName(String raw, int idx) {
        String name = raw == null ? "" : raw.replaceAll("[^\\p{L}\\p{N}_]", "");
        if (name.isEmpty() || !Character.isJavaIdentifierStart(name.charAt(0))) name = "Skill" + name;
        return name + "_" + idx;   // 后缀避开关键字、同名技能和引入的类
    }

    public static Pin pin(String id, String label, PinType type, String def) {
        return new Pin(id, label, type, def);
    }

    public static void registerEvent(String type, String title, List<Pin> in, List<Pin> out, EventEmitter ev, ValueEmitter val) {
        register(new Def(type, title, Category.EVENT, in, out, ev, null, val));
    }

    public static void registerFlow(String type, String title, List<Pin> in, List<Pin> out, ExecEmitter exec) {
        register(new Def(type, title, Category.FLOW, in, out, null, exec, null));
    }

    public static void registerAction(String type, String title, List<Pin> in, ExecEmitter exec) {
        register(new Def(type, title, Category.ACTION, in, List.of(pin("exec", "完成", PinType.EXEC, null)), null, exec, null));
    }

    public static void registerPure(String type, String title, List<Pin> in, List<Pin> out, ValueEmitter val) {
        register(new Def(type, title, Category.PURE, in, out, null, null, val));
    }

    /** 公开扩展入口：外部脚本库包或附属模组可直接注册自定义蓝图节点。 */
    public static void register(Def def) {
        REGISTRY.put(def.type, def);
    }

    public static Def get(String type) {
        return REGISTRY.get(type);
    }

    public static Collection<Def> all() {
        return REGISTRY.values();
    }

    public static boolean compatible(PinType out, PinType in) {
        if (out == in) return true;
        return out == PinType.NUMBER && in == PinType.STRING;
    }
}
