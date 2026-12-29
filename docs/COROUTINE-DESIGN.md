# 协程与响应式框架的设计沿革

[文档索引](INDEX.md) · 开始开发 · 需求对照

查状态机、协程生命周期和响应式取舍。写新脚本时优先使用快速入门中的签名。

相关文档　[脚本协程与启动缓存](COROUTINES-QUICKSTART.md)

**本页导航**

- [0　目标与边界](#sec-1)
- [1　脚本里怎么写](#sec-2)
- [2　编译期改写：AST 检查 + 字节码状态机](#sec-3)
- [3　运行时](#sec-4)
- [4　响应式](#sec-5)
- [5　存档与热重载](#sec-6)
- [6　和现有机制的关系（不另起一套）](#sec-7)
- [7　性能](#sec-8)
- [8　分批实现](#sec-9)
- [9　请用户确认的点](#sec-10)
- [10　实现记录（2026-12-17）](#sec-11)

状态：2026-12-16 方案经用户确认，2026-12-17 已实现（见文末「实现记录」）。正文保留设计讨论，和实现不一致处以实现记录为准。

<a id="sec-1"></a>

## 0　目标与边界

- 脚本作者用顺序写法表达「走过去 → 等 20 刻 → 等到目标进射程 → 出招 → 收尾」，不再手拼 `Behaviors.sequence` 或嵌套 `Gdyn.later` 回调。
- 协程不另起执行系统：**跑在 NPC / 建筑 / 玩家身上的协程就是一个行为树节点**，照旧经过 `Executor` 的仲裁、身体部位、听令、NPC 时钟和取消；**不挂在执行者上的协程**（世界脚本的演出、限时事件）跑在每个维度一个的调度器上，计时复用 `TimeWheel`。
- 响应式部分把核心里各自为政的监听表（`Skills.onUsed`、`Damage.onDealt`、`Holdings.onTransfer`、`Professions.onChanged`、`Properties.onChanged / onOwnerDied`、`Targeting.onTargetChanged`、`ScriptEvents.onClient`）统一成一种事件源，订阅归脚本实例所有、卸载和热重载自动撤销；协程可以直接等它们。
- 不做兼容层：旧的字符串 ID 监听入口删除，内置脚本、运行目录和创造附属的外置脚本一起改。`test/script-staging/` 不动。

<a id="sec-2"></a>

## 1　脚本里怎么写

```java
import static com.gaodynasty.gdynworld.api.script.Co.*;

public class Duelist extends NpcScript {
    @Effect(cooldown = 200)
    public static class Feint extends Skill<GdynNpc> {
        @Override
        @Coroutine
        public Node task(SkillTarget t) {
            GdynNpc self = t.actor(GdynNpc.class);
            LivingEntity foe = t.entity();
            await(Go.approach(foe, 3.0));               // 等一个子行为结束（失败会抛 CoFailed，可以 catch）
            Intent warn = Intents.announce(LINE, self, self.position(), dir(self, foe), 12);
            try {
                sleep(12);                              // NPC 时钟 12 刻
                waitUntil(() -> self.distanceTo(foe) < 4); // 每刻判断一次
                Damage.hurt(self, foe, 6f, PartSet.of("melee"));
                Hit h = await(Damage.DEALT.filter(x -> x.attacker() == foe), 40); // 40 刻内等对方还手，超时返回 null
                if (h != null) await(Actions.act(Pose.CROUCHING, "npc/dodge", 10, BodyParts.LEGS));
            } finally {
                warn.cancel();                          // 被打断、失败、正常结束都会走到
            }
            return null;                                // 返回值被忽略，写 null 即可
        }
    }
}
```

不挂在执行者上的（世界脚本、技能里的延时演出）：

```java
Job job = Coroutines.launch(this, level, () -> cutscene(level, pos));   // this = 拥有它的脚本实例

@Coroutine
void cutscene(ServerLevel level, BlockPos pos) {
    for (int i = 0; i < 3; i++) {
        Vfx.play("lordera:lightning", level, pos);
        sleep(20);
    }
    ServerPlayer p = await(ScriptEvents.client("arena:ready")).player();   // 等某个玩家发来事件
}
```

### 1.1 挂起函数（`api/script/Co`，全部是静态方法）

| 调用 | 含义 | 在行为树协程里 | 在调度器协程里 |
|---|---|---|---|
| `yield()` | 让出这一刻，下一刻接着走 | 返回 RUNNING | 下一刻 |
| `sleep(int ticks)` | 等若干刻 | 按 NPC 时钟数刻（执行器暂停时自然不走） | 进时间轮，挂起期间零开销 |
| `waitUntil(BooleanSupplier)` | 每刻判断，成立再走 | 每刻判断 | 每刻判断（登记在调度器的「每刻」表） |
| `waitUntil(Cell<T>, Predicate<T>)` | 值变了才判断 | 订阅，变化才唤醒 | 同左 |
| `await(Behavior<A>)` | 跑一个子行为直到结束；失败抛 `CoFailed`（带原因键） | 子节点挂进协程节点，`body()`、`phase()`、`children()` 都报子节点的 | 不允许（没有执行者），编译期报错 |
| `await(Signal<T>)` / `await(Signal<T>, int timeout)` | 等下一次事件，返回事件值；超时返回 null | 订阅一次 | 同左 |
| `await(CompletableFuture<T>)` | 等后台结果（`Async.run`、`Workers`） | 结果经 `Workers.deliver` 回主线程再唤醒 | 同左 |
| `await(Job)` | 等另一个调度器协程结束 | 订阅结束事件 | 同左 |

调用 `@Coroutine` 方法本身不执行任何代码，只生成协程对象：

- 返回类型是 `Node` / `Behavior<A>` 的，得到一个**协程节点**，交给 `Orders.order`、`Tasks.resident`、`Skill.task` 返回值、`await(...)` 等任何收节点的地方。嵌套协程就是 `await(另一个协程方法(...))`。
- 返回 `void` 的只能交给 `Coroutines.launch`（编译期检查：直接调用会报错）。

<a id="sec-3"></a>

## 2　编译期改写：AST 检查 + 字节码状态机

ECJ 的源码改写（`ScriptRewriter`）只解析、不做类型绑定，`var` 和表达式中间值的类型拿不到；把局部变量搬进状态机必须知道类型。所以分两步：

### 2.1 源码层（`internal/script/CoChecks`，和 `ScriptRewriter` 共用一次解析）

在 `ScriptLibrary.build` 解析源码时顺带检查 `@Coroutine` 方法，报错定位到作者源码的行列，挂进现有的脚本诊断：

- 挂起调用只能出现在**语句位置**：`await(x);`、`T v = await(x);`、`v = await(x);`、`if (await(...) != null)` 这类条件头不允许（要先赋给变量）。这样挂起时操作数栈上只剩挂起函数自己的参数，字节码改写不用搬运栈。
- 不能在 lambda、匿名类、局部类、`synchronized` 块、`switch` 表达式里挂起；不能在 `finally` 里挂起（取消时没法再等）。
- 挂起函数在非 `@Coroutine` 方法里调用报错。
- `@Coroutine(persist = true)` 的方法额外交给字节码层检查可存档类型（见 §5）。

### 2.2 字节码层（`internal/co/CoTransform`，ASM，编译后、装类前）

`ScriptCompiler.compile` 产出字节码后，对带 `@Coroutine`（`RetentionPolicy.CLASS`，ASM 读不可见注解）的方法改写，逻辑和 Kotlin 的挂起函数一样：

1. 原方法体搬到合成方法 `名字$co(CoFrame f)`（实例或静态，随原方法），原方法改成 `return new CoNode<>(f)` / `return new CoTask(f)`：把参数和 `this` 存进帧，返回协程对象。
2. 用 ASM `Analyzer` 算每个挂起点的活跃局部变量和类型（ECJ 生成了 StackMapTable，类型现成）。
3. 每个挂起点改成：参数已在栈上 → 存活跃局部到帧（引用进 `Object[]`，基本类型按位进 `long[]`，不装箱）→ 记状态号 → `f.suspend(种类, 参数)` → `return`；接一个恢复标签：从帧取回局部 → 取挂起结果（`f.result()`，检查取消和失败）→ 接着原代码。
4. 方法开头加 `tableswitch(f.state)` 跳到对应恢复标签。跳进 `try` 范围在 JVM 里合法，异常表不动，`try / catch / finally` 照常生效。

每次恢复的开销：一次 `tableswitch` + 活跃局部的数组读，没有反射、没有每刻分配。改写只发生在声明了 `@Coroutine` 的方法上；增量编译、分代加载、依赖分析（读常量池）不受影响，改写后的类照旧进 `Entry.classes`。

内置脚本在 Gradle 的 `compileGameScriptsJava` 里只做类型检查，运行时由 `ScriptLibrary` 编译并改写，所以两条路径都对。未改写的字节码直接调到 `Co.await` 会抛「不在协程里」的错误，不会静默出错。

<a id="sec-4"></a>

## 3　运行时

### 3.1 协程节点 `CoNode<A> implements Behavior<A>`（`internal/co`）

- `start`：第一次推进前什么都不做（帧已经建好）。
- `tick`：
  - 正在 `await` 子节点 → 推进子节点（子节点包一层现有的 `Live`，只开始一次、只停一次）；没结束返回 RUNNING，结束了把结果放进帧、恢复协程。
  - 正在 `sleep` → 比 `NpcClock.now` 和截止刻，没到返回 RUNNING（一次比较）。
  - 正在 `waitUntil` / 等事件 / 等后台结果 → 看帧上的「已唤醒」标记或每刻判断。
  - 恢复后协程跑到下一个挂起点或返回：返回 → SUCCESS；抛异常 → FAILURE，`failReason` 取 `CoFailed` 的原因键或 `fail.gdynworld.coroutine_error`（日志带脚本 ID 和行号）。
- `stop`（被取消、被顶掉、分支结束）：先停子节点，再以「已取消」恢复一次帧：恢复标签抛 `CoCancelled`（继承 `Error`，`catch (Exception)` 吞不掉），`finally` 都会执行，然后撤掉帧上的订阅。
- `body()` / `fullBody()` / `phase()` / `children()` / `displayTarget()` 报当前子节点的，没有子节点时报 0 / 空 —— 执行器的部位仲裁和换阶段规则（先放旧的再整组申请新的）不用改，等同于一个动态的顺序节点。
- 子节点换了 → `Behaviors` 现有的换阶段规则：下一刻拿到新部位才 `start`。

### 3.2 调度器协程 `CoTask` + `CoScheduler`

- 每个维度一个调度器（客户端一个，按客户端刻）。挂起在 `sleep` 的进 `TimeWheel`；在等事件、`Cell`、后台结果的只挂订阅；只有 `yield` / `waitUntil(BooleanSupplier)` 进「每刻」表。挂起期间不占每刻开销。
- 时钟：`Coroutines.launch(...)` 默认按游戏刻；拥有者是 NPC / 建筑或 `.npcClock()` 时按 NPC 时钟。`TimeWheel` 改成按时钟分轮：`TimeWheel.game(level)`、`TimeWheel.npc(level)`，后者在 `NpcClock` 暂停时不推进。
- `Job`：`cancel()`（同样走 `finally`）、`done()`、`onDone(Signal)`。拥有者没了（脚本实例卸载、NPC 死亡或移除、建筑移除、维度卸载）自动取消。
- **取代 `Gdyn.later`**：它自带的 `PriorityQueue` 和 `TimeWheel` 重复，删掉，`Gdyn.later(level, ticks, action)` 改为在调度器上排一个只跑一次的任务并返回 `Job`，拥有者取调用它的脚本实例。行为变化：脚本被摘掉时它排的延时任务一起撤（以前要等重载整体清空）。`Gdyn.runLater / clearLater` 删除。

### 3.3 线程

全部在服务端主线程（客户端协程在客户端主线程）。后台计算照旧用 `Async` / `Workers`，`await(future)` 的结果经 `Workers.deliver` 带 `Ticket` 交回主线程，协程被取消时 `Ticket` 失效、结果丢弃。在池子线程上调用挂起函数直接报错。

<a id="sec-5"></a>

## 4　响应式

### 4.1 类型（`api/script`）

```java
public final class Signal<T> {             // 事件流
    Subscription on(Consumer<T> listener); // 订阅归当前脚本实例（见 4.2）
    Subscription on(int priority, Consumer<T> listener);
    Signal<T> filter(Predicate<T>);        // 派生只是包装，不额外登记
    <R> Signal<R> map(Function<T, R>);
    Signal<T> coalesce();                  // 同一刻多次只在刻末发最后一次（给版本号类用）
    void emit(T value);                    // 核心和脚本都可以发
    boolean listened();                    // 没人听时发送方直接跳过（现有的 anyUsed 这类标记统一成它）
}

public final class Cell<T> {               // 有版本的值
    T get(); long version(); void set(T v);
    Signal<T> changes();                   // 刻末合并通知
    static <R> Cell<R> computed(Supplier<R> fn, Cell<?>... deps); // 惰性：读的时候按依赖版本判断是否重算，没人读不算
}

public interface Subscription extends AutoCloseable { void close(); }
```

订阅表是数组（按优先级、登记顺序），发送时不复制集合；发送期间的增删在发送结束后生效。

### 4.2 所有权和撤销

- 服务端新增 `ScriptOwner`（客户端已有同名类，抽成两端共用的一份放到 `internal/script/`）：订阅时取「当前正在执行的脚本实例」——宿主在调用脚本回调（`onAttach`、钩子、`@Update`、技能）时已经知道是谁，压栈即可，不需要 `StackWalker`；取不到时退回按调用栈找脚本类（同客户端现有做法）。
- 脚本实例摘掉（`detachInstance`）→ 关掉它名下的订阅、取消它的 `Job`；热重载只关被换掉的类登记的（沿用 `ScriptLibrary.stale`）。没改的脚本的订阅不动。
- 核心自己的订阅不归任何脚本，永不自动撤。

### 4.3 现有事件迁移（删掉旧入口）

| 旧 | 新 |
|---|---|
| `Skills.onUsed(id, l)` / `Skills.remove(id)` | `Skills.USED.on(l)` |
| `Damage.onDealt(id, l)` | `Damage.DEALT.on(l)`（`Hit` 和实际扣血合成一条记录） |
| `Holdings.onTransfer(id, l)` | `Holdings.TRANSFERRED.on(l)` |
| `Professions.onChanged(id, l)` | `Professions.CHANGED.on(l)` |
| `Properties.onChanged / onOwnerDied` | `Properties.CHANGED` / `Properties.OWNER_DIED` |
| `Targeting.onTargetChanged(id, l)` | `Targeting.TARGET_CHANGED.on(l)` |
| `ScriptEvents.onClient(频道, h)` | `ScriptEvents.client(频道)` 返回 `Signal<ClientEvent>`（玩家 + 数据） |
| `WorkDone` 的监听 | `WorkDone.SIGNAL` |
| `SupplyDemand.version(level)` / `Factions.version()` | 保留版本号（拉取用），另加 `SupplyDemand.changes(level)`、`Factions.CHANGED`（`coalesce`，刻末最多一次） |

不迁移的：`Targeting.onSighted`、`Reactions.onIdle`、修改点（`HookPoints`、`@Around("tree:...")`）——它们是「返回一个任务 / 改一个值」的决策钩子，不是事件；保持现状。

<a id="sec-6"></a>

## 5　存档与热重载

### 5.1 存什么

- **行为树里的协程节点不存档**：执行器的分支本来就不存档（命令、队列只在内存），协程节点跟着分支走。
- **调度器协程**可以选择存档：`@Coroutine(persist = true)` + `Coroutines.launch(owner, "稳定键", ...)`。存在拥有者那里：维度拥有的进维度的存档数据，NPC / 建筑 / 玩家拥有的进它们现有的脚本存档（`LorderaScripts` / 建筑存档）。
- 帧存：脚本 ID、方法签名、**形状哈希**（每个挂起点的活跃局部槽位和类型）、状态号、局部变量、挂起种类和剩余刻数（按拥有者时钟换算成相对值）。
- 可存档类型（字节码层编译期检查，`persist = true` 时某个挂起点有别的类型的活跃局部就报错并指出变量名）：基本类型、`String`、枚举、`UUID`、`BlockPos`、`Vec3`、`ResourceLocation`、`ItemStack`、`CompoundTag`、实体（存 UUID，读回时找不到就当协程失败）、`BuildingInstance`（存 ID）、`ServerLevel`（存维度键），以及这些组成的 `record`。
- 存档时正在 `await` 事件或后台结果的：读档后从这个挂起点重新等。

### 5.2 热重载和读档对不上

- 没改的脚本类在分代加载下还是同一个类，协程照常跑，什么都不做。
- 被换掉的脚本：可存档的协程先序列化，按新类的形状哈希对：一致就在新类上恢复；不一致按 `@Coroutine(onReload = RESTART | CANCEL)` 处理（默认 `CANCEL`，走 `finally`）。不可存档的直接取消。
- 读档时形状哈希对不上同理。

<a id="sec-7"></a>

## 6　和现有机制的关系（不另起一套）

| 现有 | 处理 |
|---|---|
| `Executor` / `Behaviors` / `Node` | 不改；协程节点是普通 `Behavior`，仲裁、部位、听令、`Tasks.swap` 深层改树、`TreeView` 快照都直接适用 |
| `TimeWheel` | 改成按时钟分轮（游戏刻 / NPC 时钟），协程和技能冷却共用 |
| `Gdyn.later` | 内部改为调度器任务，删掉自带队列 |
| `UpdateScheduler` / `@Update` | 不动（周期回调有 LOD、分区负责人等语义，用协程循环替代没有好处） |
| `Workers.deliver` / `Ticket` / `Async` | `await(future)` 直接用它 |
| 各监听表 | 统一成 `Signal`，见 §4.3 |
| `ScriptRewriter` / `Patches` | 共用一次源码解析做协程检查；`@Coroutine` 方法里照样可以写 `Step.mark`、被别的脚本 `@Before / @Around` 改写（源码改写先于字节码改写） |
| 组件、继承 | `@Coroutine` 方法可以写在组件和基类里，按方法所在的类改写，子类重写的方法各自改写 |

### 6.1 和 `@Before / @After / @Around / @Replace / @Remove` 一起用

顺序固定：先做源码改写（`ScriptRewriter`），再做协程的字节码改写。规则：

- **改写协程方法里的调用点**（`await(Tasks.follow(p))` 里的 `Tasks.follow`）：调用点变成 `Patches.site(...)`，参数照样只求值一次，`await` 仍在语句位置，没有影响。
- **改写整个协程方法**：方法体搬到 `名字$lordera` 时带上 `@Coroutine`，字节码改写作用在它上面。整方法钩子包的是「创建协程」这一下：`@Before` 在协程创建时跑一次（不是每次恢复都跑），`@After` 拿到协程节点，`@Around` / `@Replace` 可以换掉整个协程。
- **挂起函数本身不能当锚点**：`Co.await`、`sleep` 这些调用如果被包进 `Patches.site` 的 lambda，挂起点就跑进 lambda 里了，所以 `ScriptRewriter` 拒绝以它们为锚点，并报诊断。要改就改它的参数或者包它的那一行。
- **钩子处理方法不能挂起**：`@Before` 等处理方法是同步调用的，不能标 `@Coroutine`。需要在钩子里做长时间的事，就在里面 `Coroutines.launch`，或者返回一个协程节点交给执行器。

<a id="sec-8"></a>

## 7　性能

- 挂起中的行为树协程：每刻一次状态判断（`sleep` 一次比较，等子节点就是推进子节点）。
- 挂起中的调度器协程：只在时间轮或订阅表里，不进每刻循环。
- 帧对象每个协程一个，局部变量数组按最大活跃数一次分配；恢复不分配。
- `Signal.emit` 没人听时一次判断就返回；派生（`filter` / `map`）只在订阅时包装，发送时一层函数调用。
- `Cell.computed` 惰性、按版本，没人读不算。

<a id="sec-9"></a>

## 8　分批实现

1. `Co` / `@Coroutine` / `CoTransform` / `CoChecks` / `CoNode`，行为树协程跑通；单元测试（`test/model` 新增 `CoroutineCheck`：顺序、循环里挂起、`try/finally` 取消、`await` 子节点失败、局部变量跨挂起点、基本类型不装箱）。
2. `Signal` / `Cell` / 服务端 `ScriptOwner`，迁移 §4.3 的全部入口和调用方（内置脚本、运行目录脚本、创造附属外置脚本）。
3. `CoScheduler` / `Job` / `TimeWheel` 分时钟 / `Gdyn.later` 改写。
4. 存档与热重载迁移；客户端调度器。
5. 两份脚本 README 新增「协程」「事件与状态」两节（`cmp` 一致），示例 `run/gdynworld/server_scripts/demo/coroutine/`，`COLLABORATION.md` 交接。

每批跑 `compileJava compileGameScriptsJava inheritCheck clientSyncCheck`。

<a id="sec-10"></a>

## 9　请用户确认的点

1. 挂起调用只允许出现在语句位置（`await(x);` / `T v = await(x);`），不能嵌在表达式中间。换来的是字节码改写简单可靠。
2. 行为树里的协程不存档（跟执行器分支一致）；只有 `Coroutines.launch` 的、声明了 `persist` 的才存，局部变量限可存档类型。
3. 旧的字符串 ID 监听入口全部删掉，改成 `Signal` 字段，订阅归脚本实例、卸载自动撤。
4. `Gdyn.later` 的延时任务归调用它的脚本，脚本被摘掉时一起撤销。
5. 客户端协程放第 4 批（不存档）。

<a id="实现记录2026-12-17"></a>

<a id="sec-11"></a>

## 10　实现记录（2026-12-17）

- **只做字节码层，没有单独的 `CoChecks` 源码检查。** 规则换成「挂起点下面操作数栈为空」：`int v = await(x);`、静态方法实参 `Foo.bar(await(x))` 可以，
  `a() + await(x)`、实例方法实参 `obj.foo(await(x))` 报错。lambda、匿名类、普通方法里的挂起、构造器、`synchronized`、
  返回类型不是 `void` / `Node` / `Behavior`、`persist` 的限制都在 `CoTransform` 里报，带源码行号，进脚本诊断。类型由 ASM `SimpleVerifier`
  （类继承关系读类文件，不装类）推，活跃性自己做后向数据流。`ScriptCompiler.compile` 编完一批立刻改写。
- **合成方法** `名字$co$<描述符哈希>(CoFrame)`，另有 `$shape`（挂起点形状哈希）和 `$locals` 静态字段，存档、热重载按它们找新类上的方法。
- **两端隔离**：`CoFrame` 的当前帧、`CoTask` 的启动上下文是 `ThreadLocal`，服务端和客户端各一张任务表，单人游戏不串。
- **存档** `CoSaves`（主世界 `lordera_coroutines`）：实体拥有的在卸载时存、`EntityJoinLevelEvent` 唤醒；读档后等服务端脚本装好（每次重载末尾 `CoTask.scriptsReady`）再接着跑；
  形状对不上丢弃并记日志；存的实体或维度找不到时从挂起点抛 `CoFailed(fail.gdynworld.coroutine_lost)`。
- **入口**：`Coroutines.launch(脚本实例 | 实体 | 维度, [key], starter)`、`Coroutines.running`；客户端 `ClientCoroutines.launch`。
- **`Gdyn.later` 返回 `Job`**（`LaterJob`，走 `TimeWheel`），排它的脚本类被换掉、关服时撤；`Job extends AutoCloseable`，可以 `own(...)`。
- **监听入口**全部改成 `Signal` 字段：`Skills.USED`、`Damage.DEALT`（`Dealt(hit, dealt)`）、`Holdings.TRANSFERRED`、`Professions.CHANGED`、
  `Properties.CHANGED` / `OWNER_DIED`、`Targeting.TARGET_CHANGED`（`TargetChanged(mob, from, to)`）、`WorkDone.DONE`、`ScriptEvents.client(频道)`（`ClientEvent(player, data)`）；旧的按 ID 登记入口已删。
- **重载清理**：服务端每次重载 `Signals.purge` / `LaterJob.purge` / `CoTask.afterReload`（整套重载按「本库的类」，局部按 `stale`），摘挂载时 `engineCloseOwned`；
  客户端在 `ClientScripts.purge` 和整套 init 时 `CoTask.purgeClient` / `Signals.purge`，`ClientTickEvent.Post` 推进客户端协程。
- **ScriptRewriter**：`Co.*` 调用不能当锚点；整方法改写时 `@Coroutine` 跟着方法体搬到 `$lordera` 方法上。
- **验证**：`coroutineCheck`（ECJ 编真实源码 → 改写 → 装类 → 逐刻推进：循环、各类型跨挂起局部、`this`、`try/catch/finally`、取消只跑一次 finally、子行为失败、
  事件与超时、重新开始、嵌套、三类编译报错），`CoDriverCheck`、`inheritCheck`。游戏内（存读档、热迁移、客户端协程、专服）未验证。
