# 领主纪元 脚本

用 Java 写玩法：NPC、建筑的技能、钩子、交互、定时逻辑，以及改全局规则的规则脚本。脚本在**服务端**运行，玩家不用装任何东西。

目录：

1. 快速开始
2. 写代码的环境（IntelliJ）
3. 脚本：来源、ID、挂载、规则 / 维度脚本
4. 钩子（原版回调）和编译期改写
5. 技能 `@Effect`（含选择树、消耗、身体部位）
6. 交互（`@Effect(interact = true)`）
7. 定时逻辑 `@Update`
8. 任务：同目标即同任务、并发、命令
9. 建筑的界面：自定义条、住户光圈、住户显示
10. 工具类 `Gdyn` 和常用的东西
11. 失败原因
12. 给 LLM 的说明
13. 文字和语言文件
14. 出错、重载和性能
15. 示例
16. NPC 数据列（SoA）、死亡与复活

---

## 1. 快速开始

这个文件夹（`<游戏目录>/gdynworld/scripts/`）里的每个 `.java` 文件就是一个外置脚本。

1. 新建 `mine/Hello.java`：

   ```java
   package mine;                                  // 包名随意，和文件夹对应即可

   import com.gaodynasty.gdynworld.api.script.Effect;
   import com.gaodynasty.gdynworld.api.script.NpcScript;
   import com.gaodynasty.gdynworld.api.script.SkillTarget;
   import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

   public class Hello extends NpcScript {        // 脚本 ID = server:mine/Hello，显示名 = 类名 "Hello"
       @Effect(interval = 200)                    // 被动技能 "wave"：每 200 tick（10 秒）一次
       public void wave(SkillTarget t) {
           t.actor(GdynNpc.class).swing(net.minecraft.world.InteractionHand.MAIN_HAND);
       }
   }
   ```

2. 保存。大约 2 秒后服务端会自动编译加载（只重编改了的和受影响的脚本）。
3. 拿 **脚本法杖**（创造物品栏，需要管理员权限）**右键一个 NPC**，在左边列表点 `Hello` 加到右边，点「保存」。
4. 这个 NPC 每 10 秒挥一下手。

建筑脚本也一样，只是继承 `BuildingScript`，然后用脚本法杖**右键一座建筑**。脚本会挂到这种建筑的**类型**上，同类型的建筑都会运行它，每座建筑各有一份（各自的参数、冷却）。

## 2. 写代码的环境（IntelliJ）

用 IntelliJ IDEA 打开 领主纪元 主 Gradle 工程时，开发版脚本目录 `run/gdynworld/scripts/` 和核心内置脚本 `src/main/resources/lordera_scripts/` 会作为 `gameScripts` 源码集导入，有代码检查、补全和跳转。首次设置后重新加载 Gradle 项目。

- 游戏每次启动都会在外置目录里重新生成 `scripts.iml` 和 `.idea/`，依赖就是当前运行的游戏的全部 jar。
- 第一次打开时，如果提示选 SDK，选 **Java 21**。
- `out/`、`build/` 和以 `.` 开头的文件夹不会被当成脚本。

脚本用的东西大多在 `com.gaodynasty.gdynworld.api.script` 包里。

## 3. 脚本：来源、ID、挂载、规则 / 维度脚本

**来源和 ID**

| 来源 | 放在哪 | ID 例子 |
|---|---|---|
| 本体内置（`core`） | 模组 JAR 的 `lordera_scripts/`（源码） | `core:Builder`、`core:BuildingBasics` |
| 附属内置（附属的模组 ID） | 附属 JAR 的 `lordera_scripts/` | `lordera_combat:Conquest` |
| 服务器外置（`server`） | `<游戏目录>/gdynworld/scripts/` | `server:mine/Hello` |

脚本 ID = `来源:相对路径`，稳定、跨重载。显示名和语言键用类名（所有来源里类名不能重名）。

**继承决定挂到哪**

| 基类 | 挂在哪 | 说明 |
|---|---|---|
| `RuleScript` | 全服一份 | 改全局规则（「世界脚本」）。优先级最高，钩子和改写对所有 NPC / 建筑生效。数据列、阵营规则、默认玩法写在这里 |
| `DimensionScript` | 一个维度 | 这个维度里的规则，优先级在规则之下、建筑 / NPC 之上 |
| `BuildingScript` | 建筑（按类型） | 建筑的技能、交互、需求供给、界面 |
| `NpcScript` | NPC | NPC 的技能、钩子 |

**挂载实例**

- 每份挂载有**持久 ID**，自己存参数（`Param`）和状态（技能冷却），重载、入住、读档都不丢。脚本对象的普通字段重载后回到初始值。
- `@Script(defaultOn = true)`：默认启用。规则 / 维度脚本第一次出现时自动挂上一份；NPC / 建筑脚本自动挂到每个 NPC / 每座建筑上。被 OP 关掉以后不会再自动挂回来。默认是不启用。
- `@Script(multi = true)`：允许同一个宿主挂多份，技能用 `挂载ID:技能` 区分。默认单开（再挂一次还是原来那份）。
- **NPC 有两种状态**：在世界里是实体（`GdynNpc`）；住进建筑后没有实体，但它在**数据表**里的那一行还在（第 16 节），`@Update(state = DATA / BOTH)` 照样对它运行。

**生命周期方法**（不是原版回调的才用重写）：`onAttach` / `onDetach`（四种脚本都有）；建筑脚本还有 `onTick`、`onWorking`、`onBroken`、`canResidentEnter`、`onResidentEnter`、`onResidentLeave`、`residents`、`harassable`、`needs` / `provides` / `shareStorage`；NPC 脚本还有 `needs` / `provides` / `acceptsJob`；规则脚本还有 `prepareCommand`（第 8 节）、`keepRecord`（第 16 节）。

## 4. 钩子（原版回调）和编译期改写

一套操作词：`@Before`、`@After`、`@Replace`、`@Around`，加上只用于改写的 `@Remove`。

**挂原版 NPC 回调**：不用 `@Override`，直接在 NPC 脚本（或规则 / 维度脚本，对所有 NPC 生效）里写：

```java
@Before("hurt")                                    // 参数按 hurt(DamageSource, float) 匹配
void halve(GdynNpc npc, Args a) { a.set(1, a.<Float>get(1) * 0.5F); }       // 改参数；a.cancel(值) 跳过原版

@After("hurt")
boolean reflect(GdynNpc npc, Args a, boolean result) { ...; return result; } // 能改返回值

@Around("tick")
void slow(GdynNpc npc, Orig<Void> orig) { if (npc.tickCount % 2 == 0) orig.call(); }   // orig.call(新参数...) 换参数

@Replace("isPushable")
boolean never(GdynNpc npc, Args a) { return false; }                           // 不调原版
```

目前开放 380 个回调签名。下面列出最初开放的 40 个，随后增加的 340 个在 [原版回调注册表](../../../src/main/java/com/gaodynasty/gdynworld/internal/npc/NpcVanillaHooks.java) 和 [NPC 自有逻辑注册表](../../../src/main/java/com/gaodynasty/gdynworld/internal/npc/GdynNpc.java) 中按签名列出。

- 生命周期与交互包括 `tick`、`aiStep`、`die`、`remove`、`mobInteract` 和 `pickUpItem`。
- 伤害和目标包括 `hurt`、`actuallyHurt`、`heal`、`doHurtTarget`、`killedEntity`、`canAttack`、`canAttackType`、`setTarget`、`hasLineOfSight`、`causeFallDamage` 和 `knockback`。
- 移动与碰撞包括 `travel`、`move`、`jumpFromGround`、`push`、`isPushable`、`canBeCollidedWith`、`canCollideWith`、`canBeHitByProjectile`、`canTrample` 和 `canStandOnFluid`。
- 物品使用包括 `startUsingItem`、`stopUsingItem`、`completeUsingItem` 和 `releaseUsingItem`。
- 寻路、生成和拴绳包括 `checkSpawnRules`、`closeRangeLeashBehaviour`、`followLeashSpeed`、`getWalkTargetValue` 的两个重载、`handleLeashAtDistance`、`isPanicking`、`isPathFinding` 和 `shouldStayCloseToLeashHolder`。

重载用 `params` 区分，例如 `@Before(value = "getWalkTargetValue", params = BlockPos.class)`。新增回调沿用 `GdynNpc` 的注册和覆写模板。未绑定时直接沿用对应实现。

火焰免疫和牵引是可直接覆盖的判定。例如下面的脚本让 NPC 免疫火焰，并拒绝玩家给它拴绳。

```java
@Replace("fireImmune")
boolean ignoreFire(GdynNpc npc, Args args) {
    return true;
}

@Replace("canBeLeashed")
boolean rejectLeash(GdynNpc npc, Args args) {
    return false;
}
```

**改写别的脚本（编译期）**：目标写 `脚本ID#方法`，用 `at` 定位：

```java
@Around(value = "core:Move#move", at = @At(step = "lordera:move/plan"))      // 别的脚本用 Step.mark("id", 值) 声明的步骤
Path swim(GdynNpc npc, Orig<Path> orig) { return Paths.withSwim(orig.call()); }

@Before(value = "core:Move#move", at = @At(call = "Tasks.follow(Path)"))   // 方法里的调用点（同样的调用多次时用 ordinal）
void tag(GdynNpc npc, Args a) { ... }

@After("core:Move#idle")                                                     // 不写 at：整个方法
void after(GdynNpc npc, Args a) { ... }

@Remove(value = "core:Move#move", at = @At(call = "Fx.play(GdynNpc,String)"))   // 去掉一条独立语句（连参数求值）
boolean quietAtNight(GdynNpc npc) { return npc.level().isNight(); }                 // void = 一直去掉；boolean = true 才去掉
```

- 编译前引擎解析所有脚本，把目标里的这些位置换成「有绑定才走改写链」的调用，参数照原顺序只求值一次。改写后的目标仍是普通 Java 方法。
- 改写方挂着（启用）才生效；启停、挂卸不重编。规则 / 维度脚本的改写对所有宿主生效，NPC / 建筑脚本的只对它挂着的那个。
- 锚点找不到、有歧义、接收者是复杂表达式（只支持类型名、变量、this）、嵌套锚点：报错给改写方，这个改写不生效。
- **行为树节点**：带稳定 ID 的节点（`Nodes.id("lordera:move/path", ...)`）可以用 `@Around("tree:lordera:move/path") Node x(GdynNpc npc, Orig<Node> orig)` 包装。

**怎么运行（函数池）**：和原版 NPC 回调一样管理。每个改写点（调用点、命名步骤、整个方法、行为树节点）在改写时拿一个编号，直接写进生成的代码；宿主在挂载、启停、卸载、重载时把改写方法按编号绑成链，每一环绑着自己那份脚本实例（多开就是多环，停掉一份只少一环）。运行到点上只按编号取链，空链直接走原逻辑，不查脚本开没开。没人声明要改的点不会被改写。

**推荐的修改点（修改钩子）**：编译期改写哪里都能改，但改到别人代码中间不好懂。核心和脚本可以留一个空壳标识，告诉别人「最好在这里改」：行为树用 `Nodes.id("ID", 节点)`，脚本里的一步用 `Step.mark("ID", 值)`，再用 `HookPoints.declare("ID", "说明的语言键")` 登记，`HookPoints.all()` 能列出来。核心现在留了：

| ID | 用途 |
|---|---|
| `lordera:combat/utility` | 战斗选招（`UtilitySelector`）：`withCandidate` 加评分候选，`withOverride` 强制选招 |
| `lordera:move/path` | 移动命令的寻路节点：包装或换掉走法 |


**优先级**（钩子和改写共用）：宿主种类（规则 > 维度 > 建筑 / NPC）→ 来源（外置 > 附属 > 本体）→ 注解 `priority` → 挂载顺序。高的在外层；同一位置的 `@Replace` 只取最高的。

## 5. 技能 `@Effect`

NPC、建筑、规则脚本的技能都用 `@Effect`。技能显示在单位面板右边的技能栏里，冷却画在按钮上。

- **主动技能**：点按钮，或者按技能键（默认 **Z X C V T G** 对应第 1～6 个）。
- **被动技能**（`interval > 0`）：到点自己触发，按钮上显示离下次触发还有多久。

### 一次提交怎么走：参数一步步过筛

技能的全部参数都在一个 `SkillTarget` 里：**参与者**（框选的发动者）、**被选参数**（各节点选的东西），每个人执行时还有**执行者**（`target.actor(...)`）。
选择的过程就是每个节点接一波参数、筛一波、告诉能不能往下走：

```
框选的完整名单（框选顺序）= 参与者参数
  → 根节点：先筛掉不同阵营、没这个技能的（剩下的是分母），再筛掉冷却中、消耗不够、不满足条件的（剩下的是分子），
           返回 Usable（按钮上的「能放 / 选中」）。筛掉的只是从参数里去掉，还没发动，外面感觉不到
  → 子节点：选参数（目标、模式、选项……），各自筛、各自报能不能用，选完确认
  → 服务端按最新状态重跑一遍
  → 调一次 cast(SkillTarget)：没被筛掉的参与者「可能」发动（cast 可以有自己的逻辑）。默认整批一个共享任务，
     每个人走到施法距离内执行 task(SkillTarget)；放出来那一刻才扣他自己的消耗、进冷却
```

这就是把别的游戏「选技能、选目标」的过程抽象成了参数和筛选，所以每一步都能改。

根节点筛完没人时，`cast` 收到空名单直接返回：不建任务、不扣消耗、不进冷却。

### 方法形式（简单技能）

```java
@Effect(interval = 100, when = "isHurt")       // 被动：每 5 秒，受伤时回 1 血
public void regen(SkillTarget t) {
    t.actor(GdynNpc.class).heal(1.0F);
}

Usable isHurt(GdynNpc npc) {
    return Usable.when(npc.getHealth() < npc.getMaxHealth(), "");
}
```

- 技能 id 是**方法名**。
- 参数只有一个 `SkillTarget`：执行者是 `t.actor(GdynNpc.class)`（建筑脚本是 `t.actor(BuildingInstance.class)`），目标和别的参数也在里面。`when` 方法收的是技能所在的对象（根节点的筛选条件）。
- 方法是**每个执行者**做的事（整批的派法用默认）。返回 `void`：放出来那一刻生效；返回 `NpcTask`：要做一会儿才算放完，见「冷却什么时候开始」。

### 内部类形式（有自己状态的技能）

```java
@Effect(cooldown = 600, costs = @Cost(column = "lordera_combat:mana", amount = 30))
public static class LastStand extends Skill<GdynNpc> {
    @Override
    public SelectionSpec selection() {
        return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                Usable.when(npc.getHealth() < 10.0F, "effect.Regeneration.LastStand.reason"));
    }
    @Override public NpcTask task(SkillTarget t) { /* 每个人做什么：t.actor(GdynNpc.class) */ return null; }
}
```

- 技能 id 是**类名**。类继承 `Skill<GdynNpc>` 或 `Skill<BuildingInstance>`。每次挂载一个技能对象，字段各算各的。
- 可以重写的方法：

  | 方法 | 作用 |
  |---|---|
  | `cast(target)` | **整批**：怎么派人（默认整批一个共享任务），见「整批发动 `Casters`」 |
  | `selection()` 的 `check` / `apply` | **根节点**和每个节点：判断能不能往下走、执行自己的逻辑（默认剔掉放不了的人），见「根节点」 |
  | `task(target)` | 每个执行者做什么（`target.actor(...)` 是他）：马上生效的直接做、返回 null；要做一会儿的返回任务 |
  | `selection()` 的 `ownerCheck(...)` | 单个技能拥有者是否可用（按钮亮 / 灰 / 隐藏） |
  | `selection()` | 参数选择树，见「参数选择树」 |
  | `llm(owner, target)` | 给 LLM 的说明（见第 12 节） |

- 构造器里也可以用 `cooldown()`、`cost(列, 数量)`、`body(部位…)`、`interval()`、`target()`、`range()`、`color()`、`modes()`、`reticle()`、`castFx()` 设置参数（覆盖注解）。
- 在脚本里用 `skill(LastStand.class)` 拿到技能对象，可以调用 `resetCooldown()`、`cooldownLeft()`、`isReady()`（比如击杀后重置冷却）。

### 整批发动 `Casters`

框选十个人放同一个技能，服务端只调**一次** `cast`，经根节点筛选的参与者放在 `target` 里，可用 `target.participants(GdynNpc.class)` 按框选顺序取得。默认把整批放进一个共享任务；要别的派法就重写：

```java
// 只派离目标最近的一个人
@Override
public void cast(SkillTarget target) {
    var casters = target.participants(GdynNpc.class);
    GdynNpc one = casters.nearest(target.currentPos());
    if (one != null) casters.together(List.of(one));
}

// 挖掘：玩家点了一个正在挖的工地就加入它；否则这个方块已经有工地就加入，没有就新建
@Override
public void cast(SkillTarget target) {
    var casters = target.participants(GdynNpc.class);
    UUID site = target.args().has("site") ? target.args().task("site") : null;     // Select.task("site")
    BlockPos at = BlockPos.containing(target.args().point("at"));
    if (site == null) site = casters.findTask("mylib:dig", at);
    if (site == null) site = casters.newTask("mylib:dig", at, npc -> Tasks.of(...));
    casters.join(site, casters.all());
}

// 还想要默认的行为：
super.cast(target);
```

| `Casters` 的方法 | 作用 |
|---|---|
| `all()` / `size()` / `isEmpty()` / `first()` / `nearest(pos)` | 发动者 |
| `target()` / `command()` | 这次的参数、命令（入队方式、修饰、批次） |
| `hasSkill(actor)` | 这个人自己会不会（根节点可以把不会的人也放进来） |
| `together()` / `together(组)` / `together(组, 参数)` | 一组人一个共享任务（每人走到施法距离内各自放）。分几次调就分几组 |
| `findTask(种类, 身份)` | 查一个还有效的任务，没有返回 null |
| `newTask(种类, 身份, 每人的行为)` | 新建任务，返回 ID |
| `join(任务ID, 组)` | 按这次命令的入队方式加入；任务还在不在、资格、人满没满，轮到时再查 |

- **复用不复用同目标的任务由 `cast` 决定**，内核不会按任务键自动合并。
- 建筑发动的技能不会走、不加入任务：`together` 就是每座建筑当场放。
- 无目标、不排队、不用走过去的技能（原来的「瞬发」）是**零资源的并发任务**：不打断手上的事；放出来要用身体部位时再按部位仲裁（见第 8 节「身体部位」）。

### 注解就是系统帮你写选择树

`@Effect` 里和选择、权限有关的字段不直接写死在内核里，而是生成选择树（`Skill.tree()` = 你在 `selection()` 写的 + 注解生成的），内核只读这棵树：

- `target`（单位、点、建筑）和 `where`：树里没有节点时生成一个隐式目标节点。客户端照常单目标瞄准（范围、准星、模式不变），服务端按这个节点复核目标。

所以想改逻辑就改选择树：自己写 `selection()`，或者编译期改写它。

### 根节点：谁是发动者

根节点**只有一个函数**：收到完整选区（参与者参数，框选顺序），一边筛一边返回 `Usable`。默认的 `SelectionSpec.filter`：

1. 筛掉不同阵营（OP 不算）、没有这个技能的，剩下的是**分母**；
2. 再筛掉冷却中、消耗不够、`ownerCheck` 不过的，剩下的是**分子**；
3. 分母 0：按钮**不显示**；分子 0：**变灰**，写第一个人的原因；其余**能用**。按钮上的「能放 / 选中」就是分子 / 分母。

筛掉只是从参数里去掉。预览时是副本，外面感觉不到；正式提交时剩下的参与者传给子节点，最后进 `cast`（「可能」发动，`cast` 可以有自己的逻辑）。
按钮预览和正式提交是同一个函数。要换就整个换掉，可以先调默认的再加自己的规则：

```java
// 至少两个人能放才行
return SelectionSpec.root(s -> {
    Usable u = SelectionSpec.filter(s);
    return u.isReady() && s.casters().size() < 2 ? Usable.disabled("fail.mymod.need_two") : u;
}).then(Select.point("where"));

// 三个人里只要有一个能放，玩家能指挥的人一起放（不会的人借用会的人那份技能，不扣消耗）
return SelectionSpec.root(s -> {
    boolean any = s.casters().stream().anyMatch(c -> s.hasSkill(c) && s.admit(c).isReady());
    s.casters().removeIf(c -> !s.canCommand(c));
    int n = s.casters().size();
    return any && n > 0 ? Usable.ready().withCounts(n, n) : Usable.disabled("gui.gdynworld.skill.unavailable");
}).then(Select.point("where"));
```

手写的根节点用这些读参与者：`s.casters()`（要筛的名单，直接删）、`s.sameFaction(人)`、`s.hasSkill(人)`、`s.admit(人)`（内核按最新状态算的「这个人自己能不能放」：冷却、消耗、`ownerCheck`，正式提交时还有距离和 `where`）、`s.canCommand(人)`。

子节点也一样：每个节点接一波参数、筛一波、告诉能不能往下走。节点上的 `check(s -> Usable)` 判断能不能往下走（不行就拒绝整次请求），`apply(s -> ...)` 改参数（剔人、改值、换目标）。

各节点共用同一个 `Selecting`，前一个节点用 `s.set(id, values)` 修改的值，后一个节点可用 `s.args()` 读到。最终节点值会交给 `cast` 的 `target.args()`。节点里可用 `s.player()` 或 `s.args().player()` 读取服务端提供的发令玩家，`cast` 里用 `target.args().player()`。没有玩家来源的调用（例如自动调度自行构造目标）得到 `null`。

```java
// 子节点也能改：选了点以后只派离它最近的 3 个
return SelectionSpec.root().then(Select.point("at").apply(s -> s.keepNearest(3, s.point("at"))));
```

- 剔除不一定放在根节点，放在任意子节点的 `apply` 或者 `cast` 里都行。
- 客户端可以把整片选区发上来；服务端按最新状态重跑所有节点，谁能放全由根节点（默认按 `viewers` 筛，见下）和 `cast` 决定，内核不在树外另外筛。
- 没有发动者时不调 `cast`：不建任务、不扣消耗、不进冷却。

### 直接调用效果 `Effects`

选择树只管玩家提交。调度器、任务里套任务、世界脚本直接调用效果，带好参数，不走选择树、不查阵营权限，也不开放到网络：

```java
NpcTask t = Effects.task(npc, "Smith.Forge", SkillTarget.none(npc.position()), false);   // false：不查冷却和消耗、不扣
if (t != null) npc.runConcurrent(t, Autonomy.WORK);
String why = Effects.cast(level, forge, "Forge.Smelt", SkillTarget.none(center), true);   // 建筑当场放；true：照常查冷却和消耗
```

### 参数选择树

简单节点可以直接链式添加。例如 `SelectionSpec.root().points("from", "to").value("height")` 会按顺序选择两个点，再填写高度。单节点简写有 `.point(id)`、`.units(id)`、`.building(id)`、`.value(id)` 和 `.task(id, taskKind)`。

需要条件的节点可以先配置好，再用 `.then(...)` 按顺序加入，也可以原样放进模式分支。

```java
return SelectionSpec.root().then(Select.mode("mode")
        .branch("enemy", Select.enemyUnits("targets").healthAbove(10).between(1, 5).unique())
        .branch("ally", Select.alliedUnits("targets").healthBelow(10).exactly(3).unique()));
```

`enemyUnits` 和 `alliedUnits` 已包含存活检查。`between(1, 5)` 表示选满 1 个就能确认，最多选 5 个。`between(0, 5)` 允许跳过。

```java
@Override
public SelectionSpec selection() {
    return SelectionSpec.root().recheckOnChange().then(Select.mode("mode")
        .branch("enemy", Select.units("targets").alive().enemies().healthAbove(10).exactly(5).unique())
        .branch("ally",  Select.units("targets").alive().allies().healthBelow(10).exactly(3).unique()));
}
```

- 参数从根下的子节点开始，按顺序一个个选；模式节点可以分支。条件写在节点上，自定义条件用 `.where("方法名")`（只能服务端判断，客户端选的时候会问服务端）。
- 选的过程中不算冷却、不扣东西；确认后才提交。`recheckOnChange()`：选的途中状态会变（目标血量、存活）时重验已选的。
- 放的时候从 `target.args()` 取：`args().entities("targets")`、`args().is("mode", "enemy")`。
- `@Effect(target = ...)` 是只有一个节点的树的简写，`@Effect(where = "方法名")` 是那个节点的自定义条件。

| 返回 | 意思 |
|---|---|
| `Usable.ready()` | 能用 |
| `Usable.disabled("语言键")` | 不能用：按钮变灰，鼠标指着、点了都会说这个原因 |
| `Usable.hidden()` | 按钮根本不显示（比如没学会、不是这个职业） |
| `Usable.when(条件, "语言键")` | 条件成立就 ready，否则 disabled |

根节点通过 `admit(...)` 读取拥有者条件、冷却和消耗。`ownerCheck(...)` 只写这个技能额外的拥有者条件。

### 选目标（瞄准）

```java
@Effect(target = TargetType.UNIT, range = 6, cooldown = 200, color = 0xFF34C759)
public void heal(SkillTarget target) {
    target.entity().heal(6.0F);
}
```

- 光标变成准星，有施法距离的技能在施法者脚下画一圈范围。**左键**选，**右键 / Esc** 取消，取消什么都不扣。
- 按住 Shift 或开着多步模式时，放完不退出瞄准，可以连着点（每一下都排进队列）。

| `target` | 玩家要点 | `SkillTarget` 里有 |
|---|---|---|
| `NONE`（默认） | 不用点，按了就放 | `pos` = 自己的位置 |
| `POINT` | 地上一个点 | `pos` |
| `UNIT` | 一个单位 | `entity`、`pos` |
| `BUILDING` | 一座建筑 | `building`、`pos` = 入口 |
| `BUILDING_OR_POINT` | 建筑或者地点 | 点建筑时有 `building`（`pos` = 入口），否则只有 `pos` |
| `CHUNK` | 一个区块 | `chunk`、`pos` = 区块中心 |

`target.currentPos()` 是目标现在的位置（单位会动），`target.valid()` 判断目标还在不在。

### 冷却：上限是属性，进度默认由内核计时

冷却分两个值：**冷却上限**（技能属性 `lordera:cooldown`，`@Effect(cooldown = 300)` 填它的基础值）和**已经冷却了多少**。一轮开始时取上限当时的有效值，修饰从下一轮起生效。已经冷却了多少默认由内核的时间轮计时（每刻 +1），**不重写 `cooled()` 就不会调用它**。要按别的东西攒就重写：

```java
@Effect(cooldown = 300)                      // 上限 300
public static class Execute extends Skill<GdynNpc> {
    @Override protected double cooled() {
        return killsThisRound() * 100;          // 发动者自己击杀 3 次就好了
    }
}
```

- `elapsedTicks()`：这一轮过了多少刻；`killsThisRound()`：这一轮里发动者自己的击杀数；`addCooldownProgress(量)`：脚本自己加进度（事件冷却）；`cooldownProgress()`：脚本攒的进度（不含时间）。
- **规则自己写**：重写 `onKill(被击杀的)`（这一轮里发动者自己击杀时调用），按目标推进；别的事件在脚本自己的回调里调 `addCooldownProgress`。

```java
@Effect(cooldown = 300)
public static class Execute extends Skill<GdynNpc> {
    @Override protected double cooled() { return cooldownProgress(); }   // 只按攒的进度，不按时间
    @Override protected void onKill(LivingEntity victim) {
        if (victim.getMaxHealth() >= 100) addCooldownProgress(100);       // 只有 Boss 推进 100，3 次好
    }
}
```
- 按钮：计时冷却写剩余秒数，自定义冷却写进度。冷却状态存在挂载实例里，跨重载、读档。

### 技能属性：射程、冷却上限和脚本自己的数

每个技能实例有自己的属性（`skill.attributes()`）：基础值加来源独立的修饰（算法和原版属性一样），有效值只在变了时重算。存储是 SoA（每个属性一列，技能实例按槽位取，摘掉时槽位放回）。`@Effect(range = 8)` 填射程的基础值；选择节点没写 `.within(...)` 时，**不走过去的技能**（`walkTo = false`）默认按射程筛，走过去的技能射程外的目标照样能选（先走过去再放）。一个技能要用几处范围时，多的几处也存成属性（自己的 ID），外部修饰照样生效。

```java
for (Skill<?> s : Skills.withTag(ally, "attack")) {      // 光环：附近友方的攻击类技能射程 ×2
    s.attributes().modify(SkillAttributes.RANGE, "mymod:aura", AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0);
}
// 离开范围：s.attributes().removeSource("mymod:aura")，别的来源和基础值都留着
```

### 冷却什么时候开始

**冷却和消耗只在技能真正生效那一刻、从放的那个人自己那份扣**：

- 目标在 `range` 之外：先走过去（只占腿），到了再检查一遍，才放、才扣。走不到就失败，什么都不扣。
- 返回 `NpcTask` 的（或重写了 `task` 的）：这个任务**成功结束**时才扣；半路被打断、失败都不扣。
- 根节点放进来、自己不会这个技能的人不扣。

### 消耗 `costs`

三种来源：NPC 的数据列（第 7 节「数据列」，由规则脚本或附属模组注册，内核没有法力、饱食度这些属性）、发动者的物品（NPC 背包 / 建筑仓储）、建筑库存。全部够才能放，生效时一起扣：

```java
@Effect(costs = { @Cost(column = "lordera_combat:mana", amount = 30), @Cost(item = "minecraft:fire_charge", amount = 1) })
@Effect(costs = @Cost(stock = "item:minecraft:coal", amount = 4))   // 建筑技能：扣建筑库存
```

构造器里也可以用 `cost(列, 数量)`、`costItem(物品, 数量)`、`costStock(资源, 数量)`。

没装注册这一列的附属时，技能显示「需要的数值没有注册」，不能放。

### 模式（像传参）

```java
@Effect(target = TargetType.POINT, cooldown = 100, modes = {"return", "stay"})
```

- 瞄准时按 **←/→** 切换，第一个是默认的，每个技能记住你上次用的。`target.isMode("return")` 读。
- 显示的名字是语言键 `effect.<脚本名>.<技能id>.mode.<模式id>`。

### 放出来时、瞄准时的效果

- 生效时播 `castFx`（默认 `Fx.CAST`），写 `castFx = ""` 就不播；瞄准的准星是 `reticle`。都来自效果库（第 10 节）。

### 参数一览

| 参数 | 默认 | 说明 |
|---|---|---|
| `interval` | 0 | 大于 0 是**被动技能**，每隔这么多 tick 自己触发；0 是主动技能 |
| `cooldown` | 0 | 冷却上限的基础值（技能属性 `lordera:cooldown`；计时冷却就是刻数） |
| `costs` | {} | 消耗（`@Cost(column / item / stock, amount)`），生效时才一起扣 |
| `button` | true | 显示在技能栏；基础命令写 false |
| `body` | 手 + 腿 | 放出来时占的身体部位（`"lordera:hands"`、`"lordera:legs"`，附属可注册更多）；`{}` = 零资源，和别的事同时做 |
| `target` | `NONE` | 要选什么目标（见上表） |
| `range` | 0 | 施法距离（格），超出就先走过去；0 = 不限 |
| `where` | "" | 目标的自定义条件（脚本里的方法名，参数是所属者和候选，返回 `Usable`） |
| `color` | 0 | 技能颜色（ARGB）；0 = 默认紫色 |
| `modes` | {} | 技能的模式 |
| `llm` | "" | 给 LLM 看的说明（第 12 节） |
| `when` | "" | 方法形式：能不能点的方法名（参数是所属者，返回 `Usable`） |
| `reticle` / `castFx` | 见上 | 准星、生效效果 |
| `manual` | false | 被动技能也能手动点 |
| `walkTo` | true | 目标在射程外先走过去；false 时射程外的目标选不了 |
| `urgency` | `NORMAL` | 被动技能自动触发、返回任务时有多急（见「自主决策」） |
| `whileObeying` | false | 听令（H）时也自动触发 |
| `interact` | false | 交互技能（第 6 节） |

### 谁能放（阵营）

谁能放全由选择树和 `cast` 决定，内核不另外按阵营剔除。默认根节点只留「玩家对它是自己这一方或无主」的发动者（OP 算自己人），按钮预览和提交用同一套。要放宽就在根节点写 `viewers(...)`，更细的规则（比如要至少两个人）写在自定义根节点 `SelectionSpec.root(s -> ...)` 里：

```java
@Override public SelectionSpec selection() {
    return SelectionSpec.root().viewers(Relation.SELF, Relation.ALLY, Relation.NONE);   // 盟友也能让它放：呼叫增援
}
@Override public SelectionSpec selection() {
    return SelectionSpec.root().viewers(Relation.values()).then(Select.units("target"));   // 谁都能点：招降
}
```

| 关系 `Relation` | 什么时候 |
|---|---|
| `SELF` | 同一方（同阵营；没阵营时是同一个主人） |
| `ALLY` | 结盟的阵营 |
| `NEUTRAL` | 中立阵营；两个无阵营的 NPC 之间也是中立 |
| `HOSTILE` | 敌对。两个不同的阵营**默认就是敌对** |
| `NONE` | 无阵营：有一边不属于任何人（无主的建筑、无主 NPC）。无阵营 ≠ 中立阵营 |

阵营关系由 OP 设：`/gdyn faction relation red blue ally`（`ally` / `neutral` / `hostile`）。

## 6. 交互 `@Effect(interact = true)`（建筑脚本、NPC 脚本）

交互**就是提供者（建筑或 NPC）的技能**，写法和别的技能完全一样。区别只在表现上：普通技能是「点技能、再选目标」，交互是「先选好 NPC、再点提供它的建筑或 NPC」，
玩家看上去更自然。逻辑上一样：**选中的 NPC 是发动者**（`target.participants(GdynNpc.class)`），被点的建筑或 NPC 是**提供技能的一方**，
也是目标（`target.building()` / `target.entity()`）。

- 选中单位后**右键建筑**执行默认交互；**按住右键约 0.3 秒**弹出全部交互（建筑或 NPC 都行），用不了的变灰并说原因。
- 方法形式 `NpcTask name(SkillTarget target)`（执行者是 `target.actor(GdynNpc.class)`），和别的技能一样；类形式 `Skill<BuildingInstance>`（NPC 提供的是 `Skill<GdynNpc>`，泛型是技能的拥有者），重写 `task` / `cast`。选中的 NPC 是参与者，因为任务树就分发给参与者。
- `when` 和根节点的 `ownerCheck` 判断的是**提供者**（建筑或 NPC），`viewers(...)` 看玩家和提供者的关系。
- 默认 `cast`：同一个提供者、同一个交互和选项已有任务就加入（这一批人和之前去的人一起，每人做自己那份），没有就新建。
  要别的分法重写 `cast(SkillTarget)`，用 `Casters` 自己分组、建任务。交互能排队，轮到时再查一遍提供者的条件。
- 执行者用提供者那份技能，不扣执行者的消耗。

```java
@Effect(interact = true, isDefault = true, when = "hasRedstone", color = 0xFFFF453A)
public NpcTask collect(SkillTarget target) {
    return Tasks.visit(target.building(), "withdrawing",
            (n, storage) -> Tasks.withdraw(n, storage, stack -> stack.is(Items.REDSTONE), 64));
}
Usable hasRedstone(BuildingInstance b) { ... }   // 判断提供者
```

- `isDefault`：排在前面（直接右键建筑就是它）；`order`：菜单里的顺序。
- **菜单里分成几项**（比如按职位）：选择树里放一个选项节点，选项由脚本按提供者给出；选的选项是这个节点的参数：

```java
@Effect(interact = true)
public static class Hire extends Skill<BuildingInstance> {
    @Override public SelectionSpec selection() {
        return SelectionSpec.root().then(Select.option("job").from(Hire::jobs));
    }
    static List<Select.Option> jobs(BuildingInstance b) {
        return List.of(Select.Option.of("smith", "job.mymod.smith").detail("1/2"),
                       Select.Option.of("guard", "job.mymod.guard").disabled("fail.mymod.no_room"));
    }
    @Override public NpcTask task(SkillTarget t) {
        String job = t.args().string("job"); ...
    }
}
```

  执行前服务端按最新的选项复核（不存在或灰掉的不执行）。
- NPC 脚本也能写交互（比如商人 NPC 的「交易」）：长按那个 NPC 弹出菜单，选中的别的 NPC 去执行，`target.entity()` 是那个商人。
- 只有**正在运作**的建筑才有脚本交互。
- 占领、袭扰不在内核里，由战斗附属的内置脚本提供。

建筑脚本可以改：

```java
@Override public Use residents(BuildingInstance b) { return Use.ANYONE; }   // 谁都能住（中立旅馆）
@Override public boolean harassable(BuildingInstance b) { return false; }  // 不能被袭扰
```

## 7. 定时逻辑 `@Update`

交给脚本管理器调度的定时逻辑：每隔 `interval` tick 调用一次，不同实例自动错开，不会都挤在同一刻。

```java
@Update(interval = 20)                                // 每秒，每个 NPC 各一次
public void tick(GdynNpc npc) { ... }

@Update(interval = 40, region = 4)                    // 每 2 秒；每 4×4 区块一片只有一个负责人，拿到这一片所有挂了这个脚本的
public void area(List<GdynNpc> group) { ... }

@Update(interval = 200, state = Update.State.BOTH)    // 住在建筑里的（数据状态）也算
public void slowRegen(NpcData npc) { npc.setHealth(npc.health() + 1); }
```

| 参数 | 默认 | 说明 |
|---|---|---|
| `interval` | 20 | 间隔（tick） |
| `region` | 0 | 区域大小（区块边长）。0 = 每个各跑各的；大于 0 时，同一片 N×N 区块只叫一个负责人，方法参数变成 `List<...>`，拿到这一片的全部成员 |
| `when` | "" | 条件方法名（参数和单个元素一样，返回 boolean），不满足的跳过 |
| `nearPlayers` | 0 | 这么多格内没有玩家就休眠，不运行；0 = 不管有没有人 |
| `state` | `ENTITY` | NPC 脚本：`ENTITY` 只对世界里的实体；`DATA` 只对住在建筑里的；`BOTH` 两种都要 |
| `whileWorking` | false | 建筑脚本：只在建筑运作时运行 |

方法参数：

| 脚本 | `state` | 参数（有 `region` 时是 `List<…>`） |
|---|---|---|
| NPC | `ENTITY` | `GdynNpc` |
| NPC | `DATA` / `BOTH` | `NpcData` |
| 建筑 | （忽略） | `BuildingInstance` |

**`NpcData`** 是「一个 NPC，不管它是实体还是住在建筑里的数据」：

- `health()` / `setHealth()`、`attribute(原版属性)`、`uuid()`、`position()`：两种状态都能读写。
- `persistentData()`：会存档的自定义数据，两种状态是同一份。
- `isEntity()` / `entity()`：是不是实体，是的话拿到 `GdynNpc`。
- `home()` / `tag()`：住在哪座建筑、它的存档数据（是实体时为 null）。

住户用的脚本对象在它住着期间保留，字段在这期间也保留。

### 数据列（饱食度、法力这类属性）

内核只有生命值。饱食度、士气、法力等由规则脚本或附属模组**注册成数据列**，所有 NPC 一列一个数组（按 UUID 定位到行），在场、入住、存档都是同一行：

```java
// 规则脚本里注册（静态字段，加载时注册一次）
static final Column.Floats MANA = NpcData.floatColumn("lordera_combat:mana", 100F,
        ColumnSpec.of().persistent().syncToClient().display("mana", 0xFF5AA0FF, 100F, "stat.lordera_combat.mana"));

MANA.get(npc);  MANA.set(npc, 50F);  MANA.get(uuid);     // 按 NPC 或 UUID 读写
MANA.forEachRow((row, v) -> ...);                         // 整列扫（定时恢复这类批量逻辑）
```

- `persistent()` 存档；`syncToClient()` 同步到客户端；`display(...)` 显示在单位面板上（图标、颜色、上限、语言键）。
- 技能的 `costs` 扣的就是这些列。原版属性（`Attribute`）走原版结算，`NpcData.attribute(...)` 在入住时也能读。

## 自主决策 `Autonomy` 和「听令」（H）

NPC 自己会做的事（调度派的活、被打了还手、看见敌人去打、被动技能返回的任务、脚本提出的事）都在**一条优先级**上比，
和玩家的命令放在一起看（参照 RimWorld 的「征召」和工作优先级）：

| 优先级 | 是什么 |
|---|---|
| `CRITICAL` 20 | 十万火急：自救、饿得快死了。**连玩家的命令都能打断**，被打断的命令放回队首，做完接着做 |
| `ORDER` 15 | 玩家的命令 |
| 12 | 被打了还手 |
| `HIGH` 10 | 工地等料、快饿了 |
| 6 | 闲着看见敌人去打 |
| `NORMAL` 5 | 一般的调度活、修建筑、被动技能默认 |
| `LOW` 1 | 有空再说 |

新的事**比手上的更急**才换；手上是玩家命令时，只有比命令还急的才行。调度派的活不会打断玩家命令。

**听令（按 H 或点按钮，开关）**：NPC 只做玩家的命令，上面这些自主的事一概不做——不领调度活、不自动打人（被打也不还手）、
被动技能不自动放、不自救、不自己吃东西。军队就该这样：不会突然跑回村里搬砖。听令的 NPC 头顶菱形上多一道金色人字，闲着时稍微蹲着。

脚本怎么控制：

```java
// 1. 原地自救：快死时自动放，十万火急——在做玩家命令也先救自己（听令时不会）
@Effect(auto = true, urgency = Urgency.CRITICAL)
public class SelfRescue extends Skill<GdynNpc> {
    @Override public double utility(GdynNpc npc) {
        return npc.getHealth() < 4 ? 4 - npc.getHealth() : 0;
    }
    @Override public NpcTask task(SkillTarget t) {                             // 原地包扎 3 秒，然后回 6 点血
        return Tasks.of(Tasks.waitTicks("bandaging", 60), Tasks.run("bandaging", n -> n.heal(6)));
    }
}

// 2. 天赋：听令时也生效
@Effect(interval = 100, when = "isHurt", whileObeying = true)
public void regen(SkillTarget t) { t.actor(GdynNpc.class).heal(1); }

// 3. 不接某些调度的活：卫兵不搬东西
@Override
public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) { return channel != Channel.HAUL; }

// 4. 自己提出要做一件事（比如 @Update 里发现着火了就跑）
Autonomy.propose(npc, Urgency.HIGH, Tasks.moveTo(安全的地方));
```

- 被动技能**不返回任务**（马上生效的）就只是一个效果，不用和别的事比；但听令时照样不自动放，除非 `whileObeying = true`。
- `Autonomy.obeying(npc)` 查是否在听令，`Autonomy.busy(npc)` 查手上的事有多急（闲着 -1）。

### 排队的顺序怎么看

选中 NPC 时，路线上每一步一块**编号牌**（1 是正在做的，下面一道白线）：左边一条这一步的颜色，技能和交互在编号后面写名字的第一个字，
比如「3 土」「4 放」，几个技能一眼分得清。**原地的步骤**（不走路的技能、进食、原地放的土墙）没有自己的位置，
就叠在上一站的牌子上面，从下往上按顺序排成一列；第一步就是原地的，叠在 NPC 脚下。

## 8. 任务 `Tasks`：让 NPC 去做事

「任务」就是 NPC 当前在做的事，和玩家下的移动命令、挖掘命令是同一种东西。所有任务都能排队（多步模式 / 按住 Shift）。`Tasks` 里有现成的：

| 方法 | 作用 |
|---|---|
| `Tasks.visit(building, phase, (npc, storage) -> ...)` | 走到建筑门口，再对它的仓储做事（建筑在运作时才做） |
| `Tasks.deposit(npc, storage)` | 背包里除食物以外的东西全放进仓储；没东西、放不下都会提示原因 |
| `Tasks.withdraw(npc, storage, 条件, 上限)` | 从仓储取符合条件的物品，背包放得下为止；返回取了多少 |
| `Tasks.moveTo(Vec3 目标)` | 走到某个点（和普通移动命令一样，可以垫方块过沟） |
| `Tasks.walkTo(Vec3 目标)` | 沿现有地形步行到目标，只占腿 |
| `Tasks.of(步骤...)` | 用几个步骤拼一个自己的任务，按顺序做完就结束 |
| `Tasks.run(phase, npc -> ...)` | 一个步骤：做一件事就完成 |
| `Tasks.waitTicks(phase, tick 数)` | 一个步骤：等一会儿 |
| `Tasks.order(npc, 任务)` | 立刻让 NPC 做这个任务（替换当前的，像新命令） |
| `Tasks.queue(npc, 任务)` | 排到当前任务后面（像按住 Shift 下命令） |

`phase` 是 NPC 头顶 / 面板上显示的「在干什么」，语言键是 `phase.gdynworld.<phase>`，可以写在你自己的语言文件里。

自己拼一个任务：走过去，等 2 秒，挥一下手：

```java
Tasks.order(npc, Tasks.of(
        Moves.goTo(target),
        Tasks.waitTicks("resting", 40),
        Tasks.run("waving", n -> n.swing(InteractionHand.MAIN_HAND))));
```

更复杂的行为可以用 `Nodes`（`sequence`、`select`/`when`/`otherwise`、`repeat`、`until`、`action`）和 `Moves`（`goTo`、`approach`、`guard`）拼成行为树，原理和内置的任务一样。行为树以失败结束的任务算失败，技能不会扣冷却。

### 共享任务：同一个目标的人一起管

所有任务默认都是**多人任务**（只有一个人也一样）：十个人打同一个敌人是一个「攻击它」任务，每人有自己的行为树、路径和进度，共享的逻辑每刻只跑一次。

- **显式**：内核只提供查询（`findTask` / 按类型查）、新建（`newTask`）、按任务 ID 加入（`join`），不会按任务键自动合并。复用不复用由调用方定：玩家命令（移动去同一点、攻击同一目标会加入已有的）、技能的 `cast`、调度规则。
- 加入时原子地检查：任务还在、资格、容量（满了说「这个任务人满了」）、重复加入。
- 下命令时排在队里的人先登记为「待加入」，轮到才真正加入；没轮到就被清掉会自动撤掉。
- 一个人退出只清理他自己那份；整个任务在共享目标完成（目标死了、工地挖完）或没人时结束。

### 身体部位：同时做几件事

NPC 有手、腿两种身体部位（附属可以注册更多），每件在做的事占一部分：走路、接近占腿，挖、放方块占手。主任务之外还可以有**并发项**（瞬发技能、法阵、边走边做的事），部位不冲突就同时做。

- 一次拿全要的部位才开始；拿不到就一个都不占、等着。换阶段（比如走着走着要清路，要多占手）先放掉旧的再统一申请。
- 部位被占着时，比占着的急（优先级高，或同是玩家命令、更新的）就把它暂停，交出导航；部位空了它接着做（重算路径）。不够急就等，等久了排序会慢慢靠前，不会饿死。
- 结束、失败、取消、出错、NPC 卸载时统一停下并放掉部位；出错会提示「任务出错，已停下」。
- 行为树节点可以声明部位：`Nodes.uses(BodyParts.mask(BodyParts.HANDS), 节点)`；没声明的沿用任务的（默认手 + 腿）。技能用 `@Effect(body = {...})`。

### 基础命令也是技能（core:BasicCommands）

移动、攻击、巡逻、挖掘、快速建造都是内置脚本 `core:BasicCommands` 里的 `@Effect(button = false)` 技能：不在技能栏里，由右键、A、Ctrl 左键、Alt 左键这些输入直接填好参数提交。怎么复用任务写在各自的 `cast` 里，附属可以用编译期改写或者自己的脚本换掉：

| 技能 | 参数 | 复用规则 |
|---|---|---|
| `Move` | `at`（点） | 去同一点、同样走法的加入已有移动任务，往外排阵位 |
| `Attack` | `target`（单位）或 `at`（点） | 点地时优先加入落点 10 格内目标最近的有效战斗任务，其次攻击最近敌人。攻击脚本按目标查表 |
| `Patrol` | `at` | 每批新建 |
| `Dig` | `from`、`to`（两个方块，单击时相同） | 同一区域复用；单击到已有工地的方块就加入它；部分重叠时重叠的方块留给原工地，只挖剩下的 |
| `QuickBuild` | `shape`、`from`、`to`、`height`、`material`（可不填） | 每批新建 |

工地（挖掘、建造）本身就是共享任务（`DigOrder`、`BuildOrder` 继承 `Task`），同一套加入、退出、双向索引。

命令修饰（小键盘，可在原版「控制」设置里改键）：**0 攻击移动、1 清路、2 可以游泳**。短按：下一个命令带上（再短按取消）；长按：按住期间的命令都带上；几个可以一起。技能里用 `casters.command().has("lordera:clear")` 读。

```java
// 不用瞄准、参数已经填好的输入：值节点由输入层直接填
SelectionSpec.root().then(Select.mode("shape")...).then(Select.point("from")).then(Select.value("height")).then(Select.value("material").optional());
```

## 客户端脚本

**放哪**：

- 内置（随模组发布）：模组 JAR 的 `lordera_scripts/` 里，写成服务端脚本的静态内部类 `extends ClientScript`（服务端编译时自动去掉）。
- 本机外置：游戏目录下 `gdynworld/client_scripts/`，可以直接写顶层的 `extends ClientScript` 类。只在本机编译运行，服务器不分发（外置客户端脚本怎么分发另外定）。

**管理（开关、参数）**：控制界面工具栏右边的「客户端脚本」按钮，或者 Esc → 领主纪元设置 → 客户端脚本 → 管理。分「内置（按模组）」和「本机外置（按文件夹）」两类，每个脚本可以开关（记在本机 `config/gdynworld-client-scripts-off.txt`，只重新 init 不重编），下面列出它的 `Param` 参数，点一下改值。把 `core:BasicCommands` 的客户端部分关掉以后工具栏按钮也没了，这时从 Esc 设置里打开。

**底部工具栏**：引擎只登记界面动作（`lordera:top_down` 俯视、`lordera:units_window` 单位窗口、`lordera:inventory` 背包、`lordera:buildings` 建筑列表、`lordera:chunks` 区块视图、`lordera:manual` 说明书），按钮放哪边、什么顺序、什么图标由客户端脚本登记，内置的在 `core:BasicCommands` 的客户端部分：

```java
ClientUi.toolbar("mymod:units", ClientUi.Side.LEFT, 10, "lordera:units", Component.translatable("..."), "lordera:units_window");   // 绑动作，悬停自动写快捷键
ClientUi.toolbar("mymod:alarm", ClientUi.Side.RIGHT, 5, new ItemStack(Items.BELL), Component.translatable("..."),
        () -> ClientUi.run("lordera:manual"), () -> false);                                                         // 物品图标、自己写点击
ClientUi.removeTool("core:chunks");                                                                                 // 拿掉内置的
```

**单位面板的命令格**：和技能按钮一样是格子里的一项，但不放技能，只执行界面动作或者自己的点击（移动、停止、打开详情……）。引擎登记的动作：`lordera:move`、`stop`、`attack`、`hold`、`dig`、`build`、`buildings`、`detail`（选 NPC 时），`lordera:building_detail`、`evict_all`、`demolish`、`abandon`（选建筑时）。内置的按钮在 `core:BasicCommands` 的客户端部分：

```java
ClientUi.command("core:detail", ClientUi.For.UNITS, 70, "lordera:detail", Component.translatable("..."), "lordera:detail");
ClientUi.command("mymod:look", ClientUi.For.UNITS, 80, new ItemStack(Items.SPYGLASS), Component.translatable("..."),
        () -> ClientUi.run("lordera:detail"), () -> false);
ClientUi.removeCommand("core:build");
```

内置像素图标 ID：`lordera:top_down`、`units`、`inventory`、`buildings`、`chunks`、`help`、`detail`、`stop`、`move`、`dig`、`build`、`attack`、`hold`、`eat`、`backpack`、`heart`、`food`、`morale`、`mana`（都带 `lordera:` 前缀）。

内置脚本源文件里写一个继承 `ClientScript` 的静态内部类，它只在客户端注册、运行；同一个文件的服务端部分照常在服务端跑（服务端编译时自动去掉客户端部分，专用服务器也能编）。首版只有随模组发布的内置脚本能这样写。

```java
public class BasicCommands extends NpcScript {
    // ……服务端的技能……

    public static class Client extends ClientScript {
        @Override
        public void renderWorld(WorldDraw draw) {
            for (ClientView.Site site : ClientView.sites()) {          // 服务端同步的工地：任务 ID、种类、方块
                site.blocks().forEach(p -> draw.lineBox(new AABB(p), 0xC8FF594D));
            }
            BoundingBox dragging = ClientView.digDrag();                // 客户端当前的两个方块坐标
            if (dragging != null) draw.lineBox(AABB.of(dragging), 0xFFFF594D);
        }
    }
}
```

| 入口 | 作用 |
|---|---|
| `renderWorld(WorldDraw)` | 世界里画：`lineBox`、`xrayLineBox`（隔着地形也看得到）、`fillBox`、`ghostBlock`（虚影方块，每帧有上限） |
| `renderHud(GuiGraphics, partial)` | 屏幕上画 |
| `tick()` | 每客户端刻 |
| `ClientView` | 只读：`sites()`、`hoveredSite()`、`digDrag()`、`digHover()`、`placing()`、`placeCells()`、`cellFree()`、`buildings()`、`blueprintCells()`、`matches()` |

挖掘的红框由 `core:BasicCommands` 的客户端脚本画，建筑的虚影（摆放预览、没建完 / 损坏的缺的格位）由 `core:BuildingBasics` 的客户端脚本画。一个回调出错只关掉它自己。

## 职位（岗位）和入住

建筑脚本返回职位表，几个脚本取并集（同一个 ID 取最大容量）：

```java
@Override
public List<Role> roles(BuildingInstance b) {
    return List.of(Role.of("smith", 2).name("role.Forge.smith").color(0xFFE0A060));
}
```

- 住户存档记 NPC 和职位 ID（`Housing.roleOf(tag)`）。容量缩小时已有的住户不动，只是不再收新的。
- 内置的 `core:BuildingBasics` 给有住房的建筑一个「住户」职位（`Role.RESIDENT`），容量来自建筑类型。
- 入住是内置的类形式交互 `BuildingBasics.Enter`：选择树里有一个选项节点 `Select.option("role").from(...)`，按建筑的职位列出选项（「入住：住户 1/3」），交互菜单每个选项列成一项，执行时 `task(target)` 里 `target.args().string("role")` 是选的职位 ID。到门口时再看那个职位还有没有空位。

## 外交积分 `Diplomacy`

每一对阵营一个分数（-100～100），关系由分数推出：小于等于 -30 敌对，大于等于 30 同盟，中间中立；新的一对默认 -50（敌对）。两个都无阵营的单位之间是中立。

```java
Diplomacy.add(server, a.ownerKey(), b.ownerKey(), -10);   // 打了对方：关系变差
Relation r = Diplomacy.relation(server, x, y);
```

OP 命令 `/gdyn faction relation red blue ally` 直接设成同盟（50）、中立（0）或敌对（-50）。

## 逻辑 LOD

`Lod.at(level, pos)`：按离最近玩家的区块曼哈顿距离分 `OFF`（近）、`MEDIUM`、`HIGH`（远或这个维度没玩家），阈值在服务端设置 `serverconfig/gdynworld-server.toml` 里调。`@Update` 声明允许降到哪一档：

```java
@Update(interval = 20, lod = Lod.HIGH)        // 远了降频，最远一档暂停
public void slow(GdynNpc npc, int deltaTime) { // deltaTime：上次实际执行到这次隔了多少刻（降频、跳过的都算）
    grow(npc, deltaTime);
}
```

## 说一句话

内核不再调用任何模型、不自动触发台词，只留通用的文本展示：`Gdyn.say(npc, Component.translatable("..."))`（附近的玩家看到头顶气泡，客户端设置开了的也进聊天栏）。AI 台词由「领主纪元-创造」提供。

## 寻路事件和命令修饰

移动节点建树时拿到命令修饰的快照（小键盘 0 / 1 / 2 这些）。每次开始寻路，包括交战后恢复移动、被抢占后恢复，都会发布寻路事件。规则脚本和维度脚本在 `onPath` 里读修饰，改这一次寻路：

```java
@Override
public void onPath(PathRequest req) {
    if (req.has("lordera:clear")) req.dig = true;        // 允许挖开挡路的自然方块
    if (req.has("lordera:swim")) req.swim = true;        // 可以下水
    req.malus.put(PathType.DAMAGE_FIRE, -1F);            // 额外代价（-1 = 不走）
    req.openDoors = false;                               // 这次不开门
}
```

- 内置 `core:BasicPathRules` 处理清路和游泳。移动技能只负责传修饰、组织任务。
- 攻击移动（0）的移动分支照样带着 1、2，所以几个修饰可以组合。
- 默认移动会开沿路的木门。规划路线和实际开门时都会查权限：只开自己这一方、盟友或无主建筑的门。
- 清路（`dig`）也能**往下挖**：挖开脚下那格下去。只在那格是可挖的自然方块、旁边没有液体、再下面一格是实地时才走这一步。

**目标点样式。** 客户端脚本按修饰登记目标点的形状和颜色，确认时的闪烁、执行中和排队的路点都照着画（服务端把每一步命令带的修饰同步给客户端）：

```java
ClientInputs.marker("lordera:clear", ClientInputs.MarkerShape.TRIANGLE, 0x64FF8C);   // 清路：绿色空心三角
ClientInputs.marker("lordera:attack_move", ClientInputs.MarkerShape.DIAMOND, 0xFF453A);
ClientInputs.marker("lordera:swim", ClientInputs.MarkerShape.CIRCLE, 0x4DB8FF);
```

形状有 `SQUARE`（普通移动）、`TRIANGLE`、`DIAMOND`、`CIRCLE`；颜色写 0 就用任务自己的颜色。几个修饰同时有时先登记的优先。

## OP：暂停 NPC 时间、NPC 复制库

- **Q+P**：暂停 / 恢复所有 NPC 的时间（整个服务器）。暂停时 NPC 不走实体刻，任务、调度、脚本的 `@Update` 和每刻回调都停，技能冷却按 NPC 时钟算也停。不存档。
- **NPC 复制库**（Q+U、控制界面工具栏右边的按钮，或者「NPC 复制法杖」）：把 NPC 的背包、装备、挂载的脚本和参数、属性记成一条记录（不记阵营、主人、当前生命值、冷却）。
  左边是分类，右边是记录；拖记录到分类上就移过去，输入框加按钮给记录 / 分类改名、建分类。「放出」：控制模式里关掉窗口再点地面（按住 Shift 接着放，右键取消），法杖打开的放在看着的地方。
  放出来的 NPC 主人是放的 OP（跟着 OP 的阵营），生命值满。复制法杖右键 NPC 直接记进「未分类」。
- 记录存在存档目录 `lordera/npc_library/<分类>/<名字>.nbt`，一个分类一个文件夹，直接改文件夹也行。所有操作都要 OP（权限等级 2）。

## 动画（客户端脚本声明）

客户端脚本在 `init()` 里注册动画（原版 `AnimationDefinition`）和优先级，并指定默认姿势用哪个：

```java
ClientAnimations.register(ResourceLocation.parse("mymod:npc/cast"), def, 15);
ClientAnimations.setDefault("walk", null);    // 停用默认走路动画，回到原版玩家模型
```

服务端用 `NpcAnimation.play(npc, id, 刻数)` 播动作，用 `stop` 停。同步只发动画 ID、起始刻和实例号，只在变化时发；玩家开始看见这个 NPC 时补发一次。

客户端按骨骼混合：同一骨骼冲突时高优先级赢，没被任何动作写到的骨骼照常走路。默认姿势（空闲、走路）由内置 `core:NpcAnimations` 声明。

**服务端声明的关键帧动画（按需同步）**：脚本运行中可以声明或热改动画，客户端第一次要放时按版本要一次定义、组装成原版动画后缓存（这次连接里，多个 NPC 共用）。定义迟到时按原来的开始刻接着放，已经结束的直接跳过；改了内容版本 +1，正在放的继续用旧版，下次再放用新版。

```java
AnimationDefs.define(ResourceLocation.parse("mymod:npc/salute"), KeyframeAnim.of(20, false, 15)   // 20 刻、不循环、优先级 15
        .rotation("right_arm", 0, 0, 0, 0)
        .rotation("right_arm", 6, -150, 0, -20)
        .rotation("right_arm", 20, -150, 0, -20));
NpcAnimation.play(npc, ResourceLocation.parse("mymod:npc/salute"), 20);
```

动画全部由脚本声明，模型层只留中立姿势：

- `ClientAnimations.registerProcedural(id, bones, priority, fn)` 注册程序动画（每帧算），`addBase(id)` 设为底层。内置 `core:NpcAnimations` 用它注册 `gdynworld:npc/vanilla_motion`（原版走路摆臂、攻击挥手、优先级 -100），所以闲时摆臂也是脚本管的，只是优先级最低。
- `setDefault(状态, id)` 按状态（`pose`、`guard`、`obey`、`walk`、`idle`）选默认姿势；内置脚本给 `guard` 设了 `gdynworld:npc/guard_hold`（双手持械，优先级 5）。
- 层从低到高套用，每层先把自己写的骨骼复位。攻击会挥手（原版 `swing`），并且占用手部身体资源，哪怕只占一下。
- 远处的 NPC（渲染 LOD 1 以上）只套底层动作；盔甲和手持物品一直画到最远档。

## 物品使用 `ItemUse` 和 `Tasks.useItem`

```java
Tasks.useItem(s -> s.is(Items.BONE_MEAL), ItemUse.Target.block(pos, Direction.UP), true)
```

按顺序尝试：

1. 先找注册的物品适配器（`ItemUse.register(匹配, 用法)`）。
2. 再走原版实体接口：吃、喝，或放方块。
3. 都不行且允许代理时，借一次 FakePlayer：只在这一次交互里用，站在 NPC 的位置。用完后，它手上和背包里的东西全部还给 NPC。

用之前会复核目标还在、在交互距离内、这一块能改。

## 自定义投掷物 `CustomProj`

在脚本里定义一个继承 `CustomProj` 的内部类，例如 `ThrowTnt.ImpactTnt`。发射时创建实例，调用 `launch(level, owner, origin, velocity, appearance)`。速度单位是格/刻，外观是同步到客户端的物品模型，发射失败返回 `null`。

`launch` 还可以接第六个参数 `renderScale`。例如 `2.0F` 表示双倍显示尺寸，碰撞尺寸沿用实体类型。

原版负责飞行、碰撞和物品渲染。脚本在服务端重写 `onTick` 加尾迹或调整飞行，在 `onHit` 区分撞到方块和实体、决定怎么处理。默认命中就移除，重写可自行决定。每次发射绑定一个脚本实例，共用一个实体类型，飞行中的投掷物不写入存档。更新核心版本后客户端和服务端要重启一次。后续热重载只影响新投出的实例。

## 自定义射线和区域场

- `CustomBeam` 用原版碰撞查询先定位挡住射线的方块，再找这段以内第一个符合条件的生物。脚本通过 `accepts`、`draw`、`onHitEntity` 和 `onHitBlock` 控制资格、外观和命中行为。见 `PrismBeam` 和 `PullBeam`。
- `CustomField` 用原版效果云显示场，每 8 刻采样一次成员，提供 `onEnter`、`onStay` 和 `onLeave`。恢复法阵在进入时治疗，迟滞场给停留的敌方 NPC 刷新短缓速效果。
- 烟雾也继承 `CustomField`，用 `configure(cloud)` 配置半径变化和原版药水效果，用 `tracksMembers()` 关闭额外的脚本采样。见 `effects/SmokeCloud.java`。

## 战斗树的效用选择器

战斗树先确定敌人，再进入 `tree:lordera:combat/utility` 选招。挂在 NPC 上的脚本可以监听这个节点，追加可评分的候选，或在评分前直接指定一招。选中的动作结束后才重新评分。没招可用时继续接近或守位，并每 10 刻重试。

```java
@Around("tree:lordera:combat/utility")
public Node addCombatActions(GdynNpc npc, Orig<Node> orig) {
    Node original = orig.call();
    var selector = UtilitySelector.as(original, LivingEntity.class);
    return selector == null ? original : selector.withTask(2, this::throwTask);
}
```

`throwTask(npc, enemy)` 收到战斗树给的目标。脚本先检查距离、弹药和冷却，通过后用现有的 `Effects.task(..., true)` 返回技能任务。条件不满足时返回 `null`。任务仍由战斗树推进，身体资源由任务系统分配。分数需要随情况变化时用 `withCandidate`。完整例子见 `combat/ThrowTnt.java`。

`withOverride((npc, enemy) -> ...)` 的规则在评分前执行。比如目标超过 10 格且射击技能可用时直接返回射击节点，其余候选不再评分。返回 `null` 就继续尝试后续规则和评分。这个选招属于当前战斗任务，在执行玩家攻击命令时也能使用。独立的自主技能继续使用 `@Effect(auto = true)`。

## 界面视图：服务端给数据，客户端脚本排版

点中一个单位、打开详情，本质上是向服务端要这个单位的数据，再拿来排版。分两半：

- **数据**（服务端）：规则脚本重写 `view(viewId, player, target, out)`，往 `ViewData` 里填这个界面要的东西。所有规则脚本按顺序都会被问，别的脚本可以往同一个视图里加字段。只填这个玩家该看的（先用 `Relation` 判断）。
- **排版**（客户端）：`ClientUi.panel(viewId, needsData, (data, out) -> ...)`，用 `Layout` 一行行放：`section`、`row`、`text`、`bar`、`items`、`button`、`space`。`needsData` 时面板显示期间每半秒向服务端要一次数据，不显示就不要。

引擎按 ID 在固定位置画面板，内置的在 `core:BasicViews`：

| 视图 ID | 位置 | 数据 |
|---|---|---|
| `lordera:unit_stats` | 单位面板（U）里单个 NPC 的数值行、指着单位时的悬停提示 | 生命值、金心（吸收）、数值列 |
| `lordera:npc_detail` | I 详情窗口模型右边 | 生命值、金心（吸收）、数值列、当前任务、排队步数、听令 |
| `lordera:manual` | 说明书（F1） | 纯客户端，按当前绑定的键写 |
| `lordera:building_detail` | 建筑详情窗口的头部 | 状态、完整度、在做的配方和进度（配方显示名的语言键是 `recipe.<命名空间>.<名字>`） |

```java
// 服务端：往 I 详情里加一行法力（别的规则脚本里）
@Override public void view(String id, ServerPlayer p, ViewTarget t, ViewData out) {
    GdynNpc npc = t.npc(p.serverLevel());
    if (id.equals("lordera:npc_detail") && npc != null) out.put("mymod:mana", Mana.of(npc));
}
// 客户端：换掉 I 详情的排版
ClientUi.panel("lordera:npc_detail", true, (data, out) -> {
    out.bar("lordera:heart", (float) data.number("health"), (float) data.number("maxHealth"), 0xFFFF453A);
    out.bar("lordera:mana", (float) data.number("mymod:mana"), 100, 0xFFB07CFF);
});
```

物品格子、按钮的点击和悬停说明由引擎处理。窗口框、背包和仓储的物品格（原版容器同步）还在核心里。

## 单个挂载实例的启停、限时挂载 `Mounts`

脚本里启停 NPC 的某一份挂载，只增删这一份的脚本对象、技能和回调绑定，不重建这个 NPC 的脚本宿主、不重新编译，别的脚本、冷却、进行中的任务都不动。启用只调这一份的 `onAttach`，关闭只调它的 `onDetach`；多开的几份互不影响。

```java
Mounts.enableFor(enemy, "server:combat/LightningParalysis", 15);   // 麻痹 15 刻；再次击中只刷新截止刻
Mounts.disable(npc, Mounts.find(npc, "server:combat/Rage"));        // 关掉一份（挂载记录留着）
```

## 临时修饰 `Modifiers`

基础值（存档的阵营、主人、权限）不动，每条修饰按 NPC、种类、来源独立登记。同来源再施加只更新值和截止刻，较早的到期不会提前撤掉续期过的记录。临时阵营几条同时有效时最后施加的生效，全部撤掉回到基础阵营；不听令有一条有效就不听令。临时值不存档。

```java
Modifiers.faction(enemy, "mymod:charm", caster.faction(), 200);   // 魅惑 10 秒：临时归到施法者的阵营（敌友、阵营标记都按它）
Modifiers.faction(enemy, "mymod:charm", caster.faction(), 200);   // 再中一次：只把同一条记录续到 10 秒后
Modifiers.faction(npc, "mymod:rogue", null, 100);                 // 临时无阵营
Modifiers.disobey(enemy, "mymod:confuse", 60);                      // 混乱 3 秒：玩家下不了命令，队列留着
Modifiers.remove(enemy, "mymod:charm");                              // 提前解除这个来源的（别的来源、基础阵营不动）
```

## 生产：效果 + 效用 AI 行为树

建筑的生产写成一个被动效果，里面是一棵效用 AI 树：几个配方（`Recipe`）是候选，按评分挑一个做；原料不够就声明需求（调度派人送），齐了、职位有人在岗时计时，同时声明预计产出；做完扣原料、产物进库存。配方是只读声明，`Production.producers(level, res)` 能查哪些建筑能产某种资源。

```java
static final Recipe SWORD = Recipe.of("forge:sword")
        .in(Res.item(Items.IRON_INGOT), 2).in(Res.item(Items.STICK), 1)
        .out(Res.item(Items.IRON_SWORD), 1).ticks(200).role("forge:smith");

@Effect(interval = 20)                       // 每 20 刻推进一次
public static class Forge extends ProductionSkill {
    @Override public Production production() { return Production.of(SWORD, AXE); }
}
```

- 默认评分：产物库存没到 `cap`（默认 64）就想做，越少越想，原料已经齐的再加一点。`Recipe.score(b -> ...)` 自己写。
- 推荐的修改点 `lordera:production`：建筑上挂的脚本写 `@Around("tree:lordera:production") Object x(BuildingInstance b, Orig<Object> orig)`，拿到原来的 `Production`，返回 `withRecipe` / `withCandidate` / `withOverride` 改过的。

## 谁在打谁 `Targets`、寻敌策略 `Targeting`、反应 `Reactions`

**目标索引**（两层，分开查）：

```java
List<Task> fights = Targets.tasks(enemy);       // 以它为目标的任务（已登记的，不管有没有人开始追）
List<GdynNpc> hunters = Targets.attackers(npc); // 正在实际锁定它的 NPC（真的在追、在瞄的）
Entity mine = Targets.lockedBy(npc);            // 这个 NPC 现在锁定的
Targets.register(task, target);                 // 自己的任务登记目标（任务结束自动撤掉）
Targets.lock(npc, target);                      // 自己写的行为报「现在锁定谁」，停下时报 null
```

普通攻击任务建好就登记目标；攻击、攻击移动、空闲索敌每刻报实际锁定（没变不动）。目标死了、离开世界，任务结束、有人退出、换目标都会清掉。
查询只读这个目标自己的桶。内置的 A 点地就是用 `Targets.tasks` 找落点附近现成的战斗加入。

**寻敌策略**：NPC 自己找敌人（空闲寻敌、攻击移动）和自己找的攻击还追不追，都按现在生效的策略：

```java
Targeting.use("mymod:smoke", 10, new Targeting.Policy() {
    @Override public boolean candidate(GdynNpc npc, LivingEntity e) {
        return Targeting.DEFAULT.candidate(npc, e) && !Smoke.inside(e);   // 进烟的不能成为新目标
    }
    // keep 不重写：已经锁定的照默认规则继续追
});
Targeting.remove("mymod:smoke");
LivingEntity e = Targeting.find(npc);   // 按策略找一个
```

`range`（默认 `FOLLOW_RANGE`，32 格）、`candidate`（默认敌对）、`visible`（默认看得见，只对排在前面的查）、`score`（默认距离，小的先）、
`keep`（默认活着且在两倍范围内）都能单独重写。优先级高的策略生效。

**反应**：闲着、被打时问一下，可以回一个任务（优先级和 `Autonomy` 一把尺子，听令的不问）：

```java
Reactions.onIdle("mymod:guard", 6, npc -> { var e = Targeting.find(npc); return e != null ? Tasks.attack(e) : null; });
Reactions.onHurt("mymod:flee", 14, (npc, attacker) -> npc.getHealth() < 4 ? Tasks.walkTo(home) : null);
Reactions.remove("mymod:guard");
```

空闲主动寻敌就是内置规则脚本 `core:BasicCombat` 登记的一条反应。关掉它 NPC 就不会自己去找敌人；被打还手、手动攻击、攻击移动照常。

## 现成特效 `Vfx`（不用懂着色器）

写 Boss 逻辑时一行调用，着色器 + 粒子 + 音效已经组合好，附近的玩家都看得见：

```java
Vfx.charge(boss, 2.0, 0x8E5BFF);                         // 蓄力：身上漩涡吸空气、脚下法阵、粒子往里收
Vfx.slam(level, pos, 6, 0xFF453A);                       // 砸地：地面冲击波 + 空气扭曲环 + 尘土 + 屏幕震
Vfx.explosion(level, pos, 3, 0xFF8A1A);                  // 爆炸：火团 + 扭曲 + 火焰浓烟 + 屏幕震
Vfx.lightning(level, pos.add(0, 20, 0), pos, 0xB8E1FF);  // 闪电（只是特效，伤害自己算）
Vfx.Handle laser = Vfx.beam(boss, target, 1.5, 0xFF2D55); // 激光，两头跟着动
Vfx.slash(boss, 4, 0xFFFFFF);                            // 面前一道月牙刀光
Vfx.teleport(boss, to, 0xB86BFF);                        // 原地漩涡 + 终点闪光（传送自己做）
Vfx.magicCircle(level, pos, 5, 3, 0xFFD60A);             // 地上法阵 3 秒（预警、范围技能）
Vfx.shake(level, pos, 12, 0.5, 14);                      // 附近玩家屏幕震荡
Vfx.Handle s = Vfx.shield(boss, 2.5, 0x4DB8FF);          // 一直挂着的：护盾 / aura 光环 / heat 热浪 / fireball 弹幕火球
s.stop();
```

试：`/lordera vfx <charge|slam|explosion|lightning|beam|slash|teleport|circle|shield|aura|heat|shake>`（OP，在自己身边放）。

「挂到实体上」的意思：特效是一块平面（地面、面向镜头、或两点之间的光束），每一帧放在实体的位置（脚下加高度偏移）跟着走，不改实体的模型。
**光束**：`Shaders.beam(半宽)`，`Shaders.beam(level, 起点, 终点, 着色器, look)`、`Shaders.beam(实体, 实体, …)`、`Shaders.beam(实体, 点, …)`，
uv.x 沿着光束 0→1。内置着色器一共：`shockwave` `glow` `vignette` `heat_haze` `shock_distort` `screen_warp` `magic_circle` `shield`
`energy_beam` `lightning` `vortex` `fireball` `slash`（都在 `gdynworld:` 下）。

## 模型效果 `ModelFx`（改 NPC 模型本身）

和 `Vfx` 不一样：这些直接改 NPC 模型的样子（冻住、闪白、溶解……），不是在旁边贴一块图。

```java
ModelFx.flash(npc);                          // 受击闪白
ModelFx.frozen(npc, 3.0);                    // 冻住 3 秒（冰蓝、冰裂纹，最后化开）
ModelFx.dissolve(npc, 1.5, 0xFF7A1A);        // 1.5 秒一块块烧掉消失（死亡演出、传送）
long h = ModelFx.outline(boss, 0xFFD60A);    // 一直描金边（精英怪、目标标记）
ModelFx.stone(npc, 5);                       // 石化
ModelFx.ghost(npc, 5, 0x7FDBFF);             // 幽灵：半透明、边缘亮、扫描线
ModelFx.tint(npc, 5, 0x34C759, 0.5);         // 一明一暗地叠色（绿中毒、红狂暴、金增益）
ModelFx.remove(boss, h);
```

试：`/lordera modelfx <flash|frozen|dissolve|outline|stone|ghost|poison|clear>`，作用在离你最近（16 格内）的 NPC 上（OP）。

- 三种画法：`OVERLAY` 叠一层（冻结、闪白、石化、着色）、`REPLACE` 换掉皮肤（溶解、幽灵；期间不画盔甲和手持物品）、`OUTLINE` 描边。
- 开销：只有正在生效的 NPC 多画一遍；远处的不画叠加层和描边；同一种效果的所有 NPC 一次提交。
- 自己写：`ModelFx.apply(npc, "server:my_fx", ModelFx.Mode.OVERLAY, 秒数, 颜色, 参数)`。片段着色器里有皮肤贴图 `Sampler0`、`uv`、`lightColor`（光照）、
  `normal`、`vertexColor`（颜色）、`fx.x`（进度 0~1）、`fx.y`（参数）、`GameTime`。服务端 `gdynworld/shaders/` 下写 `.fsh` 也行（自动配内置的
  `gdynworld:model_fx` 顶点着色器，热编译）。参考内置的 `gdynworld:model_frozen`。

## NPC 渲染优化

- **合批**：NPC 的模型、盔甲、手持物品先攒在 NPC 自己的缓冲里，所有实体画完时每种贴图只提交一次（原来每换一种贴图提交一次，几百个 NPC 是几千次）。
- **近处细节名额**：只有离镜头最近的 64 个 NPC 画全细节（影子、完整动画层），再多的自动降一档。
- 原来的三档渲染 LOD 照旧（客户端设置里调边界）。

## 玩家脚本 `PlayerScript` 和玩家技能

挂在玩家身上，和 NPC 脚本平级：`onAttach(ServerPlayer)`、`onDetach`、`@Update(ServerPlayer)`。挂载列表和参数存在玩家身上，死亡重生、换维度都会重新挂。
OP 在控制模式里选中玩家按 **Q+J** 编辑。

玩家脚本里的 `@Effect` 就是这个玩家自己的技能：不在控制模式时按 **Z X C V**（可改键）放第 1～4 个，快捷栏上方显示技能和冷却。
目标是准星指着的（64 格内的实体，或者方块）：`target = UNIT` 要指着单位，`POINT` 是指着的点，`NONE` 不用指。执行者 `t.actor(ServerPlayer.class)`。
玩家不能执行「要做一会儿」的任务（那是给 NPC 的），玩家技能写成马上生效的。示例：`server:player/HeroSkills`（闪现、落雷、护盾）。

## 区块脚本 `ChunkScript`

挂在区块上的脚本，和 NPC 脚本、建筑脚本平级。默认启用的（`@Script(defaultOn = true)`）每个区块都有一份。

```java
@Script(defaultOn = true)
public class Weather extends ChunkScript {
    @Override public void onLoad(ChunkArea chunk) { ... }       // 区块加载
    @Override public void onUnload(ChunkArea chunk) { ... }     // 区块卸载
    @Override public void onWake(ChunkArea chunk) { ... }       // 区块里有动静（NPC 受伤、锁定新目标，或 Chunks.wake）
    @Update(interval = 200, lod = Lod.MEDIUM) void storm(ChunkArea chunk) { ... }
}
```

- 写了 `onLoad` / `onUnload` / `@Update` 的，区块一加载就挂上；只写了 `onWake` 的，区块第一次被叫醒才挂上，平时不占东西。
- 同一个区块的叫醒最多每秒处理一次。`ChunkArea`：`level()`、`chunk()`、`pos()`、`center()`、`living()`、`npcs()`。
- **编辑**：控制模式里打开区块视图，选中一个区块按 **Q+J**（OP）编辑这个区块挂的区块脚本；单独编辑过的区块存档，没编辑过的用默认启用的。
- 叫醒：`Chunks.wake(entity)` / `Chunks.wake(level, chunk)`。

## 分层任务：上层任务 `AreaTask`

底层是普通任务（每人自己的行为树）。上层任务管<b>一组区块</b>（比如「这几个区块是战斗区块」），不直接控制 NPC，低频（默认每秒）看一眼再派底层任务：

```java
public static class Battle extends AreaTask {
    Battle(ServerLevel level, Set<Long> chunks) { super(level, "mymod:battle", chunks); }
    @Override protected void decide() {
        for (GdynNpc npc : npcs()) { ... assign(npc, child(TaskManager.attack(enemy)), 7); }
        if (平静了) end();
    }
}
TaskManager.get(level).create(l -> new Battle(l, chunks));
AreaTask.covering(level, Battle.class, chunk);       // 管着这个区块的战斗
battle.addChunk(c); battle.removeChunk(c); battle.absorb(other);   // 加减区块、合并（区块和子任务都转过来）
battle.parentOf(front);                              // 上层任务也可以归更上层管（战线、阵营战略）
```

- `child(...)` 派子任务，`adopt(task)` 收养已有任务，`assign(npc, task, 优先级)` 让 NPC 自主加入，`order(npc, 任务, 优先级)` 让它自主做一件事。
- 一个任务可以有好几个父任务，所有父任务都结束了它才取消。玩家命令、技能、调度建的任务没有父任务，不受影响。
- 派的活都是自主的（`Autonomy` 一把尺子）：玩家命令马上顶掉，听令的不派。所有区块都在远处（LOD HIGH）时不决策，区块都卸载了就结束。
- 和区块脚本没有绑定：谁都可以开（区块脚本、世界脚本、技能的 cast）。

**内置 `core:BasicBattle`**（区块脚本）：区块被叫醒时看有没有交战，没被战斗管着就并入附近的战斗（挨着两场就合并），都没有就开一场（3×3 区块）。
战斗每秒：区块跟着双方扩张；残血（25% 以下）撤出 10 格；按血量从低到高集火，每个目标限制围攻人数；连续 3 秒没交战就结束、收掉派出的攻击任务。
已经有人在打的目标（比如玩家下的命令）只加入、不收养，战斗结束不会收掉玩家的命令。

## 区块普查 `ChunkCensus`（运算复用）

每个区块里的活体列表缓存半秒，谁问都用同一份：寻敌（`Targeting.find`）、区块脚本、上层任务都从这里取候选，不再每个 NPC 各做一次范围查询。
`ChunkCensus.in(level, chunk)`、`ChunkCensus.around(level, pos, range, 条件)`。视线走原版 `Sensing`（同一刻同一对只算一次）。
逻辑 LOD 的区块档位按维度缓存，只在玩家换区块时重算。

## 着色器 `Shaders`：服务端写、自动分发、热编译

**写**：在服务端的 `gdynworld/shaders/` 下放 `名字.fsh`（子文件夹也行），ID 就是 `server:名字`。只写片段着色器就行：
顶点着色器默认用内置的 `gdynworld:fx_quad`，json 由客户端按源码里声明的 `uniform` 自动生成（想自己写也可以放 `名字.vsh`、`名字.json`）。

```glsl
#version 150
in vec2 uv;            // 0~1，中心 0.5
in vec4 vertexColor;   // 放的时候给的颜色
uniform float Time;     // 开始后的秒数
uniform float Progress; // 0~1（一直放的是 0）
uniform vec4 Params;    // 放的时候给的 4 个参数
out vec4 fragColor;
void main() {
    float d = length(uv - 0.5) * 2.0;
    fragColor = vec4(vertexColor.rgb, (1.0 - d) * (1.0 - Progress));
}
```

**分发和热编译**：玩家进服时收到全部源码；之后服务端每秒看一次文件，改了、加了、删了的只发那一个。客户端收到就在渲染线程编译：
成功马上换成新版（正在放的效果下一帧就用新版），失败继续用上一版，日志里有编译错误，OP 的聊天栏也会提示。不用重启、不用资源包。
资源包里的核心着色器（`assets/<命名空间>/shaders/core/`）照样能用，按资源 ID 引用，资源重载时重新加载。

**放**：一行。

```java
Shaders.at(level, pos, "server:ripple", Shaders.ground(4).seconds(3).color(0x4DB8FF));            // 地上
long h = Shaders.on(npc, "gdynworld:glow", Shaders.billboard(1.2).loop().color(0x8E5BFF).y(1));   // 跟着 NPC，一直放
Shaders.stop(level, h);
Shaders.screen(player, "gdynworld:vignette", Shaders.screen().seconds(0.6).color(0xFF2020));      // 只给这个玩家的屏幕
ClientShaders.on(npc, "server:ripple", Shaders.ground(2).loop());                                 // 客户端脚本：只在本机画
```

- 形状：`ground(半径)` 地上水平铺开、`billboard(半径)` 面向镜头、`screen()` 铺满屏幕。
- `seconds` / `ticks` 时长，`loop()` 一直放（跟着实体的，实体没了也停），`color`，`y` 离地高度，`param(0~3, 值)` 自定义参数。
- 内置：`gdynworld:shockwave`（扩散的环，`Params.x` 环粗细）、`gdynworld:glow`（呼吸的光晕）、`gdynworld:vignette`（屏幕边缘泛色）。
- 只画看得见的：超过 96 格、不在视野里的不画，同时最多画 64 个（近的优先）。
- 试：`/lordera shader play <id> [半径] [秒数] [ground|billboard|screen]` 在自己脚下放，`/lordera shader list` 列出服务端的着色器（OP）。

**常见用法**：

```java
// 1. 给一个实体挂光环（技能放出来时）：一直跟着它，技能结束或者它死了就停
long aura = Shaders.on(npc, "server:holy_aura", Shaders.ground(1.5).loop().color(0xFFD60A));
// ……效果结束时
Shaders.stop((ServerLevel) npc.level(), aura);

// 2. 给弹幕挂拖尾 / 发光：发射时挂一次，跟着弹幕飞，弹幕没了（命中、消失）自动停，不用每刻发包
var proj = new Fireball().launch(level, npc, from, velocity, new ItemStack(Items.FIRE_CHARGE));
if (proj != null) Shaders.on(proj, "gdynworld:glow", Shaders.billboard(0.6).loop().color(0xFF7A1A));

// 3. 命中时在落点炸一圈
@Override public void onHit(ServerLevel level, ThrowableItemProjectile p, HitResult hit) {
    Shaders.at(level, hit.getLocation(), "gdynworld:shockwave", Shaders.ground(3).seconds(0.5).color(0xFF453A));
    p.discard();
}

// 4. 选择树瞄准时在本机画范围（客户端脚本，不发包）
long ring = ClientShaders.at(cursorPos, "gdynworld:shockwave", Shaders.ground(range).loop().param(0, 0.04));
```

- 同一个效果反复放（比如每秒一次的光环脉冲）用有时长的 `at`，不用 `loop`；一直存在的用 `on(...).loop()`，只发一次包。
- 自己的着色器想要什么参数就声明 `uniform vec4 Params;`，放的时候 `.param(0, 值)`；要动画就用 `Time` 或 `Progress`。

**扭曲（变形、折射、热浪）**：着色器声明 `uniform sampler2D SceneSampler;` 和 `uniform vec2 ScreenSize;`，内核在画它之前把当前画面拷一份给它
（每帧最多拷一次，没有扭曲效果就不拷），按偏移读背后的画面就是扭曲：

```glsl
uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
...
vec2 screen = gl_FragCoord.xy / ScreenSize;                 // 这个像素在屏幕上的位置
vec2 offset = vec2(sin(uv.y * 25.0 + Time * 7.0), 0.0) * 6.0 / ScreenSize;   // 偏 6 个像素
fragColor = vec4(texture(SceneSampler, screen + offset).rgb, 1.0);
```

- 内置：`gdynworld:heat_haze`（热浪，`Params.x` 强度像素）、`gdynworld:shock_distort`（冲击波折射环）、`gdynworld:screen_warp`（整屏水波，用 `Shaders.screen()`）。
- 示例 `server:lens`（`gdynworld/shaders/lens.fsh`）：引力透镜，`/lordera shader play server:lens 2 5 billboard`。
- 公告板（`billboard`）上的扭曲最常用：给弹幕挂一个就是「空气被压扁着飞过去」，给技能落点放一个 `shock_distort` 就是冲击波。

## 编译和重载

游戏启动时在后台线程预编译（服务端的内置和外置脚本、客户端脚本），不卡启动。进世界时服务端只增量编改过的；客户端脚本编好了才在主线程 `init`，没编好就先不跑，编好的那一刻接上。

游戏里重载时只重编改过的脚本。内置脚本默认不重编，除非外置脚本要改它里面一个**还没生成过**的点（比如第一次对某个方法写 `@Before`）：这时只重编那个目标。已经生成过的点直接复用（函数池按编号重新绑定），改写方加、删、改方法体都不用重编目标。

## 其他

- **距离 `Distance`**：`manhattan`、`chunkManhattan` 用来粗筛；`within`、`band`、`nearest` 用欧氏距离平方，不开方。默认索敌也走这里。
- **自动施放**：在 `Skill` 子类上写 `@Effect(auto = true)`，并在类内重写 `utility(owner)` 给效用 AI 评分。NPC 每秒评估一次，从满足资格、目标、冷却和消耗条件的技能中挑效用最高的。分数小于或等于 0 时跳过。需要目标的技能重写 `autoTarget(owner)`。听令（H）时不自动放。自动技能和主任务使用的身体部位不重叠时可并发，同一技能只保持一份自动任务。
  `autoDispatch(owner, target)` 可以根据情况选择怎么提交。默认 `AUTO` 由任务系统选择并发或主任务，`CONCURRENT` 提交到并发队列等身体部位可用，`PRIMARY` 按主任务优先级处理。身体部位的分配和冲突仲裁统一由任务系统完成。
- **装备磨损**：盔甲、盾牌、近战武器、弓、挖掘工具都走原版磨损。属性 `gdynworld:wear_multiplier` 是磨损倍率，天赋、物品、药效都可以改。
- **客户端脚本参数**：`ClientScript` 里也写 `Param` 静态句柄（同一套）。值存在本机，在 Esc → 领主纪元设置里按脚本分组修改。
- **蓝图热更新**：`Blueprints.reload(server, 模板ID)`。读不出来就继续用上一份。法杖保存后马上生效；用这个蓝图的建筑会尽快复核完整度。
- **OP 管理外置脚本**：客户端命令 `/lordera script list | get <id> | put <id> | delete <id>`。本地文件放在 `gdynworld/local_scripts/`。上传时编译不过会保留旧版，聊天栏显示行号。
- **世界（规则）脚本挂载**：按住 Q 再按 L。

## 第三批开放的接口

| 接口 | 作用 |
|---|---|
| `Ownership.transfer(level, building, owner, faction)` | 改建筑归属：请出住户、取消它的工地、只给可换色方块换色、刷新领地并同步。占领玩法自己决定什么时候调。 |
| `Footing.top / clear / snap` | 实际碰撞面的踏面（半砖、楼梯、栏杆、耕地）。移动落点、编队格位都用它复核。 |
| `Alerts.send(level, side, pos, text, color)` | 发给这一方和盟友的位置告警，客户端在视野边缘画（内置 `BasicCommands.Client` 画）。重复的合并计数。 |
| `Modifiers.attribute / faction / disobey / remove` | NPC 临时修饰：有来源和到期刻；数值走原版属性修饰器，临时阵营只影响敌友，临时不听令时保留队列。 |
| `RuleScript.buildable(player, type)`、`unlocked(side, id)`、`Unlocks` | 建造资格和解锁查询，提交建造时服务端复核。科技树由战斗附属实现。 |
| `BuildingScript.upgrades / upgradeShape`、`Upgrades.start` | 建筑升级：纯玩法升级立刻生效，结构升级只把差量做成工地，完工才算完成；修复按已完成的升级合成结构。 |
| `BuildingScript.matches(b, pos, expected, current)` | 完整度的格位得分，默认对了 1 分、不对 0 分。 |
| `BuildingType.withPurpose(...)` | 建筑用途分类，建造界面可按用途筛。 |
| `Selection.set / add(player, npcs)` | 服务端设置或追加玩家的选区（只选他能下令的）。 |
| `Choices.ask(player, title, options, pick -> ...)` | 选项界面，回调在服务端执行，购物确认在回调里按服务端库存扣费；关掉算 -1。`Choices.showItems` 是只读物品格子（背包、有权限的容器）。 |
| `Badges.flash(npc, 物品或精灵图, 刻数)` | NPC 阵营标记上方的短时图标（内置：捡到东西闪一下）。 |

客户端脚本还可以用：

- `NpcBadges.status(id, npc -> 图标或 null)`：阵营标记下方的持续状态（内置：生命低于三分之一画一颗心）。
- `ClientUi.button(id, 文字, 显示条件, 点击)`：控制模式工具栏上方的一排按钮。`ClientUi.replaceScreen(界面ID, parent -> 新界面)` 替换内核界面（`settings`、`script_editor`、`choices`）。`ClientUi.pulse(技能键, 颜色, 毫秒)` 让技能按钮闪一下。

参数面板：中键（或 Ctrl+右键）一个参数把它固定到左栏；有固定的参数时左栏只显示它们，点「参数」标题切到全部。

## 9. 建筑的界面：自定义条、住户光圈、住户显示

建筑脚本重写这几个方法（有人看着这座建筑时才会调用，大约每 0.2 秒一次，里面别做重活）：

```java
// 自定义条：表示冷却表示不了的属性，比如「能量 37/100」。显示在单位面板里（选中这座建筑时）。
@Override
public List<Bar> bars(BuildingInstance b) {
    return List.of(Bar.of("bar.Mine.energy", energy, 100, 0xFFFFD60A));
}

// 住户头像外的光圈（建筑窗口里）：比如升级台，每个人各自的进度。返回 null 不显示。
@Override
public Ring residentRing(BuildingInstance b, CompoundTag resident) {
    return Ring.of(progressOf(resident));       // 默认蓝色；Ring.of(进度, 颜色) 自定义
}

// 住户待的位置：玩家离建筑 32 格以内时，用 NPC 模型把住户画在这里（带装备）。按住户顺序一人一个。
@Override
public List<Spot> residentSpots(BuildingInstance b) {
    return List.of(Spot.sit(2.5, 1, 3.5, 90), Spot.stand(4.5, 1, 2.5, 180), Spot.sleep(1.5, 1, 1.5, 0));
}
```

- 条子**只是视图**：显示什么由脚本算，本身不存数据。比如「绿宝石条」只是把库存里的绿宝石数显示出来，并不存在一个「绿宝石」属性。
- `Bar.of(语言键, 进度0～1)`、`Bar.of(语言键, 进度, 颜色)`、`Bar.of(语言键, 数值, 最大值, 颜色)`（右边显示「数值/最大值」）。
- **渐变色**：`Bar.gradient(语言键, 进度, 颜色1, 颜色2)`、`Bar.gradient(语言键, 数值, 最大值, 颜色1, 颜色2)`，条子从左到右在两种颜色之间渐变。
- **库存视图**：`Bar.stock(建筑, 语言键, Res.item(Items.EMERALD), 满格数量, 颜色1, 颜色2)`，直接显示这座建筑库存里有多少这种资源（物品、液体、电、自定义都行）。
- `.withText("…")` 换右边的文字。
- `Ring.of(进度)` 是蓝色的，`Ring.of(进度, 颜色)` 自定义颜色。每个住户只有一圈；多个脚本都返回时，按挂载顺序取第一个。
- `Spot` 的坐标是蓝图里的相对坐标（方块中心是 `x.5`），建筑转了方向会自动跟着转；`yaw` 是朝向（0 = 朝南，90 = 朝西）。画出来的只是样子，不是实体。
- 建筑自己的技能（`@Effect`）放在技能栏里，冷却就画在按钮上，不需要另做条子。

## 参数面板 `Param` / `@Button`（像游戏引擎的属性栏）

脚本可以申请一些让玩家调的参数。选中**一个** NPC 或**一座**建筑时，单位面板左边（头像和状态条下面）会出现「参数」一栏：

参数是脚本类里的**静态常量句柄**：

```java
static final Param.Bool OPEN = Param.bool("open", true).order(0);                          // 开关
static final Param.Dbl MEAL = Param.decimal("meal_size", 2.0).range(0.5, 6).step(0.5).order(1)    // 滑动条
        .when((CanteenMeals s, BuildingInstance b) -> OPEN.get(s) ? Usable.ready() : Usable.hidden());   // 关门时藏起来
static final Param.Choice<Menu> MENU = Param.choice("menu", Menu.PLAIN).order(2);            // 选项（枚举）

double size = MEAL.getDouble(this);                 // 读：一次数组读（getInt / getDouble / is 不装箱，get 通用）
MEAL.set(this, 3.0);                                // 脚本自己改也行（按范围、步长修正，会存档）

@Button(when = "hasDiners", order = 3)              // 按钮：点了就调用这个方法
void sendOut(BuildingInstance b) { ... }

Usable hasDiners(BuildingInstance b) {               // 没人时变灰，鼠标放上去显示原因
    return Usable.when(!b.residents().isEmpty(), "param.CanteenMeals.sendOut.empty");
}
```

| 句柄 | 控件 | 说明 |
|---|---|---|
| `Param.integer` / `Param.decimal` | 滑动条 | 限制在 `range(min, max)`，按 `step` 取整（整数至少 1）。拖动调 |
| `Param.bool` | 开关 | 点一下切换 |
| `Param.choice` | 选项 | 左键下一个、右键上一个 |
| 方法 `void x(所属者)` 加 `@Button` | 按钮 | 点了在服务端调用 |

- **SoA**：一个句柄就是这一列，按挂载实例的槽位存（同一个脚本类的参数共用一张槽位表，摘掉的空槽给后来的用）。读是一次数组读；
  整列可以 `forEach((script, v) -> ...)`、`setAll(v)`，别的脚本拿到句柄就能批量改（比如所有铁匠铺的目标库存 ×2）。
- **存档**：调过的值存在这个 NPC / 建筑的挂载实例里（按参数 ID），重载脚本、重进存档都还在；多开的各是各的。ID 改了就回到默认值。
- **变灰 / 消失**：句柄的 `when((脚本, 所属者) -> Usable)`；按钮的 `when` 指向一个返回 `Usable` 的方法（参数是所属者）。`disabled(原因键)` 变灰、点不了；`hidden()` 不显示。
  按钮按下、开关切换后会马上刷新，别的控件可以跟着出现或消失。
- **显示名**：语言键 `param.<脚本名>.<参数 ID>`；枚举的每个值是 `param.<脚本名>.<参数 ID>.<值名>`（没写就显示值名）。也可以 `.label("...")`。
- **谁能改**：能指挥这个 NPC 的人；建筑是它这一方的人（或者 OP）。
- **性能**：只有被玩家选中、正看着的单位才会算参数状态（和技能按钮一起，每几 tick 一次，内容没变就不发）。
  `when` 方法也只在那时调用，所以别在里面做重活。拖动滑动条时客户端先显示，最多每 100ms 发一次。

## 需求 / 供给（调度）

NPC 去哪吃饭、建造缺料去哪拿，都不写在 NPC 或任务里。改成：**谁需要什么**、**谁能提供什么**各自声明，由调度撮合，再派活给 NPC。参考了环世界的工作分配和预约、异星工厂的物流请求、模拟人生的智能物件。

### 资源 `Res`

需求、供给、库存都用 `Res` 说「是什么东西」：

| 写法 | 类别 | 结算 |
|---|---|---|
| `Res.item(Items.STONE)` | 物品 | 库存：守恒，可以搬运或远程转移 |
| `Res.fluid(Fluids.WATER)` | 液体（毫桶） | 库存 |
| `Res.ENERGY` | 电（FE） | 库存 |
| `Res.custom("Mine:mana")` | 自定义库存（存在建筑身上） | 库存 |
| `Res.HUNGER` / `Res.HEALTH` / `Res.MORALE` / `Res.stat("…")` | 状态值 | 只能由服务补上，不能搬 |
| `Res.service("…")` | 服务（治疗、住宿……） | 上门享受 |

**建筑的库存**不只物品：蓝图里能装液体的方块（储罐）、能存电的方块（电池）也算这座建筑的仓储，走 NeoForge 的通用接口，别的模组的储罐、电池也行。自定义资源存在建筑自己身上（会存档）。读写用 `Gdyn.Stocks.amount / put / take(建筑, Res, 数量)`。

### 声明需求和供给

```java
// 建筑脚本：食堂缺小麦（只说要什么，不管谁去拿、从哪拿）
@Override
public void needs(BuildingInstance b, Needs out) {
    long wheat = Gdyn.Stocks.amount(b, Res.item(Items.WHEAT));
    if (wheat < 32) out.need(Res.item(Items.WHEAT), 32 - wheat).urgency(Urgency.NORMAL);
}

// 建筑脚本：食堂提供饱食度，NPC 上门时请它入座
@Override
public void provides(BuildingInstance b, Offers out) {
    out.offer(Res.HUNGER, 空位 * 20).serve((npc, amount) -> { 让它入座; return amount; });
}

// 自己要用的库存别让人搬走
@Override
public boolean shareStorage(BuildingInstance b) { return false; }

// NPC 脚本：额外的需求（饿了要吃饭是内置的，不用写）
@Override
public void needs(GdynNpc npc, Needs out) { ... }
```

- `need(Res, 数量)` 可以接 `.urgency(Urgency.HIGH)`（多急，见下）或 `.priority(数)`，以及 `.via(Channel...)` 限定接受哪些渠道（默认接受搬运和远程）。
- `offer(Res, 数量)` 可以接：
  - `.via(Channel...)`：用哪些渠道提供。库存默认搬运，状态 / 服务默认上门。
  - `.serve((npc, 数量) -> 实际给了多少)`：上门时怎么服务。状态、服务类必须写。
  - `.toAnyone()`：别的阵营也能用（默认只给自己这一方）。
- 内置的需求和供给：
  - 建筑仓储里的物品默认都可以被拿走（`shareStorage` 返回 false 就不给）。
  - 工地缺的材料是需求（减掉建造者背包里已经有的）。
  - NPC 饿了、背包里又没吃的，就需要饱食度，渠道是上门。

### 渠道 `Channel`：怎么送到

| 渠道 | 做法 |
|---|---|
| `HAUL` 搬运 | 有 NPC 去供给方拿，送到需求方（物品）。工地的料由这个工地等料的建造者自己去拿 |
| `VISIT` 上门 | 需求方的 NPC 自己去供给方享受服务（吃饭、治疗） |
| `REMOTE` 远程 | 两边都支持就当场转过去，不用人（以后的线上交易、电网、管道） |
| `WORK` 上工 | 供给方是一个 NPC 的劳动：派这个人去需求方干活（现在是修建筑） |

### 修建筑：要人来修

建筑建好以后又缺了方块（被炸、被挖、方块不对），**不会自己变好**。它会发出「施工」需求（`Res.CONSTRUCTION`，渠道 `WORK`），
一座建筑最多同时派 2 个人。谁来修？提供「施工」的 NPC——模组自带一个库脚本 **`Builder`（建筑工）**，用脚本法杖挂到 NPC 身上就行：

```java
public class Builder extends NpcScript {
    @Override
    public void provides(GdynNpc npc, Offers out) {
        out.offer(Res.CONSTRUCTION, 1).via(Channel.WORK);
    }
}
```

建筑工闲着时调度会派它去：缺的方块变成工地，料照常走工地的需求（建筑工自己去仓库拿）。你也可以写自己的「工程队」脚本，
只要提供 `CONSTRUCTION` / `WORK` 就会被派去修。以后的「自动修复」科技可以做成一个建筑脚本，自己 `provides` 施工——但默认没有。

「要什么」和「怎么送到」是分开的：前期绿宝石靠人搬，后期开了线上交易，只要两边加上 `REMOTE`，建筑和任务都不用改。

### 调度怎么跑

- 每 2 秒收集一次需求和供给，按优先级从高到低，给每个需求找**同一方、最近、还有余量**的供给，选一个两边都接受的渠道。
- 远程的当场转过去。要人跑的就生成一个「活」，**预约**好数量（别人不会再抢这一份），派给一个具体的 NPC。
- NPC **闲着**（或者工地上的建造者在等料）时自己来领活。活都是自主的：玩家一下命令就让开，预约随之释放。30 秒没人领就作废。
- **没有「搬运工」这种身份**：同一方谁闲着、离得近，谁就去搬。工地缺料时先让等料的建造者自己去拿，他们忙不过来，附近的闲人会拿了**送到建造者手上**。

### 多急 `Urgency`

| 档位 | 数 | 例子 | 效果 |
|---|---|---|---|
| `LOW` | 1 | 日常补货 | 有空再说 |
| `NORMAL` | 5 | 一般的建筑需求、修建筑 | |
| `HIGH` | 10 | 工地等料、快饿了 | 能把正在做**更不急的调度活**的人叫走 |
| `CRITICAL` | 20 | 饿得快死了 | 同上，还会找得更远（128 格） |

越急越先配到供给。「叫走」只针对调度派的活（搬运、上门）：**玩家下的命令永远不会被调度打断**，不管多急。
同一档之间不会互相抢人（不然大家都在半路换活）。

## 10. 工具类 `Gdyn` 和常用的东西

`Gdyn` 是专门给写脚本的人用的工具，常用操作一行搞定：

| 分组 | 方法 |
|---|---|
| `Gdyn.Buildings` | `all(level)`、`near(level, pos, 半径)`、`ofType(level, "gdynworld:warehouse")`、`ownedBy(npc)`、`nearestStorage(npc, 半径)`、`at(level, pos)`、`center(b)` |
| `Gdyn.Npcs` | `inArea(level, 中心, 半径)`、`sameSide(npc, 半径)`、`enemies(npc, 半径)`、`residentsOf(b)`（返回 `NpcData`，可以直接改住户） |
| `Gdyn.Items` | `count(物品栏, 物品)`、`put(物品栏, stack)`、`take(物品栏, 物品, 数量)`、`give(npc, stack)` |
| `Gdyn.Stocks` | `amount(建筑, Res)`、`put(建筑, Res, 数量)`、`take(建筑, Res, 数量)`：建筑的库存（物品、液体、电、自定义） |
| `Gdyn.World` | `faction(npc)`、`faction(level, b)`、`owners(level, 区块)`、`isMine(npc, 区块)`、`hostile(a, b)` |
| 其他 | `Gdyn.later(level, tick 数, () -> ...)` 延迟执行；`Gdyn.say(npc, "hurt")` 让 NPC 说话；`Gdyn.fail(npc, "语言键")` 失败并说原因；`Gdyn.log("...")` 写日志 |

**NPC（`GdynNpc`）**，它本身就是原版的生物，原版方法都能用（`getHealth`、`heal`、`addEffect`、`getMainHandItem`……），另外有：

| 方法 | 说明 |
|---|---|
| `backpack()` | 背包（标准物品栏 `IItemHandler`） |
| `storeLoot(stack)` | 往背包里塞东西，返回放不下的部分 |
| `currentTask()` / `setTask(task)` / `queueTask(task)` | 当前任务；换任务；排队 |
| `freeToReact()` | 闲着（没在做命令） |
| `activity()` / `phase()` | 当前在干什么（大类 / 具体阶段） |
| `owner()` / `faction()` / `ownerKey()` | 主人、阵营、归属键（同一方的东西归属键一样） |
| `fail(语言键, 参数...)` | 失败并说原因（见第 11 节） |
| `getPersistentData()` | 会存档的数据（见第 3 节） |

**建筑（`BuildingInstance`）**

| 方法 | 说明 |
|---|---|
| `id()` / `typeId()` | 这座建筑的 id / 建筑类型 id |
| `origin()` / `rotation()` / `bounds()` | 位置、朝向、范围 |
| `owner()` / `faction(factions)` / `ownerKey(factions)` | 主人、阵营、归属键 |
| `completeness()` | 完成度 0～1 |
| `activated()` / `functional()` / `demolishing()` | 建好过 / 现在能运作 / 正在拆 |
| `residents()` | 住户（存档数据） |
| `storage()` | 仓储（见下） |
| `level()` | 所在维度 |

**仓储**：`building.storage()` 是这座建筑**蓝图里画了容器的位置**上那些容器（箱子、仓储箱……）合在一起的一个物品栏：

- 玩家手动打开、漏斗、NPC 存取，动的都是同一批物品。
- 玩家自己在建筑里另外放的箱子**不算**。蓝图位置上的容器被换掉或拆掉，那一个也不算了。
- 没有容器的建筑，`storage().getSlots()` 是 0。

**阵营**：NPC 归生成它的玩家（主人），默认跟随主人的阵营；建筑也一样。不同阵营的 NPC 互相是敌人。

### 效果库 `Fx`

放技能时的扩散菱形、点地标记、瞄准准星都是效果库里的「效果」。脚本可以直接播内置的，也可以自己做：

```java
// 定义一个（比如在 onAttach 里；定义一次就会同步给所有玩家，重载脚本时清空，会再定义）
Fx.define("Mine:shockwave", Fx.create()
        .ring().size(0.5F, 5).alpha(1, 0).time(0, 500)                  // 第一层：一圈快速扩大的环
        .diamond().size(1, 3).alpha(0.8F, 0).time(150, 600).spin(90));   // 第二层：晚一点出来、边转边变大的菱形

Fx.on(npc, "Mine:shockwave", 0xFFFF453A);       // 在 NPC 脚下播（跟着它走）
Fx.at(level, pos, Fx.BURST, 0);                 // 在一个点播内置的「爆开」

// 自己的准星：屏幕上以像素为单位，要 loop
Fx.define("Mine:sniper", Fx.create().ring().size(10, 8).alpha(1, 1).time(0, 800).thickness(1)
        .cross().size(5, 5).alpha(1, 1).time(0, 800).thickness(1).loop());
@Effect(target = TargetType.UNIT, reticle = "Mine:sniper", castFx = "Mine:shockwave")
```

- **内置**：`Fx.CAST`（两圈扩散的菱形）、`Fx.PING`（收缩的方框）、`Fx.BURST`（爆开），准星 `Fx.RETICLE_BRACKETS / CIRCLE / CROSS / DIAMOND / ARROW`。
- **一层的写法**：先选图形 `ring()` `diamond()` `square()` `cross()` `brackets()` `arrow()` `dot()`，或者 `lines(x1,y1,x2,y2,...)` 自己画（-1～1 的方块里）。然后可以接：
  - `size(从, 到)`：大小变化；
  - `alpha(从, 到)`：透明度变化；
  - `time(第几毫秒开始, 持续多久)`；
  - `spin(每秒转几度)`；
  - `color(ARGB)`：这一层固定颜色（不写就用播放时给的颜色）；
  - `thickness(粗细)`。
- 地上的效果以「格」为单位，屏幕上的（准星）以「像素」为单位。播放时颜色给 0 就用效果自己的颜色。

## 11. 失败原因

做不成的事一定要说原因。失败的原因会：

- 在主人的控制界面光标旁弹红字（同样的连着来只显示一条，后面加 ×N）；
- 记在 NPC 身上，鼠标停在它上面时的信息里显示「最近失败」。

脚本里这样做：

- `npc.fail("语言键", 参数...)` 或 `Gdyn.fail(npc, "语言键")`：直接报失败。
- 任务：实现 `NpcTask` 的 `succeeded()` 返回 false、`failReason()` 返回语言键，任务结束时自动报。
- 技能、交互：判断返回 `Usable.disabled("语言键")`，那个语言键就是原因（见第 5 节「两步判断」）。

## 12. 给 LLM 的说明（让 AI 知道在干什么）

NPC 说的台词可以由 LLM 写。脚本告诉 AI「这是在干什么」，台词就会贴着这件事说：

- **技能**：`@Effect(llm = "他背着 TNT 跑去点燃")`，或者在类形式里重写 `llm(owner, target)` 返回一句话。NPC 放这个技能时会喊一句，AI 照着这句说明写台词。没写就用技能的说明（`.desc`）。
- **NPC 脚本**：重写 `llmContext(npc)`，返回这个 NPC 是谁、在干什么（比如「他是铁匠，正在打铁」）。它说的所有台词都会带上这句。
- 两者都可以写一句话，也可以写语言键（会翻译成玩家的语言）。
- 台词按这句说明分别缓存，所以**别放每刻都在变的数字**（比如坐标、血量），不然缓存没用，会一直请求 AI。
- 没开 LLM 时用内置台词。

## 13. 文字和语言文件

所有显示的文字都写在 `lang/zh_cn.json`、`lang/en_us.json` 等文件里，**不要写死在代码里**。服务端会把它们同步给玩家，改了保存就生效。

| 键 | 用途 |
|---|---|
| `script.<脚本名>` | 脚本名称（脚本法杖里显示） |
| `effect.<脚本名>.<技能id>` | 技能名称 |
| `effect.<脚本名>.<技能id>.desc` | 技能说明（鼠标悬停） |
| `interaction.<脚本名>.<方法名或类名>` | 交互名称（右键菜单） |
| `phase.gdynworld.<phase>` | 任务阶段（NPC 在干什么） |
| 其他 | `reason`、条子的名字之类自己起名，建议带上脚本名 |

没写的键会直接显示键名，一眼就能看出漏了哪个。

## 14. 出错、重载和性能

- **自动重载**：保存任意脚本或语言文件后，大约 2 秒内自动重新编译加载。也可以手动 `/gdyn scripts reload`。`/gdyn scripts list` 列出已加载的脚本。
- **编译错误**：写进日志，并发给在线的管理员；脚本法杖里出错的脚本标红，并显示前几行错误。游戏不会崩溃，其他脚本照常运行。
- **运行时报错**：
  - 某个事件方法抛异常，只关掉**这一份挂载的这个事件**，并写日志。
  - 技能报错就关掉这个技能，按钮提示「技能出错了」。
  - `@Update` 报错就关掉这一份的这个方法。
  - 重新加载后都会恢复。
- **性能**：
  - 没重写的事件不调用。
  - 被动技能、`@Update` 只在到点时调用。
  - 很多 NPC 都要做的区域性的事，用 `region` 只叫一个负责人。
  - 远离玩家时不用跑的，加 `nearPlayers`。
  - 交互和技能的 `when`、`bars`、`residentRing` 会被经常调用（刷新按钮、菜单、界面），里面别做很重的事。比如别每次都遍历所有建筑，可以缓存一下。

## 15. 示例

`examples/` 里的示例：

- `Regeneration`（NPC）：被动自愈 + 主动技能「背水一战」+ 击杀 3 次重置冷却。
- `Medic`（NPC）：选单位的「治疗」（有施法距离，会走过去）、选地点的「集合」（走到了才开始冷却）、分区的 `@Update`。
- `Courier`（NPC）：「送货」返回任务，卸完货才开始冷却；捡够 64 个物品会自己去送（`onPickUp`）。
- `EnergyOutput`（建筑）：运作时每 10 秒往仓储放红石；交互「取走红石」，右键让 NPC 去拿。
- `TrainingCamp`（建筑）：住户各自训练（`@Update` + 住户数据）、住户光圈、自定义条、住户显示。
- `Empty`：空脚本。

这些文件只在缺失时才会重新生成，可以随便改；删掉就会恢复成原样。
