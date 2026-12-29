# 早期核心重构设计

[文档索引](INDEX.md) · 历史任务与停用方案 · 历史

保留第二版重构的名词和责任划分。当前模块归属见三层规范。

相关文档　[三层架构与代码归属](LAYERING-REFACTOR.md)

**本页导航**

- [0　名词](#sec-1)
- [1　脚本：加载、挂载、规则 / 维度脚本](#sec-2)
- [2　钩子和编译期改写（同一套操作词）](#sec-3)
- [3　NPC 数据（SoA，含原版 Attribute）](#sec-4)
- [4　死亡与复活](#sec-5)
- [5　任务：同目标即同任务](#sec-6)
- [6　身体资源与并发](#sec-7)
- [7　统一技能](#sec-8)
- [8　选择树](#sec-9)
- [9　多步选择与客户端](#sec-10)
- [10　命令与任务钩子](#sec-11)
- [11　行为树供需](#sec-12)
- [12　状态与自动调度（无预约）](#sec-13)
- [13　顺带的改动](#sec-14)
- [14　整体替换表和实施顺序](#sec-15)
- [15　还需要你确认的点](#sec-16)

按「重做模组」来设计，不迁就现有代码。每一节：**我的理解 → 设计 → 伪代码**。
现有代码只在最后一节列一张「整体替换表」，实施时按新设计重写，不做兼容。

第二版按你的反馈改了：

- 钩子不要 `@NPCHook`，直接在 `NpcScript` 里写 `@Before` / `@After` / `@Replace` / `@Around`。
- 不要生成套在 `PathfinderMob` 上的中间类。
- 原版 Attribute 也进 SoA，通过改写 `getAttribute` 这类回调实现。
- 多 NPC 任务：**同一个目标就是同一个任务**，不是「容量为 1 的多人任务」；要拆开就在 `cast` 里拆。
- **没有预约**：参与是「加入已有任务」，任务参数可以改；选择树的作用是让冷却在选完以后才开始算。

目录：

0. 名词
1. 脚本：加载、挂载、规则 / 维度脚本
2. 钩子和编译期改写（同一套操作词）
3. NPC 数据（SoA，含原版 Attribute）
4. 死亡与复活
5. 任务：同目标即同任务
6. 身体资源与并发
7. 统一技能
8. 选择树
9. 多步选择与客户端
10. 命令与任务钩子
11. 行为树供需
12. 状态与自动调度（无预约）
13. 顺带的改动
14. 整体替换表和实施顺序
15. 还需要你确认的点

<a id="sec-1"></a>

## 0　名词

| 名词 | 意思 |
|---|---|
| 脚本类型 | 编译好的脚本类和它的元数据。同类型的实例共享 |
| 挂载实例 | 脚本挂到某个宿主上的一份，有持久 ID，自己存参数、冷却、状态 |
| 宿主 | 规则（全局）、维度、建筑、NPC |
| 规则脚本 `RuleScript` | 你说的「世界脚本」，改全局规则，优先级最高 |
| 维度脚本 `DimensionScript` | 只挂在一个维度上 |
| 脚本 ID | `来源:路径`：`core:Npc`、`lordera_combat:Conquest`、`server:custom/BackpackTnt` |
| 任务 `Task` | 同一目标的一组 NPC 共享的一个实例，参数可以改 |
| 参与 `Participation` | 一个 NPC 在一个任务里的那部分：他自己的行为树、路径、进度 |
| 动作 `Action` | 占用身体资源的行为树节点 |

<a id="sec-2"></a>

## 1　脚本：加载、挂载、规则 / 维度脚本

### 我的理解

- 玩法全部是脚本。内置脚本随模组以源码发布，外置脚本放在服务器目录。
- 宿主有四种：规则（最高）、维度、建筑、NPC。
- 每个脚本声明是否默认启用；默认单开，显式允许才能多开。多开的实例靠持久 ID 区分技能和命令。
- 类型共享代码；实例各存参数、冷却、状态。
- 热重载：缓存编译产物，只重编改了的、依赖它的、被它改写的。挂载、启停、卸载都不编译，只改绑定。语言文件单独刷新。重载失败继续用上一份有效版本。

### 设计

```java
@Script(defaultOn = true, multi = false)          // 都可省略
public class Hunger extends RuleScript { ... }     // 基类决定宿主种类

final class Attachment {
    final long id;                // 持久，全服递增
    final String scriptId;
    final HostRef host;           // RULE | DIM(key) | BUILDING(uuid) | NPC(uuid)
    boolean enabled;
    final CompoundTag params;     // @Param
    final CompoundTag state;      // 冷却、技能模式、@Persist 字段
    transient ScriptBase obj;     // 当前代的对象，重载后重建，状态从上面恢复
}
```

- **存储**：NPC 的挂载存在 NPC 数据行里（第 3 节），所以入住、离线都跟着走。建筑存在建筑里，规则存主世界 SavedData，维度存各自维度。
- **默认挂载**：`defaultOn` 的规则和维度脚本第一次出现时自动挂上，并记下「已处理」。OP 关掉以后不会再自动挂回来。
- **技能 / 命令的键**：单开时是 `scriptId.skillId`，多开时是 `attachmentId:skillId`。

```java
final class ScriptLibrary {
    void reload(Set<Path> changed) {
        Set<String> dirty = byHash(changed);
        dirty.addAll(deps.dependentsOf(dirty));               // ECJ 编译结果里带引用表
        dirty.addAll(patches.targetsWhoseAnchorsChanged(dirty));
        CompileResult r = ecj.compile(rewrite(dirty), cachedBytesOfOthers());
        commitOrKeepPrevious(r);                              // 失败的保留上一版，报行号
        ClassLoader gen = newGeneration(allCommittedBytes()); // 换类必须换加载器；字节码来自缓存，不调用编译器
        rebind(gen);                                          // 实例按新类型重建，状态来自 Attachment
        Lang.reloadIfChanged();
    }
}
```

<a id="sec-3"></a>

## 2　钩子和编译期改写（同一套操作词）

### 我的理解

- 只有一套操作词：`@Before`、`@After`、`@Replace`、`@Around`、`@Remove`。
- 挂原版 NPC 回调和改写别的脚本，都用这套词。不再有 `@NPCHook`，也不生成套在 `PathfinderMob` 上的中间类。
- 钩子直接写在 `NpcScript` 里。脚本作者不写 `@Override`。
- 能挂的是所有能重写的原版回调（非 final、非 private）。不改 NeoForge。

### 设计

**目标怎么写**：注解的值就是目标。不带脚本 ID 的是「这个 NPC 本身的原版回调」；带 `脚本ID#方法` 的是改写别的脚本。

```java
public class Thorns extends NpcScript {
    @Before("hurt")                                    // 原版回调：参数按 hurt(DamageSource, float) 匹配
    void halve(GdynNpc npc, Args a) { a.set(1, a.<Float>get(1) * 0.5F); }

    @After("hurt")
    boolean reflect(GdynNpc npc, Args a, boolean result) { ...; return result; }

    @Around("tick")
    void slow(GdynNpc npc, Orig<Void> orig) { if (npc.tickCount % 2 == 0) orig.call(); }

    @Replace("canBeLeashed")
    boolean never(GdynNpc npc) { return false; }

    @Around(value = "core:Move#move", at = @At(step = "lordera:move/plan"))   // 改写别的脚本
    Path swim(GdynNpc npc, Orig<Path> orig) { return Paths.withSwim(orig.call()); }
}
```

- `Args`：读、改参数，或者 `a.cancel(返回值)` 跳过原版。
- `Orig`：调下一层，可以换参数。
- 重载按钩子方法的参数类型区分。匹配不上或有歧义，挂载时就报错。

**原版回调怎么拦下来**（引擎内部，脚本作者看不到）：

- NPC 实体类直接在源码里覆盖所有能重写的方法。这些覆盖由构建时的代码生成器写进 NPC 实体类本身，不再生成中间类。
- 每个覆盖都是同一个模板：判一次空，有钩子就走钩子链，没有就直接调原版。

```java
// 生成进 NPC 实体类的覆盖（每个可重写方法一份）
@Override public boolean hurt(DamageSource s, float a) {
    HookChain c = hooks[H_HURT];                       // 这个 NPC 的钩子表；没挂就是 null
    return c == null ? super.hurt(s, a) : c.call(this, s, a, (x, y) -> super.hurt(x, y));
}
```

**改写别的脚本**：编译前用 ECJ 语法树做。

- 调用点改写成一个生成的静态方法。原参数照顺序只求值一次，表达式位置也能放。
- 插入点读取「当前宿主预绑定的改写」，有绑定才调用。
- `Remove` 只接受能独立移除的语句。
- `Step.mark("id", 表达式)` 声明一个稳定步骤 ID，别的脚本可以在它前后或周围插。
- 锚点失效、有歧义、编译失败时报诊断，保留上一版。

```java
// 原：return Tasks.follow(p);
// 改写后：
return __site3(this, p);
static NpcTask __site3(Move self, Path p) {
    Binding[] b = self.__host().bindings(3);           // 启停只改这张表，不重编
    return b.length == 0 ? Tasks.follow(p) : Chain.run(b, self, new Object[]{p}, a -> Tasks.follow((Path) a[0]));
}
```

**优先级**（钩子和改写共用）：宿主种类（规则 > 维度 > 建筑 / NPC）→ 来源（外置 > 附属 > 核心）→ 注解 `priority` → 挂载顺序。高的在外层：`Before` 先跑，`After` 后跑，`Around` 包在最外。同一锚点的 `Replace` 和 `Remove` 只取最高的一个。

**生效范围**：规则和维度脚本的钩子对所有 NPC 生效；NPC 脚本的钩子只对它挂着的那个 NPC 生效。

<a id="sec-4"></a>

## 3　NPC 数据（SoA，含原版 Attribute）

### 我的理解

- 用 UUID 和稳定字段 ID 定位数据，NPC 在场上、在室内、在存档里都一样。
- 坐标按维度列存。
- 原版 Attribute 也进 SoA：通过改写 `getAttribute` / `getAttributes` 这类回调，原版代码读属性时读到的就是列里的值。
- 生命值和自定义数值都是列。规则脚本可以注册列、订阅变化。
- 核心只有生命值和上限。饱食度、士气、法力由战斗附属的规则脚本注册。

### 设计

```java
final class NpcTable {
    Object2IntMap<UUID> row;
    UUID[] uuid;  int[] dim;  double[] x, y, z;        // 坐标按维度分桶建索引，空间查询只扫本维度
    float[] health;                                     // 核心唯一的玩法数值
    @Nullable GdynNpc[] entity;                         // 在场的实体；室内或未加载时为 null
    AttrColumns attrs;                                  // 原版 Attribute，见下
    Column<?>[] custom;                                 // 脚本注册的列
}
```

**原版 Attribute 进 SoA**：

- 每个用到的原版属性一组列：基础值 `base[]`、修饰器列表 `mods[]`、算好的结果 `value[]`，再加一个脏标记。
- NPC 实体类覆盖 `getAttributes()`，返回一个按列读写的 `ColumnAttributeMap`。原版代码调 `getAttributeValue` 时直接读 `value[row]`；加修饰器时写 `mods[row]` 并重算这一格。
- 实体不在场（住在室内）时数据照样在列里。出入屋不用再交接属性，药效也一样：效果记到期刻，室内照常过期。

```java
@Override public AttributeMap getAttributes() { return NpcTable.attrMap(row); }   // 生成的覆盖之外，核心手写的少数几个

final class ColumnAttributeMap extends AttributeMap {
    @Override public AttributeInstance getInstance(Holder<Attribute> a) { return attrs.view(row, a); }   // 轻量视图，读写都落到列上
}
```

**脚本注册列**：

```java
// 战斗附属的规则脚本
static final Column<Float> HUNGER = NpcData.register("lordera_combat:hunger", ColumnType.FLOAT,
    ColumnSpec.defaults(20F).persistent().syncToClient().display(Icon.FOOD, 0xFFE8A849, 20F));

@Update(interval = 20) void drain() { HUNGER.forEachRow((r, v) -> HUNGER.set(r, v - 0.05F)); }   // 按列批量算
HUNGER.onChange((npc, old, now) -> ...);
```

- **持久化**：按字段 ID 存。读档时找不到对应列的数据（附属被卸了）原样留着，不丢。
- **同步到客户端**：只发给正在追踪这个 NPC 的玩家，每 tick 合并成一个包。列下标表在登录时同步一次。
- **单位面板**：生命值，加上所有声明了 `display` 的列。

<a id="sec-5"></a>

## 4　死亡与复活

### 我的理解

- 原版死亡流程照走。在确认死亡之后、清理记录之前，问脚本要不要保留记录。
- 记录包括 UUID、死亡维度、精确坐标。
- 复活时防止同一个 UUID 出现两个实体。

### 设计

```java
// 核心内置脚本 core:Npc
@After("die")
void keep(GdynNpc npc, Args a) {
    if (Rules.decide(NpcDeath.KEEP, npc, a.get(0)))              // 规则脚本表决
        Graves.put(npc.getUUID(), npc.level().dimension(), npc.position(), NpcTable.snapshot(npc));
    Tasks.leaveAll(npc);
}

Optional<GdynNpc> Graves.revive(UUID id, @Nullable Vec3 at) {
    if (NpcTable.exists(id)) return Optional.empty();          // 在场、在室内都算存在：拒绝
    ...                                                        // 用快照建同一个 UUID 的实体，数据行恢复
}
```

<a id="sec-6"></a>

## 5　任务：同目标即同任务

### 我的理解

- 目标一样的 NPC 属于**同一个任务**。比如十个人打同一个敌人，每个人各打各的（逻辑上互不相干），但他们都在「打这个敌人」这一个任务里。
- 把同目标的放在一起管理：一来快（共享的东西算一次），二来能写复杂的配合（比如包围、轮流上）。
- 想分成几个任务（比如把十个人分到五个目标），在技能的 `cast` 里自己拆，分几次提交。
- 没有「容量」这个概念，也不需要专门的单人模式。
- **任务的参数可以改**。参与就是「加入已有任务」：
  - 选了同样的攻击目标，就加入已有的那个攻击任务；
  - 选了不同的目标，就开新任务；
  - 任务开着时还能改参数（比如追加目标）。

### 设计：任务身份 = 「种类 + 身份参数」

任务里的参数分两种：

- **身份参数**：决定「是不是同一个任务」。比如攻击的目标实体、施工的工地、搬运的收货方和资源。
- **普通参数**：可以随时改，改了不换任务。比如攻击的阵型、搬运的数量。

技能（或任务类型）声明哪些参数是身份参数。引擎用「任务种类 + 身份参数」算出一个键，按这个键找已有任务。

```java
@TaskKind("lordera:attack")
public class Attack extends Task {
    @Identity Entity target;          // 身份：同一个目标 = 同一个任务
    @Param Formation formation;       // 普通参数：能改

    @Override protected Node treeFor(GdynNpc npc) { return Fight.engage(target); }   // 每个参与者自己的树
    @Override protected void tickShared() { if (!target.isAlive()) finish(); }      // 共享逻辑，每 tick 一次
    @Override protected void onJoin(GdynNpc npc) { formation.assignSlot(npc); }      // 配合：比如分站位
    @Override protected void onLeave(GdynNpc npc) { formation.freeSlot(npc); }
}

final class Tasks {                                    // 唯一入口：玩家、技能、调度、自主决策都走这里
    static Task submit(TaskSpec spec, List<GdynNpc> actors, Command cmd) {
        TaskKey key = spec.kind().key(spec.identity()); // 种类 + 身份参数
        Task t = live.get(key);
        if (t == null) { t = spec.create(); live.put(key, t); }
        else t.merge(spec.params());                     // 已有：普通参数按任务自己的合并规则更新
        for (npc : actors) if (t.eligible(npc, cmd)) npc.agenda().enqueue(new Participation(t, npc), cmd.enqueue());
        return t;
    }

    /** 开着的任务改身份参数（比如追加 / 换目标）：键变了要重新登记，撞上已有的就合并成一个。 */
    static void changeIdentity(Task t, Object newIdentity) {
        live.remove(t.key);
        t.setIdentity(newIdentity);
        Task other = live.get(t.key);
        if (other != null) other.absorb(t); else live.put(t.key, t);
    }
}
```

几个具体例子：

| 操作 | 结果 |
|---|---|
| 选五个人点敌人 A | 开任务「攻击 A」，五人加入 |
| 再选三个人点敌人 A | 找到「攻击 A」，三人加入，现在八人 |
| 选两个人点敌人 B | 开任务「攻击 B」 |
| 「攻击 A」里有人改打 B | 他退出「攻击 A」，加入「攻击 B」 |
| A 死了 | 「攻击 A」结束，八人各自推进队列的下一步 |
| `cast` 想把十人分到五个目标 | 在 `cast` 里分五次调 `Tasks.submit` |
| 多目标技能（一次选五个敌人） | 身份参数是「这五个敌人的集合」；中途追加一个目标就是改身份参数，键变了，按上面的规则重新登记 |

- **加入的那一刻**才检查资格（距离、阵营、能不能做）。不合格的不加入，报原因。
- **队列里存的是命令**，排到它时才 `submit`。所以排队期间目标变了（比如死了）也没关系，到时候查得到就加入，查不到就开新任务或跳过。
- **一个人退出**只清理他自己那份（`onLeave`）。任务在目标完成时结束；有些任务（工地）没人时也保留。

<a id="sec-7"></a>

## 6　身体资源与并发

### 我的理解

按现代游戏的做法：动作占用身体部位（手、腿，附属还能注册新的），不冲突的动作可以同时做（边走边射、边走边喝药）。主任务结束才推进队列。动作一次拿到全部资源才开始，结束、失败、取消、异常时统一释放。不会死锁。

### 设计

```java
public final class BodyParts {
    public static final BodyPart HANDS = register("lordera:hands"), LEGS = register("lordera:legs");
    public static BodyPart register(String id);         // 加载时分配位
}

public abstract class Action extends Node { public abstract long needs(); }   // 节点自带声明，组树直接复用

final class Agenda {                                     // 每个 NPC 一个
    Participation main;                                  // 主任务（队首）
    List<Participation> concurrent;                      // 并发：瞬发技能、法阵、边走边做的事
    ArrayDeque<Command> queue;
    long held;  Map<ActionRun, Long> holders;  List<ActionRun> waiting;

    boolean acquire(ActionRun r) {                       // 全有或全无
        long need = r.action.needs() & ~r.inherited;     // 子树沿用父节点已有的授权
        if ((held & need) != 0) {
            if (outranks(r, holderOf(need))) holderOf(need).interrupt();   // 仲裁：按自主优先级（命令 15、十万火急 20…）
            else { waiting.add(r); return false; }       // 持有零项，挂在调度器里等
        }
        held |= need; holders.put(r, need); r.action.start(npc); return true;
    }
    void release(ActionRun r) { held &= ~holders.remove(r); wake(); }   // 结束 / 失败 / 取消 / 异常 / 卸载都走这里
}
```

- 切换阶段：先释放上一阶段的，再申请新的。
- 共享设施（法阵）：按设施 ID 申请占用，规则和身体资源一样，一次拿全、退出时清理。
- 射击动作只占手，只写朝向，不碰导航。走路占腿，管导航。
- 听令（H）也在这一层：听令时不接受任何自主的执行项。

<a id="sec-8"></a>

## 7　统一技能

### 我的理解

- NPC、建筑、规则、维度脚本都用 `@Effect`。一个入口提交「发动者 + 选好的参数」，任务管理器创建或加入任务，只给发动者那组 NPC 分发行为树。
- 瞬发技能就是**零资源的并发任务**：可以一次结算，也可以留着持续生效（比如法阵），直到完成或被取消。持续多久和占不占身体资源是两回事。
- 权限、消耗、冷却统一处理。**冷却在选完、提交以后才开始**（选择树的意义之一）。
- 删掉 `@Interaction`，交互就是 `@Effect(interact = true)`。

### 设计

```java
@Effect(cooldown = 100, use = Use.SELF)
public class Strike extends Skill<GdynNpc> {
    @Override public SelectionSpec selection() { return SelectionSpec.root().then(Select.units("target").enemies().exactly(1)); }

    // 默认实现：把这批发动者提交进「攻击这个目标」任务（已有就加入）。要拆就覆写。
    @Override public void cast(SkillContext c) {
        Tasks.submit(Attack.spec(c.args().entity("target")), c.actors(), c.command());
    }
}

@Effect(interact = true)                                 // 右键建筑的菜单
public class Enter extends Skill<BuildingInstance> { ... }

SubmitResult Skills.submit(SkillRef ref, List<GdynNpc> actors, Args args, Command cmd) {
    check(permission); check(ready); check(Costs.canPayAll(...));   // 全部能付才继续，不部分扣
    skill.cast(new SkillContext(owner, actors, args, cmd));         // 技能决定提交什么任务
    // 冷却和消耗在「任务真正开始生效」时扣：任务发出 STARTED 事件
}
```

<a id="sec-9"></a>

## 8　选择树

### 我的理解

- 一个结构根，参数从子节点开始；子节点可以分支、并排、混选、循环。
- 每个节点四步：能不能开始、选完没（继续 / 结束 / 能确认也能继续）、解析（光标命中什么，按优先级穿透）、选择（按规则过滤）。
- 显式目标注解优先，默认 `NONE` 让位给自定义树。删掉旧的 `checkTarget`。
- 确认时带上同一批发动者和选好的参数，提交「创建」「加入」或其他操作。

### 设计

```java
SelectionSpec.root().then(Select.mode("mode")
    .branch("enemy", Select.units("targets").alive().enemies().exactly(5).unique())
    .branch("ally",  Select.units("targets").alive().allies().healthBelow(10).exactly(3)));

Select.mix("t", priority(UNIT, BLOCK))      // 混选，命中优先级
Select.loop(node).min(3).max(5)             // 循环：到 3 能确认，到 5 自动结束
Select.group(a, b)                          // 并排
.where("myRule")                            // 自定义规则：指向脚本方法
```

- **声明式规则**（存活、敌我、血量范围、数量、距离…）随树结构同步给客户端，本地即时判断。
- **自定义规则**的代码只在服务端（外置服务端脚本的代码不在客户端），每选一个问一次服务端，带会话 ID 和步序。
- 确认时，服务端一律做最低限度的权威复核（权限、目标还在）。开了 `recheckOnChange()` 的，按依赖重验受影响的节点。
- `@Effect(target = BUILDING)` 这类写法保留，当作只有一个节点的树的简写。

<a id="sec-10"></a>

## 9　多步选择与客户端

### 我的理解

- 服务端同步技能标记、选择树、可用状态。客户端按「选区 + 交互对象」生成菜单。
- 按钮和快捷键共用一个选择入口，可以预填参数。
- 普通树逐步校验；开了重查标记的，状态变了只重验受影响的部分。
- 选择会话用 ID 和步序识别过期结果。

### 设计

```java
final class SelectionSession {
    int id, step; List<GdynNpc> actors; Map<String, Object> args;    // 预填的也在 args 里
    void pick(Hit h) {
        Verdict v = node.local(h);                                    // 声明式规则：本地判
        if (v == ASK_SERVER) send(new Pick(id, ++step, node.id(), h));
    }
    void onVerdict(int sid, int st, Verdict v) { if (sid != id || st != step) return; ... }   // 过期丢弃
    void confirm() { send(new Submit(id, skillKey, ids(actors), args, Command.current())); }  // 这时才算冷却
}
```

<a id="sec-11"></a>

## 10　命令与任务钩子

### 我的理解

- 提交时带：发令来源、一次性修饰参数（攻击移动、清路、游泳…）、入队方式（`REPLACE` / `APPEND` / `FRONT`，共用一个服务端入口）。
- Shift 追加的语义可以由规则脚本定义。
- 任务的准备和入队走统一的钩子，按命令类型和条件索引。
- 行为树建好以后，能按稳定节点 ID 插入或包装节点。

### 设计

```java
public record Command(Source source, Modifiers mods, Enqueue enqueue, long batchId) {}   // 修饰附属可注册

final class Orders {
    static void enqueue(GdynNpc npc, Command cmd, TaskSpec spec) {
        cmd = Rules.chain("lordera:command/prepare", cmd, spec);   // 规则脚本可改（Shift 语义在这里定）
        switch (cmd.enqueue()) { case REPLACE -> ...; case APPEND -> ...; case FRONT -> ...; }
    }
}

Node path = Nodes.id("lordera:move/path", Moves.goTo(to));
@Around(value = "lordera:move/path", tree = true)            // 包装行为树节点，同一套操作词
Node swim(GdynNpc npc, Command cmd, Orig<Node> orig) { return cmd.mods().has(SWIM) ? Moves.withSwim(orig.call()) : orig.call(); }
```

- 修饰参数存进命令，命令存进队列和存档。旧任务按保存时的修饰执行。

<a id="sec-12"></a>

## 11　行为树供需

### 我的理解

- 带只读元数据的供需节点直接表达 `needs` / `provides`：方向、资源、数量、重要度、履约渠道。
- 行为树只管执行。独立的分析器读当前分支的声明，结合实际库存和执行结果，发布供需状态。
- 分支、库存、执行状态变了才更新。预计产出在真正能交付时才转成供给。

### 设计

```java
Nodes.select(
    Nodes.when(b -> recipe(b) == SWORD, Nodes.seq(
        Nodes.needs(Res.item(IRON_INGOT), 2, Urgency.NORMAL, HAUL),     // 元数据节点，执行时直接通过
        Nodes.provides(Res.item(IRON_SWORD), 1).afterComplete(),
        Forge.work(200))),
    Nodes.when(b -> recipe(b) == AXE, ...));

// 分析器：由「切分支 / 库存变化 / 节点完成」事件触发，不每 tick 扫
void refresh(Host h) {
    for (Decl d : activeBranch(h).decls())
        publish(d.isNeed() ? need(h, d, max(0, d.amount - Stock.amount(h, d.res)))
                           : d.deliverable(h) ? offer(h, d, Stock.amount(h, d.res)) : null);
}
```

<a id="sec-13"></a>

## 12　状态与自动调度（无预约）

### 我的理解

- NPC、建筑、规则脚本、供需分析器都能发布统一的供需状态。调度器按资源索引读。
- **没有预约**。调度器派活就是把 NPC 加进任务（第 5 节）：同一个收货需求、同一种资源的搬运就是一个任务，多派人就是往里加人。
- 「已经有人在处理多少」由任务自己知道（所有参与者手上和路上的量），调度器读任务，不另记账。
- 玩家命令可以优先。上门服务由供给方筛资格、到场复核；失败按结果退避或重配。

### 设计

```java
@TaskKind("lordera:haul")
public class Haul extends Task {
    @Identity HostRef receiver;  @Identity Res res;     // 同一个收货方、同一种资源 = 同一个任务
    @Param long wanted;                                 // 能改：需求变了就改它
    long inFlight() { return sum(participant -> participant.carried + participant.assigned); }
    @Override protected void onJoin(GdynNpc n) { assign(n, min(remaining(), capacityOf(n))); }   // 加入时分到一份
}

final class Scheduler {                                 // 每 40 tick；只处理变过的资源
    void run() {
        for (Res r : dirty) for (SdState need : needs(r).byUrgency()) {
            Haul t = Tasks.find(Haul.key(need.owner, r));
            long gap = need.amount - (t != null ? t.inFlight() : 0);    // 账在任务里
            if (gap <= 0) continue;
            SdState src = nearest(offers(r), need);
            Tasks.submit(Haul.spec(need.owner, r, need.amount, src), pickFreeWorkers(gap), Command.scheduler());
        }
    }
}
```

- **玩家优先**：玩家让某人去搬，同样是加入或创建任务，走玩家命令的优先级（15），比调度派的高。
- **上门**：`Visit` 任务（身份：供给方 + 服务种类），到场调 `serve` 复核；失败的人退出任务并记退避，下一轮再配。账上分别记「派去几个人」和「实际恢复多少」。

<a id="sec-14"></a>

## 13　顺带的改动

| 项 | 做法 |
|---|---|
| 无阵营之间 | 两个都没加入阵营的玩家之间默认中立；同一主人是自己人；有阵营和没阵营之间敌对；无主（`NONE`）不变 |
| 占领、袭扰 | 是战斗附属的内置脚本。核心只提供 `Ownership.transfer(...)`（存档、领地、染色、同步一起处理）。现有代码放进 `test/script-staging/` 给 Codex 参考 |
| `Basics`、`Builder` | 改成核心内置脚本 `core:Basics`、`core:Builder`；进食删掉，归战斗附属 |
| 默认行为 | 移动、攻击、施工、入住全部是核心内置脚本（最低优先级），都能被改写 |
| 改名 | 游戏里显示的「GdynWorld」全部换成「领主纪元 / Lord Era」，技术 ID 不动 |
| 上一轮的东西 | 听令、自主优先级、排队编号牌的语义保留，换到新的任务和 `Agenda` 上实现 |

<a id="sec-15"></a>

## 14　整体替换表和实施顺序

| 现有 | 换成 |
|---|---|
| `ScriptRuntime` / `ScriptHost` / `ScriptType` 全量重载 | `ScriptLibrary` + `Attachment` + 增量编译 |
| `NpcScript` 的 `onHurt` 等可重写回调 | `@Before` / `@After` / `@Replace` / `@Around` |
| `GdynNpc` 的 `SynchedEntityData` 数值、属性 | `NpcTable` 列 + 列式 Attribute |
| `NpcTask`、`WorkSites`、`BuildOrder` / `DigOrder` | `Task`（同目标即同任务）+ `Participation` |
| `GdynNpc.task / queue` | `Agenda`（主任务 + 并发项 + 身体资源） |
| `@Interaction`、`Interactions`、`InteractTask`、`CastTask` | `@Effect` + `Skills.submit` |
| `TargetType` + `checkTarget` | 选择树（`TargetType` 只作简写） |
| `Market` + `HaulTask` / `VisitTask` + 预约 | `Scheduler` + `Haul` / `Visit` 任务，无预约 |
| `Conquest`、饥饿 / 士气 / 法力、进食 | 移出核心（战斗附属） |

实施顺序（一口气做完，内部按依赖推进，每步编译通过）：
1. 脚本库和挂载；
2. 钩子和改写；
3. 数据表；
4. 任务和 `Agenda`；
5. 技能、选择树、客户端会话、命令；
6. 供需和调度；
7. 死亡复活；
8. 顺带改动和文档。

每步在 `test/p0-checks/` 放一个最小验证脚本。

<a id="sec-16"></a>

## 15　还需要你确认的点

1. **「不用套 PathfinderMob，直接写在 NpcScript 里」**：我的理解是——脚本作者在 `NpcScript` 里直接写 `@Before("hurt")`，不需要任何中间类或 `@NPCHook`；拦截原版回调的覆盖代码由生成器直接写进 NPC 实体类本身，作者看不到。另外，NPC 实体还要不要继承 `PathfinderMob`？我倾向于改成直接继承 `Mob`，因为寻路是我们自己的；`PathfinderMob` 多出来的东西（漫步目标评分之类）我们用不上。这样对吗？
2. **优先级先比什么**：宿主种类（规则 > 维度 > 建筑 / NPC）先比，再比来源（外置 > 附属 > 核心）。也就是附属内置的规则脚本压过外置的 NPC 脚本。对吗？
3. **自定义选择规则要问服务端**（第 8 节）：声明式规则客户端即时判断，`.where(...)` 每选一次往返服务端一次。可以吗？
4. **任务的身份参数**（第 5 节）：由任务类型用 `@Identity` 声明哪些参数决定「是不是同一个任务」，其余参数能随时改。改了身份参数就重新登记，撞上已有任务就合并成一个。这个规则合理吗？有没有你想要的、不该合并的情况？
