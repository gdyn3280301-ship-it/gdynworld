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

## 0. 脚本包

外置的东西都按**包**放，一个包就是一个能整体拖进拖出的文件夹（或 zip）：

```
<游戏目录>/gdynworld/packs/          全局包：所有世界都有
<存档>/gdynworld/packs/              世界包：只在这个世界有，和全局包同 ID 时用世界里的
  mypack/  （或 mypack-1.0.0.zip，zip 根目录或唯一的顶层文件夹里有 pack.json）
    pack.json
    server_scripts/   服务端脚本         ID mypack:路径
    client_scripts/   客户端脚本（随服务器发给客户端）
    shaders/          着色器             ID mypack:路径
    assets/           贴图、模型、音效   ID mypack:skins/x 等
    lang/             语言文件 zh_cn.json、en_us.json
    blueprints/       蓝图 .nbt          ID mypack:路径
    vfx/              组合特效 .json     ID mypack:名字
    tests/            脚本测试，普通游戏不加载
```

```json
{
  "id": "mypack",
  "version": "1.2.0",
  "apiVersion": "0.3",
  "name": "我的玩法",
  "side": "both",
  "depends": { "mylib": "^1.0.0" },
  "optionalDepends": { "otherpack": ">=0.2" },
  "after": ["visuals"],
  "exports": ["mypack.api.*", "shaders/common/*"],
  "permissions": ["file"]
}
```

- `id`：小写字母、数字、`_ . -`，就是这个包里所有内容的命名空间。不能和模组 ID、`core`、`minecraft` 重名。
- `version`：`主.次.补丁`。`apiVersion` 写这版游戏的脚本 API 版本（现在是 `0.3`），对不上整个包不加载。
- `depends` / `optionalDepends`：版本范围支持 `*`、`1.2.3`、`^1.2`、`~1.2.3`、`>=1.0 <2`、`1.x || 2.x`。缺依赖、版本不对、依赖成环的包整个不加载，`/lordera packs` 里能看到原因（连带依赖它的包）。可选依赖装了就先加载，没装不影响。
- `after`：只排顺序，不要求装。
- `side`：`both`（默认）、`server`（客户端脚本、着色器、素材不发给客户端）、`client`。
- 包的脚本只能用到自己和声明过的依赖包里的类，用了别的包的类会报编译错误。所有包里类的全名不能重复（用自己的 Java 包名，比如 `mypack.xxx`）。
- `exports`：别的包能用这个包里的什么。类写全名（内部类跟着算），着色器写 `shaders/路径.glsl`，末尾的 `*` 表示下面的全部。不写就全部开放，写了就只开放列出来的，写空列表是全都不开放。没导出的类，别的包代码里写到它的名字就报编译错误；只是拿到一个没导出类型的返回值、没写它的名字，不算。
- `permissions`：这个包打算用的敏感能力，写给装包的人看：`file` 读写文件、`net` 联网、`process` 启动外部程序、`reflect` 反射和加载类、`native` 本地代码、`thread` 开线程、`exit` 关游戏、`command` 执行命令、`players` 管理员 / 封禁 / 踢人、`packet` 直接收发网络包、`chunk` 强制加载区块、`render` 改渲染流程。OP 用 `/lordera packs audit [包]` 看每个包实际用了哪些，没写在这里的标黄，鼠标放上去看是哪些脚本。**这只是清单，不拦任何东西**：脚本不在沙盒里，绕一道（反射、调别人的方法）就看不出来。只装信得过的人写的包。
- 语言键不强制带包前缀，但建议都写成 `script.mypack.xxx` 这样，免得和别的包撞。
- 游戏里写文件的地方（OP 上传、法杖存蓝图、`/lordera asset` 下载）写进可写包 `local`（`packs/local/`，没有自动建）。zip 包只读。
- `/lordera packs`：列出包、所有者和问题（不是 OP 只列自己的）；`/lordera packs enable|disable <包> [world]`：开关（记在全局或世界目录的 `packs.json`）；`/lordera packs reload`：重扫并重载。
- 包目录里的文件改了自动重载，跟以前一样。
- **谁能改哪个包。** OP（二级）都能改。其余玩家只能改自己是**所有者**的包：`/lordera packs owner add|remove <包> <玩家>`（OP）授权，记在包所在目录（全局或世界）的 `owners.json`；`/lordera packs mine` 看自己的包。服务端设置「脚本包 → 每人可建几个包」（默认 0）大于 0 时，玩家能 `/lordera packs create <ID> [world]` 自己建空包、自己是所有者；OP 建的包不登记所有者。上传（`ScriptImport`，含创造附属的同步）按每个文件路径开头的包 ID 判断，有一个包没权限整批拒绝。
  - **注意**：包里的 Java 脚本在服务器上不受限制地运行，客户端脚本会发给信任这台服务器的客户端。给谁所有者权限，就等于让他在服务器上跑代码，只给信得过的人。

## 1. 快速开始

包的 `server_scripts/` 里每个 `.java` 文件就是一个外置脚本。下面用自动建好的可写包 `local`（`<游戏目录>/gdynworld/packs/local/server_scripts/`）。

1. 新建 `mine/Hello.java`：

   ```java
   package mine;                                  // 包名随意，和文件夹对应即可

   import com.gaodynasty.gdynworld.api.script.Effect;
   import com.gaodynasty.gdynworld.api.script.NpcScript;
   import com.gaodynasty.gdynworld.api.script.Skill;
   import com.gaodynasty.gdynworld.api.script.SkillTarget;
   import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
   import com.gaodynasty.gdynworld.internal.npc.ai.Node;

   public class Hello extends NpcScript {        // 脚本 ID = local:mine/Hello，显示名 = 类名 "Hello"
       @Effect(interval = 200)                    // 被动技能 "Wave"：每 200 tick（10 秒）一次
       public static class Wave extends Skill<GdynNpc> {
           @Override
           public Node task(SkillTarget t) {
               t.actor(GdynNpc.class).swing(net.minecraft.world.InteractionHand.MAIN_HAND);
               return null;
           }
       }
   }
   ```

2. 保存。大约 2 秒后服务端会自动编译加载（只重编改了的和受影响的脚本）。
3. 拿 **脚本法杖**（创造物品栏，需要管理员权限）**右键一个 NPC**，在左边列表点 `Hello` 加到右边，点「保存」。
4. 这个 NPC 每 10 秒挥一下手。

建筑脚本也一样，只是继承 `BuildingScript`，然后用脚本法杖**右键一座建筑**。脚本会挂到这种建筑的**类型**上，同类型的建筑都会运行它，每座建筑各有一份（各自的参数、冷却）。

## 2. 写代码的环境（IntelliJ）

用 IntelliJ IDEA 打开 领主纪元 主 Gradle 工程时，开发版脚本目录 `run/gdynworld/packs/local/server_scripts/` 和核心内置脚本 `src/main/resources/lordera_scripts/` 会作为 `gameScripts` 源码集导入，有代码检查、补全和跳转。首次设置后重新加载 Gradle 项目。

- 游戏每次启动都会在 `gdynworld/packs/` 里重新生成 `scripts.iml` 和 `.idea/`（每个文件夹包的 `server_scripts/`、`client_scripts/` 都是源码目录），在 IntelliJ 里打开 `packs/`，依赖就是当前运行的游戏的全部 jar。
- 装了创造附属，输入 `/lordera_creation ide`，会在 `gdynworld/ide/` 生成一个更细的 IDEA 工程：一个包一个模块，只看得到自己依赖的包，写错依赖当场标红；模组自带的脚本也抄了一份能跳转（改它不影响游戏）。`/lordera_creation ide gradle` 在 `gdynworld/ide-gradle/` 生成 Gradle 工程。加了包、改了依赖、换了模组版本就再输一次。你改过的工程文件不会被覆盖，`lordera/` 文件夹里的每次重写。
- 第一次打开时，如果提示选 SDK，选 **Java 21**。
- `out/`、`build/` 和以 `.` 开头的文件夹不会被当成脚本。

脚本用的东西大多在 `com.gaodynasty.gdynworld.api.script` 包里。

## 3. 脚本：来源、ID、挂载、规则 / 维度脚本

**来源和 ID**

| 来源 | 放在哪 | ID 例子 |
|---|---|---|
| 本体内置（`core`） | 模组 JAR 的 `lordera_scripts/`（源码） | `core:Builder`、`core:BuildingBasics` |
| 附属内置（附属的模组 ID） | 附属 JAR 的 `lordera_scripts/` | `lordera_combat:Conquest` |
| 脚本包（包 ID） | `gdynworld/packs/<包>/server_scripts/`（全局或世界） | `local:mine/Hello`、`mypack:boss/Dragon` |

脚本 ID = `来源:相对路径`，稳定、跨重载。显示名和语言键用类名（所有来源里类名不能重名）。

**继承决定挂到哪**

| 基类 | 挂在哪 | 说明 |
|---|---|---|
| `RuleScript` | 全服一份 | 改全局规则（「世界脚本」）。优先级最高，钩子和改写对所有 NPC / 建筑生效。数据列、阵营规则、默认玩法写在这里 |
| `DimensionScript` | 一个维度 | 这个维度里的规则，优先级在规则之下、建筑 / NPC 之上 |
| `BuildingScript` | 建筑（按类型） | 建筑的技能、交互、需求供给、界面 |
| `LivingScript<E>` | 任何活体：玩家、原版和其他模组的生物、NPC | 通用效果（瘟疫、闪电、吸血……）写一份，谁都能挂 |
| `MobScript<E>` | 任何 `Mob`：原版和模组的怪、NPC | 比 `LivingScript` 多了 `Mob` 才有的回调（`doHurtTarget`、`setTarget`）；Boss、精英战斗写在这层 |
| `NpcScript` | 只挂 NPC | NPC 独有的玩法：背包、建筑、调度（`processes` / `acceptsJob`） |
| `PlayerScript` | 只挂玩家 | 玩家独有的：技能栏、按键相关 |

实体脚本照原版的继承分层（`NpcScript extends MobScript<GdynNpc>`，`PlayerScript extends LivingScript<ServerPlayer>`）：

```
LivingScript<E>      任何 LivingEntity
 ├── PlayerScript    只挂玩家
 └── MobScript<E>    任何 Mob（恶魂、史莱姆、僵尸、其他模组的怪、NPC）
      └── NpcScript  只挂 NPC
```

写在哪一层，就能挂到那一层及以下的实体上。同一份 `LivingScript<LivingEntity>` 挂给僵尸、玩家、NPC 都生效，想对 NPC 多做一点就自己判断 `if (e instanceof GdynNpc npc)`。
原版和模组生物、玩家的挂载列表跟着实体存档。限时效果用 `EffectScript.of` 构造，再用原版 `addEffect` 施加。OP 选中玩家按 Q+J 编辑常驻挂载。
**默认启用的脚本只对 NPC 生效**（玩家脚本对玩家），不会自动挂到原版生物身上；没挂脚本的原版生物零开销。

**挂载实例**

- 每份挂载有**持久 ID**，自己存参数（`Param`）和状态（技能冷却），重载、入住、读档都不丢。改过的脚本（和依赖它的）重载后换新对象，普通字段回到初始值；没改的脚本对象原样留着。
- `@Script(defaultOn = true)`：默认启用。规则 / 维度脚本第一次出现时自动挂上一份；NPC / 建筑脚本自动挂到每个 NPC / 每座建筑上。被 OP 关掉以后不会再自动挂回来。默认是不启用。
- `@Script(multi = true)`：允许同一个宿主挂多份，技能用 `挂载ID:技能` 区分。默认单开（再挂一次还是原来那份）。
- **NPC 有两种状态**：在世界里是实体（`GdynNpc`）；住进建筑后没有实体，但它在**数据表**里的那一行还在（第 16 节），`@Update(state = DATA / BOTH)` 照样对它运行。

**生命周期方法**（不是原版回调的才用重写）：`onAttach` / `onDetach`（四种脚本都有）；建筑脚本还有 `onTick`、`onWorking`、`onBroken`、`canResidentEnter`、`onResidentEnter`、`onResidentLeave`、`residents`、`harassable`、`processes` / `shareStorage`；NPC 脚本还有 `processes` / `acceptsJob`；规则脚本、维度脚本还有 `keepRecord`（第 16 节）。仲裁不是方法，是修改点 `tree:lordera:tree/edit` 上的钩子（第 8 节「仲裁」）。

## 4. 钩子（原版回调）和编译期改写

**按层能用的回调。** NPC 能挂下面列的全部回调。`LivingScript`、`MobScript`、`PlayerScript` 只能用这一层的实体都有入口的（写了别的挂载时报错，提示改写成 `NpcScript`）：

| 层 | 回调 |
|---|---|
| `LivingScript` / `PlayerScript`（所有活体） | `tick`、`aiStep`、`hurt`、`actuallyHurt`、`die`、`heal`、`setHealth`、`knockback`、`addEffect`、`canBeAffected`、`isInvulnerableTo`、`swing(hand, updateSelf)`、`jumpFromGround`、`travel`、`canAttack(LivingEntity)`、`killedEntity` |
| `MobScript`（所有 `Mob`） | 上面的，加 `doHurtTarget`、`setTarget` |

原版生物的入口包住的是原版基类那一段：某个怪重写了这个方法又没调 `super`，这一层的钩子就碰不到它。钩子的第一个参数写这一层的类型（`LivingEntity` / `Mob` / `ServerPlayer`）。规则、维度脚本的钩子只作用在 NPC 上。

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

### 写法：技能字段和内部类

可复用的技能类可以直接放在实例字段上，字段名就是技能 ID。参见 `demo/parts/Archer.java`。只在一个脚本里使用时，也可以像下面这样写一个标有 `@Effect` 的 `Skill` 内部类，类名就是技能 ID。方法上标 `@Effect` 会直接报错。

```java
@Effect(interval = 100)                         // 被动：每 5 秒，受伤时回 1 血
public static class Regen extends Skill<GdynNpc> {
    @Override public SelectionSpec selection() {
        return SelectionSpec.root().ownerCheck((GdynNpc npc) -> Usable.when(npc.getHealth() < npc.getMaxHealth(), ""));
    }
    @Override public Node task(SkillTarget t) { t.actor(GdynNpc.class).heal(1.0F); return null; }
}
```

```java
@Effect(cooldown = 600, costs = @Cost(column = "lordera_combat:mana", amount = 30))
public static class LastStand extends Skill<GdynNpc> {
    @Override
    public SelectionSpec selection() {
        return SelectionSpec.root().ownerCheck((GdynNpc npc) ->
                Usable.when(npc.getHealth() < 10.0F, "effect.Regeneration.LastStand.reason"));
    }
    @Override public Node task(SkillTarget t) { /* 每个人做什么：t.actor(GdynNpc.class) */ return null; }
}
```

- 技能 id 是**类名**。类继承 `Skill<GdynNpc>` 或 `Skill<BuildingInstance>`。每次挂载一个技能对象，字段各算各的。
- 条件不写在注解里：「能不能点」写在根节点 `ownerCheck`，目标条件写在节点上（`.where((所属者, 候选) -> Usable)`）。
- 可以重写的方法：

  | 方法 | 作用 |
  |---|---|
  | `cast(target)` | **整批**：怎么派人（默认整批一个共享任务），见「整批发动 `Casters`」 |
  | `selection()` 的 `check` / `apply` | **根节点**和每个节点：判断能不能往下走、执行自己的逻辑（默认剔掉放不了的人），见「根节点」 |
  | `task(target)` | 每个执行者做什么（`target.actor(...)` 是他）：马上生效的直接做、返回 null；要做一会儿的返回任务 |
  | `selection()` 的 `ownerCheck(...)` | 单个技能拥有者是否可用（按钮亮 / 灰 / 隐藏） |
  | `selection()` | 参数选择树，见「参数选择树」 |

- **注解的每一项都是一个同名方法的简写**（见「参数一览」）。写在注解里就用注解的值，**不再调用那个方法**；没写的才调用方法（默认实现就是注解的默认值）。
  比如 `@Effect(cooldown = 300)` 和 `@Override protected int cooldown() { return 300; }` 等价；要按挂载时的状态算就写方法。挂载时解析一次，内核只读解析结果（`skill.spec()`），不读注解。
- **身体部位不在技能上声明**：技能返回的节点自己报要占的部位（`Nodes.uses(部位, 节点)`、移动占腿等）；马上生效、返回 null 的不占。要走过去的技能走的时候占腿，到了以后按返回的节点申请。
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
    if (site == null) site = casters.findGroup("mylib:dig", at);
    if (site == null) site = casters.newGroup("mylib:dig", at, npc -> Tasks.of(...));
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
| `together()` / `together(组)` / `together(组, 参数)` | 一组人一个分组（每人走到施法距离内各自放）。分几次调就分几组 |
| `findGroup(种类, 身份)` | 查一个还有效的分组，没有返回 null |
| `newGroup(种类, 身份, 每人的子树)` | 新建分组，返回 ID |
| `join(分组ID 或分组, 组)` | 按这次命令的入队方式加入；分组还在不在、资格、人满没满，轮到时再查 |
| `group(id)` / `groups(类型, 条件)` / `create(工厂)` / `add(分组)` | 按 ID 取、按类型查、用工厂建、登记一个自己 new 的分组 |

- **复用不复用同目标的分组由 `cast` 决定**，内核不会按键自动合并。
- 建筑发动的技能不会走、不加入任务：`together` 就是每座建筑当场放。
- 无目标、不排队、不用走过去的技能（原来的「瞬发」）是**零资源的并发任务**：不打断手上的事；放出来要用身体部位时再按部位仲裁（见第 8 节「身体部位」）。

### 注解就是系统帮你写选择树

`@Effect` 里和选择、权限有关的字段不直接写死在内核里，而是生成选择树（`Skill.tree()` = 你在 `selection()` 写的 + 注解生成的），内核只读这棵树：

- `target`（单位、点、建筑）：树里没有节点时生成一个隐式目标节点。客户端照常单目标瞄准（范围、准星、模式不变），服务端按这个节点复核目标。

所以想改逻辑就改选择树：自己写 `selection()`，或者编译期改写它。

**注解里写了的项才算写了。** 判断看的是类文件里实际写出来的注解成员（不是「和默认值不一样」）：`@Effect(cooldown = 0)` 也算写了，用 0、不调 `cooldown()` 方法；没写的才调同名方法。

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
Node t = Effects.task(npc, "Smith.Forge", SkillTarget.none(npc.position()), false);   // false：不查冷却和消耗、不扣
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

- 参数从根下的子节点开始，按顺序一个个选；模式节点可以分支。条件写在节点上，自定义条件用 `.where((所属者, 候选) -> Usable)`（只能服务端判断，客户端选的时候会问服务端）。
- 选的过程中不算冷却、不扣东西；确认后才提交。`recheckOnChange()`：选的途中状态会变（目标血量、存活）时重验已选的。
- 放的时候从 `target.args()` 取：`args().entities("targets")`、`args().is("mode", "enemy")`。
- `@Effect(target = ...)` 是只有一个节点的树的简写；要自定义条件就自己写节点（`Select.units("target").where(...)`）。

| 返回 | 意思 |
|---|---|
| `Usable.ready()` | 能用 |
| `Usable.disabled("语言键")` | 不能用：按钮变灰，鼠标指着、点了都会说这个原因 |
| `Usable.hidden()` | 按钮根本不显示（比如没学会、不是这个职业） |
| `Usable.when(条件, "语言键")` | 条件成立就 ready，否则 disabled |

根节点通过 `admit(...)` 读取拥有者条件、冷却和消耗。`ownerCheck(...)` 只写这个技能额外的拥有者条件。

### 落点标记 `ReleaseMarkers`

选的时候在地上画「这招会落在哪」，写在选择树上，跟着树一起发给客户端，客户端每帧按已经选好的参数算位置（单位按插值位置，跟着走）：

```java
SelectionSpec.root().then(Select.mode("mode")
        .branch("enemy", Select.units("targets").enemies().exactly(5))
        .branch("ally", Select.units("targets").allies().exactly(3)))
    .markers(ReleaseMarkers.of(
        ReleaseMarkers.averageOf("targets").when("mode", "enemy").needs(5).radius(3),
        ReleaseMarkers.follow("targets").when("mode", "ally")));
```

`at(点参数)` 固定在选的点上，`follow(单位参数)` 每个单位脚下一个，`averageOf(单位参数)` 选中单位的平均位置一个，`casters()` 每个发动者脚下一个。
`.when(模式节点, 值)` 只在那个分支画，`.needs(n)` 选够 n 个才画，`.radius` / `.color`（0 = 技能颜色）改样子。只画样子，不影响服务端复核和 `cast`。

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
for (Skill<?> s : Skills.withTag(ally, Parts.ATTACK)) {   // 附近友方的攻击类技能（含近战、远程）射程 ×2
    s.attributes().modify(SkillAttributes.RANGE, "mymod:aura", AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0);
}
// 撤掉：s.attributes().removeSource("mymod:aura")，别的来源和基础值都留着
```

### 技能语义：标签、查询、光环、事件

- **标签 `Parts`**：`@Effect(tags = {Parts.RANGED, Parts.AREA})`。标签有上级：近战、远程算攻击，控制算减益，
  所以 `hasTag(Parts.ATTACK)` 也认近战技能。核心标准标签：`attack` `melee` `ranged` `heal` `buff` `debuff` `control` `defense`
  `mobility` `summon` `magic` `area` `projectile` `utility` `unavoidable` `rapid`（不带命名空间，直接写字符串也行）。附属登记自己的：
  `Parts.register("mymod:fire", "part.mymod.fire", Parts.MAGIC)`（火系算魔法）。按钮悬停提示会列出标签名。
  内置的移动是 `mobility`，攻击是 `attack`，挖掘和快速建造是 `utility`。
- **查**：`Skills.of(实体)` / `withTag(实体, 标签)` / `has(实体, 标签)` 收 NPC、玩家、挂了脚本的原版生物；
  `Skills.near(level, 中心, 半径, 实体筛选, 标签)` 查范围里谁带着哪类技能（查一次区域实体，按间隔调）。
- **限时修饰 `SkillAuras`**：光环、阵地加成这种「在范围里就有、离开或到期就撤」的修饰。
  `SkillAuras.apply(来源, 实体, 标签, 属性, 算法, 数值, 刻数)` 或 `around(level, 中心, 半径, 筛选, 来源, 标签, 属性, 算法, 数值, 刻数)`：
  同一来源再施加只更新数值和截止时间，到期自动撤（按到期队列，每刻只看队首），提前撤用 `remove`。
  冷却上限的修饰从下一轮冷却开始算，正在倒数的这一轮不变。
- **事件**：`Skills.USED.on(u -> ...)`（`Signal`，见「事件与状态」）：技能**生效**（扣消耗、开始冷却）那一刻发，`u.owner()` 是 NPC / 玩家 / 原版生物 / 建筑，
  `u.hasTag(Parts.HEAL)` 判断类型。没人听时不花开销。「要打过来了」不在这里，见下一节「预告」。
- **标签按位判断**：标签第一次出现时分一个位号，上级关系算成位，`hasTag` 是一次按位与。一组标签用 `PartSet`
  （`PartSet.of(...)`、`has`、`any`、`all`、`with`、`without`），技能的是 `skill.spec().tagSet()`。标准标签还有 `unavoidable`（必中）。

```java
@Update(interval = 20)   // 军旗：12 格内友方的攻击技能射程 ×2，离开 30 刻后失效
public void banner(GdynNpc self) {
    SkillAuras.around((ServerLevel) self.level(), self.position(), 12, e -> Sides.relation(self, e) == Relation.ALLY,
            "mymod:banner", Parts.ATTACK, SkillAttributes.RANGE, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, 1.0, 30);
}
```

### 预告 `Intents`：要打过来了（画面、AI、命中一份定义）

一个技能可以有好几段子行为（蓄力 → 射一箭 → 砸一圈），每段各自宣告「打这里，几刻后落下」。同一份声明三个用途：
**客户端画出来**（默认地面红圈，不用另放预警特效）、**AI 收到 `onThreat` 决定躲不躲**、**落地时按同一个形状算命中**。画的范围就是打的范围。

**声明**（静态常量，所有施放共享一份）：

```java
static final IntentSpec SLAM = IntentSpec.of("mymod:slam")
        .shape(IntentShapes.circle(4))                       // 形状：unit / circle / ring / line / cone，或者自己实现 IntentShape
        .tags(Parts.AREA, Parts.UNAVOIDABLE)         // 这一段的标签（必中：躲闪默认不躲）
        .color(0xFFFF4020);                                  // 默认外观的颜色
// 外观可选：.look("local:my_warn", Shaders.ground(4))   自己的着色器（Progress = 预告进度）
//          .look("mymod:glyph")                         客户端脚本 ClientIntents.look 登记的画法
//          .noLook()                                    不画（客户端还是知道，HUD 能用）
// 谁看得见：.visibleTo(Visible.ALL / CASTER_SIDE / TARGETED / NONE)，或者 .visibleTo((intent, player) -> ...)
// AI 不知道：.hiddenFromAi()（偷袭、陷阱）
```

**发**：

```java
Intent i = Intents.announce(SLAM, npc, npc.position(), npc.getLookAngle(), 20)   // 20 刻后落地
        .onImpact(hit -> hit.hitEnemies().forEach(e -> e.hurt(npc.damageSources().mobAttack(npc), 8)));
Intents.announce(BOLT, npc, enemy, 16);           // 冲着一个目标：跟着它走（lock() 锁定位置）
```

- 句柄 `Intent` 可以存、可以放进 lambda：预告结束以后 `alive()` 是 false，读到的都是空值。
- 读：`pos` `dir` `end`（线的终点）`progress` `ticksLeft` `caster` `target` `tags` `covers(实体)` `hits()` `hitEnemies()`。
- 改：`move` `face` `follow` `lock` `target` `retime(刻)` `param(i, 值)`（同步给客户端），同一刻改几次只同步一次。
- 结束：到点自动落地（`onImpact`），`impactNow()` 提前落地（箭真的射出去了），`withdraw()` 撤回（`onWithdraw`）。
- 行为树里：`Intents.during(ref, me -> Intents.announce(...), 子节点)`：开始时预告，被打断或失败就撤回，成功结束不撤。
  后面的步骤用 `ref.get()` 读这次的预告。

**AI 反应**：实体脚本（任何 `LivingScript`）写 `onThreat(自己, 预告)`，预告刚发、挪动、改时间时，范围里的（和目标本人）被调用。
在里面约一个反应：

```java
@Override
public void onThreat(GdynNpc me, Intent i) {
    if (i.hasTag(Parts.UNAVOIDABLE) || !i.hasTag(Parts.ATTACK)) return;
    i.react(me, 4, () -> { if (i.covers(me)) sidestep(me, i); });   // 落地前 4 刻；同一个人再约是替换
}
```

预告撤回、改时间、自己没了，约好的反应都跟着处理。`Intents.covering(实体)` 主动查现在有哪些预告罩着它（走位避开用）。

**客户端**：核心只收和算进度，画法全在客户端脚本（内置 `core:BasicTelegraph` 给圆、环、线、扇形、单体登记了默认画法，
用内置着色器 `gdynworld:telegraph`；还会在快被打中时屏幕边缘泛红，可关）：

- `ClientIntents.shape(种类, (intent, draw, partial) -> ...)`：某种形状默认怎么画（自定义形状在这里登记）；
- `ClientIntents.look(ID, ...)`：服务端声明 `look("ID")` 的用这个画；
- `ClientIntents.onShow` / `onHide`（第二个参数：落地还是撤回）、`all()`：HUD、屏幕边缘箭头、音效、落地特效；
- `ClientIntent`：`pos(partial)`、`progress(partial)`、`ticksLeft`、`coversMe()`、`shape()`、`tags()`、`color()`、`param(i)`。

**开销**：声明建一次；每个预告是核心表里的一格（数组，槽位复用，不是对象池里的对象），反应在时间轮上；
只通知覆盖区块（最多 9×9）里挂了 `onThreat` 的实体，没有脚本写 `onThreat` 时根本不找人；只发给 96 格内看得见的玩家，
声明每人每个版本只发一次，之后每次只发位置和时间，进度客户端自己算。现在的限制：预告开始以后才走进 96 格的玩家看不到这一次。

示例（创造附属 `demo/`）：`ChargedShot`（锁定位置预告一条线，出手时 `impactNow`）、`Dodge`（落地前侧跳出范围，不躲必中和近战）、
`TripleStrike`（横扫扇形 → 突刺直线 → 震地圆形必中、换了着色器外观）。

### 冷却什么时候开始

**冷却和消耗只在技能真正生效那一刻、从放的那个人自己那份扣**：

- 目标在 `range` 之外：先走过去（只占腿），到了再检查一遍，才放、才扣。走不到就失败，什么都不扣。
- 返回 `Node` 的（或重写了 `task` 的）：这棵子树**成功结束**时才扣；半路被打断、失败都不扣。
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

每一项都可以写在注解里，也可以重写 `Skill` 里的同名方法（`protected`）；注解里写了的不调用方法。

| 参数 / 方法 | 默认 | 说明 |
|---|---|---|
| `interval` | 0 | 大于 0 是**被动技能**，每隔这么多 tick 自己触发；0 是主动技能 |
| `cooldown` | 0 | 冷却上限的基础值（技能属性 `lordera:cooldown`；计时冷却就是刻数） |
| `costs` | {} | 消耗（注解写 `@Cost(column / item / stock, amount)`；方法返回 `Map`，键是列 ID、`Skill.ITEM + 物品`、`Skill.STOCK + 库存`），生效时才一起扣 |
| `button` | true | 显示在技能栏；基础命令写 false。交互永远不上技能栏 |
| `target` | `NONE` | 要选什么目标（见上表） |
| `range` | 0 | 施法距离（格，技能属性 `lordera:range` 的基础值），超出就先走过去；0 = 不限 |
| `color` | 0 | 技能颜色（ARGB）；0 = 默认紫色 |
| `modes` | {} | 技能的模式 |
| `reticle` / `castFx` | 见上 | 准星、生效效果 |
| `tags` | {} | 语义标签（`Parts`，带上级；`Skills.withTag`、`SkillAuras`、`Skills.onUsed` 按它找） |
| `manual` | false | 被动技能也能手动点 |
| `walkTo` | true | 目标在射程外先走过去；false 时射程外的目标选不了 |
| `whileObeying` | false | 听令（H）时也自动触发 |
| `interact` | false | 交互技能（第 6 节） |
| `isDefault` / `order` | false / 0 | 交互菜单里排最前（直接右键就是它）/ 顺序 |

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

阵营关系由 OP 设：`/lordera faction relation red blue ally`（`ally` / `neutral` / `hostile`）。

## 6. 交互 `@Effect(interact = true)`（建筑脚本、NPC 脚本）

交互**就是提供者（建筑或 NPC）的技能**，写法和别的技能完全一样。区别只在表现上：普通技能是「点技能、再选目标」，交互是「先选好 NPC、再点提供它的建筑或 NPC」，
玩家看上去更自然。逻辑上一样：**选中的 NPC 是发动者**（`target.participants(GdynNpc.class)`），被点的建筑或 NPC 是**提供技能的一方**，
也是目标（`target.building()` / `target.entity()`）。

- 选中单位后**右键建筑**执行默认交互；**按住右键约 0.3 秒**弹出全部交互（建筑或 NPC 都行），用不了的变灰并说原因。
- 写法和别的技能一样：类 `Skill<BuildingInstance>`（NPC 提供的是 `Skill<GdynNpc>`，泛型是技能的拥有者），重写 `task` / `cast`。选中的 NPC 是参与者，因为任务树就分发给参与者。
- 根节点的 `ownerCheck` 判断的是**提供者**（建筑或 NPC），`viewers(...)` 看玩家和提供者的关系。
- 默认 `cast`：同一个提供者、同一个交互和选项已有任务就加入（这一批人和之前去的人一起，每人做自己那份），没有就新建。
  要别的分法重写 `cast(SkillTarget)`，用 `Casters` 自己分组、建任务。交互能排队，轮到时再查一遍提供者的条件。
- 执行者用提供者那份技能，不扣执行者的消耗。

```java
@Effect(interact = true, isDefault = true, color = 0xFFFF453A)
public static class Collect extends Skill<BuildingInstance> {
    @Override public SelectionSpec selection() {
        return SelectionSpec.root().ownerCheck(MyScript::hasRedstone);   // 判断提供者
    }
    @Override public Node task(SkillTarget target) {
        return Tasks.visit(target.building(), "withdrawing",
                (n, storage) -> Tasks.withdraw(n, storage, stack -> stack.is(Items.REDSTONE), 64));
    }
}
static Usable hasRedstone(BuildingInstance b) { ... }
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
    @Override public Node task(SkillTarget t) {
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
| `NORMAL` 5 | 一般的调度活、修建筑、被动技能返回的任务 |
| `LOW` 1 | 有空再说 |

新的事**比手上的更急**才换；手上是玩家命令时，只有比命令还急的才行。调度派的活不会打断玩家命令。

**听令（按 H 或点按钮，开关）**：NPC 只做玩家的命令，上面这些自主的事一概不做——不领调度活、不自动打人（被打也不还手）、
被动技能不自动放、不自救、不自己吃东西。军队就该这样：不会突然跑回村里搬砖。听令的 NPC 头顶菱形上多一道金色人字，闲着时稍微蹲着。

脚本怎么控制：

```java
// 1. 原地自救：常驻分支，快死时包扎（优先级 20，在做玩家命令也先救自己；听令时常驻区暂停）
@Override public void onAttach(GdynNpc npc) {
    Tasks.resident(npc, "mymod:rescue", 20, Nodes.repeat(Nodes.sequence(
            Nodes.waitUntil("", n -> n.getHealth() < 4),
            Tasks.waitTicks("bandaging", 60), Tasks.run("bandaging", n -> n.heal(6)))));
}

// 2. 天赋：听令时也生效
@Effect(interval = 100, whileObeying = true)
public static class Regen extends Skill<GdynNpc> {
    @Override public Node task(SkillTarget t) { t.actor(GdynNpc.class).heal(1); return null; }
}

// 3. 不接某些调度的活：卫兵不搬东西
@Override
public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) { return channel != Channel.HAUL; }

// 4. 自己提出要做一件事（比如 @Update 里发现着火了就跑）
Autonomy.propose(npc, Urgency.HIGH, Tasks.moveTo(安全的地方));
```

- **听令（H）打开时**：正在跑的自主分支和上层派来的分支立刻中止（回执 `ABORTED`），常驻区暂停；之后仲裁直接拒绝自主的和调度的新分支
  （说「正在听令」）。只有玩家命令能进。关掉 H 常驻区恢复，调度下一轮重新派。
- 上层调度者之间的抢占顺序：玩家命令 > 紧急（`CRITICAL`）> 攻城这类拿了授权的上层 > 普通调度（主调度器）。被一个上层授权的 NPC，别的上层（包括主调度器）不派。
- 被动技能返回的任务一律按 `NORMAL` 比；要更急（比如原地自救），在 `task` 里自己 `Autonomy.propose(npc, Urgency.HIGH, 节点)` 并返回 null。
- 被动技能**不返回任务**（马上生效的）就只是一个效果，不用和别的事比；但听令时照样不自动放，除非 `whileObeying = true`。
- `Autonomy.obeying(npc)` 查是否在听令，`Autonomy.busy(npc)` 查手上的事有多急（闲着 -1）。

### 愿不愿意：`Consider` 和任务类型 `Work`

调度派给某个 NPC 的活（搬运、上工、上门）和它自己的打算（`Autonomy.propose`、看见敌人去打、闲着时的反应）都先打一次分：
**愿不愿意**。玩家命令和被打还手不打分。核心不知道精力、忠诚、职业是什么，附属在修改点 `lordera:decide/score` 里乘倍率或否决：

```java
@Around("tree:lordera:decide/score")                         // 规则脚本或维度脚本
public Consider tired(ServerLevel level, Orig<Consider> orig) {
    Consider c = orig.call();
    float e = ENERGY.get(c.actor());
    if (Work.isLabor(c.work()) && e < 35) c.scale("mymod:tired", e / 35f);   // 越累越不想干活
    if (Work.REST.equals(c.work())) c.scale("mymod:tired", 2 - e / 100f);   // 越累越想歇
    if (e < 5 && Work.isLabor(c.work())) c.veto("mymod.reason.exhausted");   // 实在干不动了
    return c;
}
```

- `Consider` 能读：`actor()` 谁、`work()` 任务类型、`source()`（`FACTION` 阵营派的 / `SELF` 自己的打算）、`process()` 对应的转换、
  `res()`、`urgency()`、`distance()`；改：`scale(来源, 倍率)`、`veto(原因语言键)`。
- 分数默认 1，先乘职业偏好（见下）。否决或低于 0.05 就不做；调度挑人时按 `16 × ln(分数)` 加到策略分数上（乘 2 ≈ 近 11 格）；
  自主的按分数调急迫（小于 1 按比例降、最低 1，大于 1 最多翻倍，不会因此超过玩家命令）。
- **任务类型** `Work`：内置 `MINE` `CHOP` `HAUL` `BUILD` `PRODUCE` `COMBAT` `PATROL` `HEAL` `REST` `EAT` `SOCIAL`，前五种算劳动（`Work.isLabor`）。
  附属用 `Work.register(id, 语言键, 算不算劳动)` 加。转换写 `.work(...)`，自主提出写 `Autonomy.propose(npc, 急迫, Work.XXX, 节点)`，
  看见敌人自动算 `COMBAT`，搬运算 `HAUL`，修建筑算 `BUILD`。
- `Consider.recent(npc)`：这个 NPC 最近 8 次打分（分数、每个修正项、否决原因），诊断界面和创造附属直接读。

### 任务结束事件和自动职业

- **`WorkDone.DONE.on(e -> ...)`**：NPC 命令区里带任务类型的分支开始过、现在结束了就发一次。`e.npc()`、`e.work()`、`e.success()`、
  `e.state()`、`e.reason()`、`e.ticks()`（做了多少刻）、`e.source()`（玩家 / 脚本 / 自主 / 调度）。经验、熟练度、疲劳由附属在这里记。
- 分支的任务类型从哪来：调度派的（搬运 `HAUL`、修建筑 `BUILD`、上门按转换的 `work`）、`Autonomy.propose(..., Work.XXX, ...)`、
  看见敌人去打（`COMBAT`）、技能声明的 `@Effect(work = Work.MINE)` 或重写 `work()`。内置的攻击、巡逻、挖掘、快速建造已经写了。没写类型的不发。
- **职业 `Professions`**：每个 NPC 一个职业（存档），一开始都是通才 `lordera:generalist`。职业是「任务类型 → 偏好倍率」的表，
  `Consider` 打分时自动乘上（最低 0.15：矿工也能打仗，只是排得靠后）。
  - `Professions.register(id, 语言键, Map.of(Work.MINE, 2.0, Work.COMBAT, 0.2))` 登记；
  - `change(npc, id)` 自动转职（锁定了不转），`set(npc, id)` 直接设；`onChanged(id, 回调)` 听变化。
  - 玩家在 I 详情里看到职业，能指挥这个 NPC 的人可以点「锁定职业」。
- 核心不管经验和什么时候转职：附属听 `WorkDone` 记数，够了调 `change`。

```java
Professions.register("mymod:miner", "profession.mymod.miner", Map.of(Work.MINE, 2.0, Work.COMBAT, 0.2));
own(WorkDone.DONE.on(e -> {
    if (e.success() && Work.MINE.equals(e.work()) && MINED.add(e.npc(), 1) >= 50) Professions.change(e.npc(), "mymod:miner");
}));
```

- **界面操作**：面板按钮调 `ClientViews.act(视图 ID, 操作)`，服务端规则脚本重写 `viewAction(viewId, player, target, action)` 处理（自己判断权限），
  引擎马上回一份新数据。职业锁定就是这么做的。

### 私人财产：`Properties` 和 `Holdings`

- **建筑归 NPC 所有**：和阵营归属分开（张三的房子可以同时是红方的建筑），所有者和住户也分开。
  `Properties.give(建筑, npc, 原因ID)` / `take(建筑, 原因ID)` 改所有者，两边一起改（建筑存档记所有者，NPC → 房产的反向表读档时重建），发 `Properties.CHANGED`。
  `Properties.of(npc)` 查它的房产，`owner(建筑)`、`isPrivate`、`estate`。
- **房主死了**：房子和东西原样留着，标成遗产，发 `Properties.OWNER_DIED`（`d.level()`、`d.npc()` 死者 UUID、`d.buildings()` 房产）；继承、充公、变无主由附属处理。
  墓档用同一个 UUID 复活时遗产标记自动撤掉。
- **默认规则**：私宅入住、存放、取出默认只有房主（`Properties.allows`，修改点 `lordera:property/access` 拿 `Properties.Access` 可放行租客、家人）；
  主调度器（脚本 `core:BasicDispatch`）默认不从私宅搬东西、不派别人上门。机制在核心，规则在脚本，要改就改脚本或挂修改点。
- **物资换持有者 `Holdings`**：持有者是 NPC 背包（`Holdings.of(npc)`）或建筑库存（`Holdings.of(建筑)`）。
  `Holdings.transfer(from, to, res, 数量, 动手的人)` 按两边实际能拿能放的移动，返回移动了多少。核心的存放、取出、搬运、交到人手上都走这里。
  先过修改点 `lordera:economy/transfer`（`Holdings.Transfer`：`amount(n)` 改数量、`veto(语言键)` 否决、`takesFromOther()` 判断是不是拿别人的），
  真移动了发 `Holdings.TRANSFERRED`。阵营的「法律」（偷窃、罚款）由附属在这两处定。
- **寄放**：`Holdings.store(npc, 建筑, res, 数量)` 放进别处但仍算自己的（登记引用），`retrieve` 取回。`Holdings.deposits(npc)` 列出来；
  I 详情「财产」一段按引用显示房产和寄放（别人拿走了，按实际库存封顶并标红）。

```java
@Around("tree:lordera:economy/transfer")
public Holdings.Transfer law(ServerLevel level, Orig<Holdings.Transfer> orig) {
    Holdings.Transfer t = orig.call();
    if (t.takesFromOther()) t.veto("fail.mymod.theft");
    return t;
}
```

### 排队的顺序怎么看

选中 NPC 时，路线上每一步一块**编号牌**（1 是正在做的，下面一道白线）：左边一条这一步的颜色，技能和交互在编号后面写名字的第一个字，
比如「3 土」「4 放」，几个技能一眼分得清。**原地的步骤**（不走路的技能、进食、原地放的土墙）没有自己的位置，
就叠在上一站的牌子上面，从下往上按顺序排成一列；第一步就是原地的，叠在 NPC 脚下。

## 协程：一步一步写，引擎替你等

要「先做 A，等 3 秒，再等某件事发生，然后做 B」时，不用拆成状态机或一串回调。方法标 `@Coroutine`，方法体里直接写挂起调用：

```java
import static com.gaodynasty.gdynworld.api.script.Co.*;

@Coroutine
static Behavior<GdynNpc> ritual(GdynNpc npc, BlockPos altar) {
    await(Go.to(altar));                        // 等子行为（行为树节点）做完；失败抛 CoFailed
    for (int i = 0; i < 3; i++) {
        Hud.popup(npc, "§d" + (3 - i));
        sleep(20);                               // 20 刻
    }
    waitUntil(() -> npc.level().isNight());      // 每刻看一次，条件成立接着走
    Integer hit = await(Damage.DEALT.map(d -> (int) d.dealt()), 100);   // 等事件，最多 100 刻；超时得 null
    return null;
}
```

- **挂起调用**（`Co`）：`await(子行为)`、`await(信号)` / `await(信号, 最多几刻)`、`await(Job)`、`await(CompletableFuture)`（后台结果回主线程）、
  `sleep(刻)`、`waitUntil(条件)`、`nextTick()`。只能**直接**写在 `@Coroutine` 方法里：lambda、匿名类、普通方法、`synchronized` 里不行，编译时报行号。
- **返回类型决定怎么用**：返回 `Node` / `Behavior<A>` 的是**行为树节点**：交给 `Orders.order`、技能的 `task`、放进 `Nodes.sequence` 都行，
  按执行者的时钟走（NPC 暂停时停），部位仲裁、被撤、守卫和普通节点一样；同一个节点重新开始时用最初的参数从头来。
  返回 `void` 的是**独立协程**，在 `Coroutines.launch(...)`（客户端 `ClientCoroutines.launch(...)`）里调一次：
  `Coroutines.launch(this, level, () -> cutscene(level, pos));`，拿到 `Job`（`cancel()`、`done()`、`finished()`）。
- **表达式里的挂起**：挂起点下面不能有算了一半的值。`int v = await(x);`、静态方法实参 `Foo.bar(await(x))` 可以；
  `a() + await(x)`、实例方法实参 `obj.foo(await(x))` 不行，先赋给局部变量。
- **取消**：节点被撤、挂载摘掉、`Job.cancel()` 时，从挂起点抛 `CoCancelled`，`try / finally` 照常执行（`finally` 里再挂起不会等）；不要吞掉它。
  子行为失败、`await` 的 `Job` 被取消抛 `CoFailed`（`e.reason()` 是语言键），可以 `catch` 了接着走。
- **谁拥有它**：`Coroutines.launch(脚本实例, level, ...)` 跟着这份挂载（挂在 NPC、建筑脚本上的按 NPC 时钟）；`launch(实体, key, ...)` 跟着实体，
  死了取消；`launch(level, key, ...)` 跟着维度。带键的同一拥有者同一键只跑一份（已经在跑就返回那一份）。
- **存档**：`@Coroutine(persist = true)` 的静态 `void` 方法，用 `launch(实体, key, ...)` 或 `launch(level, key, ...)` 启动，存档时连同挂起点和局部变量一起存
  （主世界的 `lordera_coroutines`），实体卸载时存下、回来接着跑，读档后等脚本装好再接着跑。跨挂起点的局部变量只能是基本类型、`String`、`UUID`、
  包装类、枚举、`BlockPos`、`Vec3`、`ResourceLocation`、`ItemStack`、`CompoundTag`、`ServerLevel`、实体（存 UUID，回来时找不到就从挂起点抛 `CoFailed`），
  编译时检查。改了方法（挂起点或局部变量变了）旧存档的那一份不接着跑，日志里写明。
- **热重载**：改了协程所在的脚本，正在跑的静态协程方法按同一个挂起点搬到新类上接着跑（形状没变时）；实例方法、lambda 闭包没法搬，取消。
- **和钩子**：`Co.*` 调用不能当改写锚点；整个协程方法被 `@Around` / `@Replace` 改写时，`@Coroutine` 跟着方法体走，原方法只转发。要让别人插进协程中间，
  在里面写命名步骤（`Step.mark`）。
- **开销**：挂起在 `sleep` 的进时间轮，等事件、`Job`、后台结果的只挂订阅；只有 `waitUntil` 和 `nextTick` 每刻看一次。

## 给脚本写测试

测试放在包的 `tests/` 目录，普通游戏不编译、不加载。在源码工程里用 `python test/run.py` 跑（开服、热重载、结果都由它管，见 `docs/AI-TESTING.md`）。

```java
public class CarTest extends ScriptTest {
    @Test(sizeX = 16, sizeZ = 64)      // 场地大小，默认 48 × 48，石头地面，上表面是 y = 0
    @Coroutine                          // 要等几刻就加上，写法和普通协程一样
    public void drives(TestSite t) {
        RigidBody car = t.machine("local:demo/machines/DemoCar", 0, 0.9, -20);
        TestPlayer p = t.player(2, 0, -20);
        t.track("car", car);            // 每刻记一行，写进 trace.csv
        sleep(40);
        p.click(car);                   // 右键
        p.press(Key.FORWARD);
        sleep(60);
        t.expect("speed", car.velocity().z).above(8);
        t.shot("driving", car.position(), 7);   // 只有 --view 时才拍
    }

    @Test(values = {60, 90, 150})       // 每个数跑一次，结果排在一起
    @Coroutine
    public void breaks(TestSite t, double force) { … t.note("doors left", n); }
}
```

- `TestSite`：`at / local`（场地坐标和世界坐标互换）、`block / set / fill / floor`、`machine / part / parts`（拼装机器、取它的组件）、`player / npc / spawn`、`expect(名字, 数).near / above / below / between / is`、`expect(名字, 布尔)`、`note`（只记不判）、`track`（刚体、实体、连接的受力、随便一个数）、`shot / film / overlay`。
- `TestPlayer`：`press / release / hold`、`look`、`teleport`、`click`（右键刚体）、`use`（物品、方块、实体）、`dig`（船上的格子、模型零件）、`attack`、`give`、`stopRiding`、`command`、`messages`。他没有客户端，移动和被船带着走都在服务端算。`press / screens` 要用真客户端见下。
- 要测准星、点击、客户端界面：`eye()` 是 `--view` 时那个真的玩家（没开画面是 null），`press(站哪, 看哪, 左键, 几刻)` 按真的鼠标，`pick(站哪, 看哪)` 按中键，`screens()` 是打开过的界面类名，`sounds()` 是客户端放过的声音。`reopen()` 相当于退出重进，之前拿到的刚体都作废。`client(() -> …)` 在客户端线程上打开界面、点按钮，`screenShot("名字")` 拍当前界面。
- `expect` 没过就停在这一项，前面量到的都会列出来；想看后面的数先用 `note`。造出来的东西结束后自动撤掉。

**联机的测试**写 `@Test(guests = 1)`，用 `python test/run.py --guest` 跑：真的再开一个客户端从网络连进来。`t.guest()` 能按键、点击、瞬移、断线重连，`lag(毫秒, 抖动)` 加网络延迟，`pose(刚体)`、`player(名字)`、`self()` 读它画面里看到的位置，拿来和服务端比。

## 事件与状态：`Signal`

核心的事件都是 `Signal<T>` 字段，脚本订阅、发，协程直接 `await`：

| 事件 | 内容 |
|---|---|
| `Skills.USED` | 技能生效（`owner()`、`skill()`） |
| `Damage.DEALT` | 原版真的扣了血以后（`hit()`、`dealt()`） |
| `Holdings.TRANSFERRED` | 东西真移动了 |
| `Professions.CHANGED` | 职业变了 |
| `Properties.CHANGED` / `Properties.OWNER_DIED` | 建筑所有者变了 / 房主死了 |
| `Targeting.TARGET_CHANGED` | 任何生物锁定的目标变了（`mob()`、`from()`、`to()`） |
| `WorkDone.DONE` | 带任务类型的分支结束了 |
| `ScriptEvents.client(频道)` | 客户端脚本发来的一包（`player()`、`data()`） |

```java
@Override public void onAttach(MinecraftServer server) {
    own(Skills.USED.filter(u -> u.hasTag(Parts.HEAL)).on(u -> ...));   // 挂载摘掉时撤
}
static final Signal<BlockPos> ALARM = new Signal<>("mymod:alarm");   // 自己的事件
ALARM.emit(pos);
```

- `on(监听)` / `on(优先级, 监听)` / `once(监听)` 返回 `Subscription`（`close()` 撤）。`filter`、`map`、`coalesce`（同一刻多次只在刻末发最后一次）只包一层。
- 订阅记下登记它的脚本类：脚本热重载时只撤被换掉的脚本登记的；要跟着某一份挂载走（挂载摘掉就撤）写 `own(...)`。
- 没人订阅时 `listened()` 为 false，核心连事件对象都不造。只在主线程发和订阅。
- `Gdyn.later(...)` 返回的 `Job` 同理：排它的脚本被换掉时撤，跟着挂载走写 `own(Gdyn.later(...))`。

## 8. 执行器和行为树：让 NPC 去做事

每个 NPC（以及战斗、攻城这类上层调度者）有一个**执行器**。执行器的根下面分两区：

- **命令区**：玩家命令、技能、脚本 `Tasks.order` 提交的**分支**（一棵行为树 + 来源命令 + 修饰），排成队列。客户端任务栏、路线编号牌显示的就是这一区的第一层分支。
- **常驻区**：一直挂着的分支（自动吃东西、需求上报这类），按优先级跑，被命令区占了身体部位就等。

没有单独的「任务类」了：移动、攻击、挖、建都只是**节点**（`Node`），同一个节点放在根下就是一条单独的移动命令，放在攻击子树里就是攻击的一步。

| 方法 | 作用 |
|---|---|
| `Tasks.order(npc, 节点)` | 替换当前命令（像新命令）。听令中、被仲裁拒绝返回 false |
| `Tasks.queue(npc, 节点)` | 排到命令区队尾（像按住 Shift） |
| `Tasks.resident(npc, 键, 优先级, 节点)` / `Tasks.removeResident(npc, 键)` | 装 / 撤一个常驻分支（同键替换） |
| `Tasks.of(步骤...)` | 几个步骤拼一个顺序子树 |
| `Tasks.run(phase, npc -> ...)` / `Tasks.waitTicks(phase, 刻)` | 做一件事 / 等一会儿 |
| `Tasks.moveTo(点)` / `Tasks.walkTo(点)` | 走过去（可以垫方块）/ 只沿地形走、只占腿 |
| `Tasks.visit` / `deposit` / `withdraw` | 去建筑门口对仓储做事 |
| `Tasks.eat()` / `Tasks.hasFood(npc)` | 吃背包里最顶饱的食物（占手，走原版 `ItemUse`）/ 有没有吃的 |
| `Tasks.need(想要, 能自己解决, 自己解决的节点, 上报)` | 需求节点：每秒看一次，能自己解决就做，不能就发布需求上报（`Reports.NEED`）让自动调度派人送；停下时撤回上报 |

`phase` 是头顶 / 面板上的「在干什么」，语言键 `phase.gdynworld.<phase>`。

```java
// 饿了自己吃；背包没吃的就上报需求，等调度派人送（食堂、搬运）
Tasks.resident(npc, "mymod:hunger", 10, Tasks.need(
        n -> Hunger.of(n) < 10, Tasks::hasFood, Tasks.eat(),
        n -> Process.of("eat").in(Res.SERVICE_FOOD, 1).urgency(Urgency.HIGH)));
```

### 行为树节点

`Nodes`：`sequence`、`fallback`、`select`/`when`/`otherwise`、`guard`、`retry`、`timeout`、`repeat`、`until`、`every`、
`parallel`（宽松：只看当前阶段的部位，走路时吃东西）、`parallelStrict`（严格：按全程部位错开）、`uses`（声明部位）、
`reserve`（跨执行者的共享资源，比如法阵、工位；拿着一个再要别的只试一次，拿不到就失败）、`withParams`（这个节点自己的参数表）、`subtree`（懒展开，见下）、`id`（稳定 ID，可被脚本改写）。
叶子 `action`、`run`、`waitTicks`、`waitUntil`；移动、战斗在 `Moves`、`Fight`。

节点本身也可以是一棵树：`Nodes.subtree(声明的部位, npc -> 造树, 收起)` 开始时才把整棵树造出来（或从对象池拿），结束时收起。
没开始前（排队中）它只是个壳子，只报声明的部位。移动就是这样做的，见下面「移动子树」。

状态：`RUNNING` 在做、`SUCCESS` 做完了、`SKIPPED` 不用做（顺序节点当它过了，接着下一步）、`FAILURE` 没做成（回退、条件分支去试下一个），
被外面撤掉的分支是 `ABORTED`（只在回执里）。以失败结束的分支算失败，技能不扣冷却。

- **守卫** `Nodes.guard(条件, 节点)`：开始时不成立就跳过；做到一半条件不成立了，马上停下、判失败（`fail.gdynworld.condition_lost`），外层的回退就去试下一个。每刻判断，条件要便宜。
- **参数表** `Nodes.withParams(表 -> 填参数, 节点)`：每个节点都可以有自己的一张。子树里 `Exec.board()` 拿最近的一张，读不到往外层找（最外层是分支的），写只写自己这张，不影响兄弟子树。
- **只收尾一次**：组合节点里的每个子节点开始过才停、只停一次；对象池、共享资源只还一次。
- **只读快照** `TreeView.of(npc)`：命令区、常驻区每个分支下面的整棵树（路径、稳定 ID、种类、阶段、状态、部位、参数表、有没有展开），不展开懒子树、不调回调。给创造附属的调试界面和 OP 工具用。

### 仲裁：动态改树的钩子

每个 NPC 的行为树一开始不挂任何任务，是动态的。根下面分两块：
- **命令区**：玩家命令、技能、自主、调度派的任务。按顺序排队，身体部位不冲突的同时做；客户端的任务栏就是它。
- **常驻区**：一直挂着的分支（饿了吃、残血撤退），按优先级和命令区一起抢身体部位。

下令、技能、自主、调度、常驻**都调同一个改树函数**：`submit` 放进来，`remove` / `reorder` / `stop` 撤、挪、全停。
放在哪、怎么排（替换、排队尾、插队首、并发、常驻）由 `Edit` 的操作决定。这个函数是修改点 `tree:lordera:tree/edit`，
**仲裁就是挂在它上面的钩子**，参数是 `Edit`：

```java
// 规则脚本：士气太低不接玩家命令
@Before("tree:lordera:tree/edit")
public void lowMorale(Object actor, Args args) {
    Edit edit = args.get(0);
    if (edit.command().fromPlayer() && actor instanceof GdynNpc npc && Morale.low(npc)) edit.reject("fail.mymod.low_morale");
}
```

- 钩子顺序和别的修改点一样：规则 → 维度 → NPC 自己的脚本，优先级高的在外层。最里面的原逻辑是内置规则（听令时拒绝自主和调度的）。
- 可以 `edit.op(...)` 改入队方式、`edit.index(...)` 改位置、`edit.priority(...)` 改优先级、`edit.reject("语言键")` 拒绝。
- `@Around` 不调 `orig.call()` 就连内置规则都跳过（比如 OP 脚本让听令的 NPC 也接调度）。
- 原来的 `RuleScript.arbitrate` / `DimensionScript.arbitrate` 删了。

### 深层改树：换掉正在跑的某个节点

`Tasks.swap(npc, 节点ID, 旧 -> 新)` 把正在跑的分支里稳定 ID 是这个的节点（`Nodes.id` 包过的）换掉，也经过仲裁（`Edit` 的操作是 `SWAP`，`edit.nodeId()` 是换的哪个）。
不马上换：那个节点下一次被推进时（安全点）旧的收尾（放资源、停导航）、新的从头开始；还没开始的直接换。返回改了几个分支。

```java
Tasks.swap(npc, "lordera:move/path", old -> Nodes.sequence(Tasks.run("", n -> Gdyn.say(n, Component.literal("改道"))), old));
```

### 技能子树里读这次的目标

技能返回的子树外面包了一张参数表，`Exec.board().get(Tasks.SKILL)` 就是这次的 `SkillTarget`（和 `task(SkillTarget)` 收到的同一个），子树里的节点不用自己带着它。

### 建筑也有行为树 `BuildingTasks`

规则复杂、要自己按步骤推进的建筑（攻城器械、守城塔轮流开火、按阶段生产）可以用和 NPC 一样的执行器：
`BuildingTasks.order(建筑, 树, 入队方式)`、`resident(建筑, key, 优先级, 树)`、`removeResident`、`swap`、`stop`。节点用通用的 `Behaviors`，执行者是 `BuildingInstance`。
建筑的「部位」由脚本自己定（第 0 位炮台、第 1 位工坊……），节点 `body()` 报要哪几位。没下过树的建筑没有执行器，不花时间；树都跑完了也不再每刻看。

### 分组：同一个目标的人一起管

十个人打同一个敌人是一个**分组**（`Group`），每人有自己的子树、路径和进度，分组只是归类和共享状态（工地格位、搬运数量）——
**不管调度、不管进度**。取消整组要显式 `group.cancel()`。

- **显式**：`Groups.get(level)` 只提供查询、新建、按 ID 加入，不会按键自动合并。复用不复用由调用方定（玩家命令、技能 `cast`、调度规则）。
- 加入时原子检查：还在、资格、容量（「人满了」）、重复加入。排在队里的人先登记「待加入」，轮到才加入，被清掉自动撤。
- 一个人退出只清理自己那份；分组在共享目标完成（目标死了、工地挖完）或没人时结束。
- 工地（`DigOrder`、`BuildOrder`）、调度的搬运和上门都是分组。

### 身体部位：同时做几件事

NPC 有手、腿两种部位（附属可以注册更多）。走路、接近占腿，挖、放方块、吃东西占手。部位不冲突的分支同时跑。

- 一次拿全要的部位才开始；拿不到就一个都不占、等着，部位空了被唤醒。换阶段（走着走着要清路，要多占手）先放掉旧的再统一申请。
- 部位被占着时，比占着的急（优先级高，或同是玩家命令、更新的）就把它暂停，交出导航；部位空了它接着做（重算路径）。等久了排序慢慢靠前，不会饿死。
- 结束、失败、取消、出错、NPC 卸载时统一停下并放掉部位。
- 不用走过去的技能（吃金苹果）不管 Shift 不 Shift 都马上和手上的事一起做，部位真冲突才等。Shift 排队时新命令和前面的不冲突也直接并发。

### 基础命令也是技能（core:BasicCommands）

移动、攻击、巡逻、挖掘、快速建造都是内置脚本 `core:BasicCommands` 里的 `@Effect(button = false)` 技能：不在技能栏里，由右键、A、Ctrl 左键、Alt 左键这些输入直接填好参数提交。怎么复用任务写在各自的 `cast` 里，附属可以用编译期改写或者自己的脚本换掉：

| 技能 | 参数 | 复用规则 |
|---|---|---|
| `Move` | `at`（点） | 去同一点、同样走法的加入已有移动任务，往外排阵位 |
| `Attack` | `target`（单位）或 `at`（点） | 点地时优先加入落点 10 格内目标最近的有效战斗任务，其次攻击最近敌人。攻击脚本按目标查表 |
| `Patrol` | `at` | 每批新建 |
| `Dig` | `from`、`to`（两个方块，单击时相同） | 同一区域复用；单击到已有工地的方块就加入它；部分重叠时重叠的方块留给原工地，只挖剩下的 |
| `QuickBuild` | `shape`、`from`、`to`、`height`、`material`（可不填） | 每批新建 |

工地（挖掘、建造）本身就是分组（`DigOrder`、`BuildOrder` 继承 `Group`），同一套加入、退出、双向索引。

命令修饰（小键盘，可在原版「控制」设置里改键）：**0 攻击移动、1 清路、2 可以游泳**。短按：下一个命令带上（再短按取消）；长按：按住期间的命令都带上；几个可以一起。技能里用 `casters.command().has("lordera:clear")` 读。

```java
// 不用瞄准、参数已经填好的输入：值节点由输入层直接填
SelectionSpec.root().then(Select.mode("shape")...).then(Select.point("from")).then(Select.value("height")).then(Select.value("material").optional());
```

### 给任何实体下树：`Orders` 和通用移动 `Go`

NPC、玩家、原版和其他模组的 `Mob` 都有同一种执行器（命令区、常驻区、部位仲裁、守卫、计时）。一份写法到处用：

| 方法 | 作用 |
|---|---|
| `Orders.order(实体, 树)` / `front` / `queue` | 替换 / 插队首 / 排队尾（部位不冲突就马上并发） |
| `Orders.resident(实体, 键, 优先级, 树)` / `removeResident` | 常驻分支 |
| `Orders.stop(实体)` / `busy` / `held` | 撤掉命令区 / 有没有活 / 占着的部位 |
| `Go.to(点, 距离)` / `runTo` / `approach(实体, 距离)` / `follow(实体, 距离)` / `root(刻)` | 通用移动节点，占腿 |

`Go` 在节点开始时看是谁在走：NPC 用普通移动子树（寻路、清障、命令修饰、移动方式都照旧），玩家用 NPC 的寻路带着走，
原版生物用它自己的原版导航（飞的、游的各用各的）。`Tasks.order` 这些 NPC 写法是 `Orders` 的简写。

原版生物第一次被下树时，往它的原版目标表里加两个最高优先级的目标：行为树占着腿时原版的移动类目标让开；命令区有活时原版不自己换目标。
没活了原版 AI 照常。行为树不存档（卸载、换维度撤掉），和 NPC 一样。

`MobScript` / `LivingScript` 的技能在原版生物和玩家身上同样能放：被动技能定时触发，返回的树按自主任务交给它自己的执行器。
技能的物品消耗：NPC 扣背包，玩家扣物品栏（创造模式不扣），原版生物没有物品来源。战斗树的效用选择器 `UtilitySelector` 现在仍只给 NPC 用，
原版生物的组合用 `Behaviors` 的顺序、回退、并行。

**控制模式指挥原版生物。** Esc → 领主纪元设置里打开「框选原版生物」后，控制模式能框选、点选原版和模组的生物（框里有 NPC 只选 NPC，再是玩家，最后是生物）。
右键地面移动，右键活物攻击（设成它的原版攻击目标，打法照它自己的原版目标），停止键停下，Shift 排队。服务端复核：OP 都能指挥，
否则只能指挥自己这一方的（`Sides.key`，驯服的跟主人，无主的谁都不算）。

## 客户端脚本

**放哪**：

- 内置（随模组发布）：模组 JAR 的 `lordera_scripts/` 里，写成服务端脚本的静态内部类 `extends ClientScript`（服务端编译时自动去掉）。
- 本机外置：游戏目录下 `gdynworld/packs/<包>/client_scripts/`，可以直接写顶层的 `extends ClientScript` 类。只在本机编译运行，服务器不分发（外置客户端脚本怎么分发另外定）。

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

### 客户端脚本的渲染工具

- **渲染阶段**：重写 `renderStage(WorldDraw.Stage stage, WorldDraw draw)`，阶段有 `SKY` `SOLID` `ENTITIES` `TRANSLUCENT` `PARTICLES` `WEATHER`。没重写的脚本不会被调。
- **自定义网格 `Mesh`**：`Mesh.sphere / dome / cylinder / torus / ring / ribbon`，或者 `vertex` / `triangle` / `quad` 自己加，`translate` `scale` `rotateX/Y` `color` 改。
  - 常驻的：`ClientShaders.mesh(位置或实体, mesh, 着色器, look)`，和别的着色器效果一起排序、裁剪。
  - 每帧现画的：`draw.shaderMesh(着色器, mesh, 原点, look)`，拖尾、刀光用。
- **丝带拖尾**：每帧记下点（比如武器尖端），`Mesh.ribbon(点, 半宽, draw.camera(), 颜色)`，尾细头粗、尾部透明。
- **残影**：`draw.afterimage(实体, 位置, 朝向, ARGB)`，把实体半透明地画在别处。动作用它现在的；NPC 只画皮肤。脚本自己记位置、每帧降透明度就是渐隐。
- **骨骼点 `ClientBones.of(npc, "right_tip")`**：人形 NPC 这一帧的世界坐标，动画算进去。
  - 骨骼：`head` `eyes` `body` `right_hand` `left_hand` `right_tip` `left_tip` `right_foot` `left_foot`。
  - 第一次问之后才开始记，所以第一帧可能是 null。
- **镜头 `ClientCamera`**：`fovPulse(量, 秒)`、`shake(度, 秒)`、`roll(度)`、`hitstop(毫秒)`。顿帧只停客户端的实体动画和插值。
  - 持续缩放 `fovScale(来源, 倍数, 秒)`：开镜、疾跑这类一直保持的视野，平滑过去不抽搐；几个来源相乘，回到 1 倍自动撤掉。只缩世界，手不跟着缩。
- **滚轮 `ClientInputs.onScroll(dy -> 吃不吃)`**：没开界面时滚一下先问脚本（后登记的先问），返回 true 就吃掉，快捷栏不切。开镜调倍率、切模式用。
- **转视角 `ClientInputs.onTurn((dx, dy) -> 吃不吃)`**：鼠标转视角之前先问，返回 true 视角就不动，这一下归脚本用，比如转手里抓着的东西。
- **藏原版画面 `ClientHud.hide(来源, 元素...)`**：`CROSSHAIR` `HOTBAR` `HEALTH` `ARMOR` `FOOD` `AIR` `EXPERIENCE` `EFFECTS` `CHAT` `TAB_LIST`（按 Tab 的玩家名单）`HAND`（第一人称的手和手持物）；`show(来源)` 撤掉，几个来源取并集。
- 上面这些持续的东西（缩放、滚轮、隐藏）脚本被热重载换掉时自动撤掉。
- **氛围 `ClientEnv`**：`set(id, Look.of().fog(色).sky(色).fogRange(近, 远), 强度0~1)` 改雾色、天空色、雾距离，只改显示；`clear(id)`。
- **背景音乐 `ClientMusic`**：`play(id, 音量, 淡入刻)`、`stop(淡出刻)`。放的时候原版音乐不插进来。
- **头顶 HUD `HudDraw`**：`above(实体, partial, 往上几格, 范围)` 投到屏幕，带距离淡出和缩放；`text` `bar` `segment` `box`。在 `renderHud` 里用。
- **接服务端事件 `ClientEvents.on(频道, e -> ...)`**：读 `e.entity(key, level)` `e.text` `e.num` `e.vec` `e.str`；`ClientEvents.emit` 自己发。

## 表现事件：服务端发、客户端脚本画（`ScriptEvents`、`Hud`、`core:BasicHud`）

内核只送事件，不画任何表现。服务端：`ScriptEvents.of("mymod:x").entity(...).num(...).text(...).tracking(实体)`（或 `to` / `near` / `dimension` / `all`）。客户端脚本 `ClientEvents.on("mymod:x", ...)` 接。

现成频道走 `Hud`，内置客户端脚本 `core:BasicHud` 画（客户端脚本管理里能关、能调参数，附属可以换成自己的）：

| 服务端调 | 表现 |
|---|---|
| `Gdyn.say(npc, 文本)` | 头顶半透明圆角气泡，距离淡出（参数可同时进聊天栏） |
| 自动 | 头顶生命条：满血且最近没挨打不显示，挨打 / 准星指着淡入；扣掉的一段先白再追上 |
| 自动 | 生命变化飘字：扣血白、回血绿 `+N` 并冒小爱心 |
| `Hud.popup(实体, 文本, 颜色, 大小)` | 飘机制词条、暴击数字 |
| `Hud.cast(实体, 名字, 刻)` / `castEnd` | 头顶读条 |
| `Hud.emote(实体, "alert"\|"question"\|"sleep"\|"sweat"\|"heart"\|物品ID\|精灵图, 刻)` | 头顶表情（`core:BasicCombat` 发现敌人时冒 `!`） |
| `Hud.mark(实体, 刻)` | 点名：头顶闪红色准星 |
| `Hud.banner(level, 位置, 范围, 标题, 副标题, 秒)` | 屏幕中上方横幅字幕 |
| `Hud.fov` / `Hud.shake` / `Hud.hitstop` | 视野脉冲、镜头晃动、顿帧（离事件点越远越弱） |
| `Hud.env(level, 中心, 半径, id, Hud.Env.of().fog(..).sky(..).fogRange(..), 秒)` / `envClear` | 区域氛围（血月染红、圣光、起雾），边上渐变 |
| `Hud.music(玩家或范围, id, 音量, 淡入刻)` / `musicStop` | Boss 战背景音乐，外置 `.ogg` 自动分发 |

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

OP 命令 `/lordera faction relation red blue ally` 直接设成同盟（50）、中立（0）或敌对（-50）。

## 逻辑 LOD

`Lod.at(level, pos)`：按离最近玩家的区块曼哈顿距离分 `OFF`（近）、`MEDIUM`、`HIGH`（远或这个维度没玩家），阈值在服务端设置 `serverconfig/gdynworld-server.toml` 里调。`@Update` 声明允许降到哪一档：

```java
@Update(interval = 20, lod = Lod.HIGH)        // 远了降频，最远一档暂停
public void slow(GdynNpc npc, int deltaTime) { // deltaTime：上次实际执行到这次隔了多少刻（降频、跳过的都算）
    grow(npc, deltaTime);
}
```

## 服务器压力

可做可不做的事（碎片、装饰、大范围搜索）先问服务器忙不忙，不用自己量耗时。两端都能读。

| 档 | 最近一秒平均一刻 |
|---|---|
| `IDLE` 空闲 | 不到 10 毫秒 |
| `NORMAL` 正常 | 不到 30 |
| `BUSY` 吃紧 | 不到 45 |
| `OVERLOADED` 超载 | 不到 80 |
| `CRITICAL` 严重超载 | 80 以上 |

```java
if (ServerLoad.atLeast(ServerLoad.Level.OVERLOADED)) return;   // 超载了就不生成这批碎片
int most = ServerLoad.share(150);                              // 吃紧 112，超载 75，严重超载 37
int wait = ServerLoad.stretch(20);                             // 超载 40，严重超载 80
ServerLoad.CHANGED.on(c -> log(c.from() + " -> " + c.to()));   // 换档时通知，只在服务端
```

- 升档要连着半秒都忙，一次卡顿不算；降档每次一档，要连着两秒低过门槛的 85%。
- `ms()`、`worst()`、`spare()` 是具体毫秒数。控制界面左上角显示现在哪一档。
- 写了 `@Update(lod = ...)` 的，超载时中、远距离的间隔自动再翻倍，严重超载翻四倍，近处不变。

## 说一句话

内核不再调用任何模型、不自动触发台词，只留通用的文本展示：`Gdyn.say(npc, Component.translatable("..."))` 发表现事件 `lordera:say`，内置客户端脚本 `core:BasicHud` 画头顶气泡（它的参数可以同时进聊天栏）。AI 台词由「领主纪元-创造」提供。

## 移动子树和命令修饰

`Moves.goTo(点, 修饰)` 是一棵**懒展开、走对象池**的移动子树（`MoveTree`），排队时只是个壳子，开始走才从池子里拿一棵、走完放回去。
「怎么动」全部交给 NPC 当前的**移动方式适配器** `MoveMode`（见下一节），代价用原版 `PathType` 的 malus（结束时恢复），
原版 `Goal` 可以用 `GoalNode.of(...)` 包成节点。节点都有稳定 ID，脚本可以 `@Around("tree:ID")` 改：

```
lordera:move/path          整棵（外面可以再套一层，比如攻击移动）
 └ sequence
   ├ lordera:move/plan      定走法（开始时、之后重新找路时最多每秒一次）
   │  ├ lordera:move/rules  走法规则：改这一次的 PathRequest（默认不改；清路、游泳就是脚本套在这里）
   │  └ lordera:move/apply  套用：原版寻路代价 + 移动方式的 apply（地面：能不能挖、垫、开门）
   └ 驱动（到了成功 / 卡住失败 / 中途换了移动方式就重新定走法，每刻挑一步）
      ├ lordera:move/arrive 最后一小段直接挪过去（移动方式的 steer）
      ├ lordera:move/find   找路
      │  ├ lordera:move/leg   这一段去哪：远的分段（移动方式的 leg），跟随时近处隔墙绕到侧面
      │  └ lordera:move/route 按这一段找路并开始走（移动方式的 pathTo）
      ├ lordera:move/clear  清障：路上要挖、垫，这一刻申请手
      └ lordera:move/follow 跟着路走（只看进展）
```

改的时候用 `Movement.current()` 读这一次移动（目的地、修饰、`request()` 走法）：

```java
@Around("tree:lordera:move/rules")
public Node noFire(GdynNpc npc, Orig<Node> orig) {
    Movement m = Movement.current();
    return Nodes.sequence(Nodes.run("", n -> m.request().malus.put(PathType.DAMAGE_FIRE, -1F)), orig.call());
}
```

`m.following()` 是跟随模式（攻击接近、技能接近、送货这类追着目标走的）。内置攻击移动修饰只包普通移动、不包跟随，不然追着打的人见敌又去打别人。

路径重算是通知式的：沿路的方块变了（原版 `shouldRecomputePath`）才在后台重找，旧路先接着走；卡住交给原版导航的卡住检测。不再按时间轮询进展。

### 移动方式 `MoveMode`（地面、飞行……）

移动树只问适配器：找路（`pathTo`）、这段走完没（`idle`）、停（`stop`）、直接挪（`steer`）、剩多远（`remaining`）、算不算到（`arrived`）、
能不能直接挪（`canSteer`）、远的怎么分段（`leg`）、要不要动手（`hands`）、占哪些部位（`body`）、换上 / 换下时装什么（`enter` / `exit`）、
这一次的走法怎么套（`apply`）。攻击接近、技能接近、送货、施工走位全走这棵树，所以换了移动方式它们一起变。

| 内置 | 用什么 |
|---|---|
| `MoveModes.GROUND`（`lordera:ground`，默认） | 原版地面导航 + `MoveControl`，清路、垫方块、开门、游泳；水平距离 + 高差，远的按地面高度分段 |
| `MoveModes.FLY`（`lordera:fly`） | 原版 `FlyingPathNavigation` + `FlyingMoveControl`，无重力，速度读原版属性 `FLYING_SPEED`（默认 0.4）；三维距离，不挖不垫 |

```java
MoveModes.set(npc, MoveModes.FLY);      // 起飞：正在走的移动下一刻按飞行重新找路
MoveModes.set(npc, MoveModes.GROUND);   // 落地
MoveModes.register(new MyMode());       // 自己写一种（实现 MoveMode：id、pathTo、idle、stop、steer 必写，其余有三维直线的默认）
```

移动方式跟着 NPC 存档。

### 外观模型 `NpcLook`

缩放：`NpcLook.scale(npc, 2.0)`（原版 `generic.scale` 属性，模型、碰撞箱、步幅一起变，存档同步）；临时的 `NpcLook.scale(npc, "mymod:rage", 1.5)` / `unscale(npc, "mymod:rage")`。

服务端只设模型 ID、皮肤 ID 和碰撞箱，自动同步、跟着存档；UUID、阵营、任务、生命、脚本都不变：

```java
NpcLook.model(npc, "minecraft:bat");               // 任何原版或模组的实体类型 ID：直接用那个实体的模型、贴图、动画
NpcLook.model(npc, "local:models/golem");         // 外置几何体模型（见下）
NpcLook.skin(npc, "local:skins/knight");          // 外置皮肤
NpcLook.skin(npc, "minecraft:entity/player/wide/alex");   // 内置贴图：原版、模组、资源包里的都行
NpcLook.cape(npc, "local:capes/red");             // 披风（原版披风贴图格式），人形才画，穿鞘翅时不画
NpcLook.size(npc, 0.5F, 0.9F);                     // 碰撞箱（碰撞、寻路、选取都按它）
NpcLook.reset(npc);                                // 模型、皮肤、披风、碰撞箱都回到人形
```

模型 ID 在客户端按这个顺序找画法（`ClientModels`）：

1. 客户端脚本 `ClientModels.register(id, (npc, yaw, partialTick, pose, buffers, light) -> ...)` 登记的；
2. 几何体模型：外置 `local:models/x`，或资源包 / 模组里的 `assets/命名空间/lordera_models/x.geo.json`。贴图用同名 `.png`，没有就用 NPC 的皮肤。
   名叫 `head`、`left_arm`、`right_arm`、`left_leg`、`right_leg` 的骨骼按原版人形的方式跟着看向和走路摆动；
3. 实体类型 ID：借一个只在客户端的同类替身（每刻抄位置、朝向、走路摆动、受伤闪红），用原版渲染器画；
4. 都不是：画人形。

名牌、阵营标记、选中框照常由核心画。

### 线程：脚本只在主线程跑

NPC 的地面寻路在后台线程算（读区块拷贝，算完下一刻交回主线程装上，NPC 等路一般就一刻）。为此：

- 原版回调（`@Before` / `@After` / `@Around` / `@Replace` 挂在原版方法上的）只在服务端主线程上触发。后台寻路时原版寻路器会问 NPC `getPathfindingMalus`、`maxUpStep`、
  `getMaxFallDistance`，拿到的是下单那一刻（钩子改过以后）的值，所以改这几个回调照样影响寻路；别的回调在后台线程上走原版。
- 改寻路代价请照旧用 `PathRequest.malus`（移动子树的 `lordera:move/rules`），下单时就带上了。
- 服务端设置 `performance.asyncPathfinding = false` 可改回原版同步寻路（排查问题用）。`/lordera workers` 看线程池和寻路的计数。

### 区块加载 `ChunkLoading`

有活干的 NPC（玩家命令、调度派的活、战斗、自主的事）所在的区块自动保持加载，玩家走远了照常干活；离区块边 4 格以内时连旁边那块一起加载。
闲下来 5 秒放掉，闲着的 NPC 跟着区块照原版卸载。每个主人最多持有 256 张票（服务端设置 `chunkLoading`）。加载的区块只算实体，默认不长作物、不刷怪。

```java
ChunkLoading.keep(god, true);        // 神明类：闲着也一直加载（存档，仍受预算限制）
int n = ChunkLoading.held(npc);      // 现在拿着几块（0 = 没加载：闲着或预算用完）
```

### 异步：重的计算放到后台 `Async`

三步：**主线程拍快照 → 后台算 → 主线程用结果**。比如消防员要找周围几个区块里的火：

```java
Async.findBlocks(level, new ChunkPos(npc.blockPosition()), 3, npc.getBlockY() - 8, npc.getBlockY() + 16,
        s -> s.is(BlockTags.FIRE), 32, npc, fires -> {      // 回调在主线程，已经按当前世界复核过
    if (!fires.isEmpty()) Autonomy.propose(npc, Autonomy.Urgency.HIGH, putOut(fires.get(0)));
});
```

- `findBlocks` 按区块段的调色板跳过：一段里根本没有火就整段不看，所以稀少的方块扫起来很快。
- 自己的计算：`BlockSnapshot snap = Async.snapshot(level, box)`（只读、原版 `BlockGetter`，能 `clip` 射线、`find` 找方块、`clear` 查视线），
  再 `Async.run(npc, () -> 只用 snap 和自己的数据算, 结果 -> 主线程里用)`。`npc` 没了回调就不调。
- **后台那一段的规矩**：只读快照和自己准备好的数据；不碰世界、实体、建筑、背包，不调别的脚本 API，不改共享的字段。
  违反了不一定马上出错，但会出很难查的问题。回调时世界可能已经变了一刻，要用的东西回调里再查一次。
- `Targeting.findAsync(npc, e -> ...)`：寻敌的视线放到后台查，下一刻回调；空闲寻敌（`onSighted`）和攻击移动已经用它。GPU 开着时同一刻所有射线攒成一批交给显卡。
  策略重写了 `visible` 的照旧当场查（脚本的视线规则只在主线程跑）。延后反应用 `Reactions.react(npc, 优先级, 任务)`，会重新复核能不能反应。

### 多体节 `NpcBody`（像末影龙）

NPC 本体是头（寻路、移动、自己的碰撞箱都照旧），身后或身上挂几节碰撞箱。用的是原版和 NeoForge 的多部件机制
（`PartEntity`、`isMultipartEntity()`、`getParts()`），所以剑、箭、爆炸、准星都能打中某一节，伤害转给本体：

```java
NpcBody.set(npc, NpcBody.chain(12, 0.9, 1.0F, 0.8F)   // 蛇 / 蜈蚣：12 节沿走过的路排开，间距 0.9 格
        .taper(0.4F)                                  // 越往尾巴越细
        .damage(11, 2.0F));                           // 尾巴尖是弱点
NpcBody.set(npc, NpcBody.fixed()                      // 固定部位：跟着身体朝向转（x 右、y 上、z 前）
        .part("wing_l", new Vec3(-2, 1.5, 0), 2F, 0.4F)
        .part("wing_r", new Vec3(2, 1.5, 0), 2F, 0.4F).damage(0.5F));
NpcBody.clear(npc);
```

- **怎么排是适配器**（`BodyLayout`）：`segments()` 给每节的名字、大小、受伤倍率；`place(npc, trail, out)` 每刻写每节的位置朝向，
  `trail`（`BodyTrail`）是本体走过的路，`trail.at(往回多远)` 取点。自己写一种用 `NpcBody.register(种类, 参数 -> 排法)`，
  **服务端脚本和客户端脚本都要登记同一个种类**（客户端的准星、近战判定靠它；没登记时按直线链排）。只用两边都有的东西算，别用随机数。
- 节不单独存档、不单独同步：服务端和客户端各按同一个排法算。部件的网络 ID 在设体节时从原版实体计数器预留一段连号，同步给客户端；
  中途换节数会重新登记到世界的部件表。
- **打中某一节**：先过修改点 `tree:lordera:body/hurt`（参数 `PartHit`：`part()`、`index()`、`amount(新值)`、`cancel()`），再按原版受伤流程转给本体。
- 控制模式点中任何一节都等于点中本体（按 `getParts()` 判断，末影龙也一样）；F3+B 能看到每节的碰撞箱。视锥裁剪按本体加所有节的范围。
- 画：几何体模型里顶层骨骼叫 `segment_0`、`segment_1`…… 的画在对应那一节，只有一个 `segment` 骨骼时每节画一遍；骨骼建在原点（那一节的脚下中心）。
  客户端适配器用 `NpcBody.poses(npc)` 读每节的位置。
- 试：`/lordera look <NPC> chain 12`，`/lordera look <NPC> reset` 去掉。
- 开销：每节每刻一次路径取点；世界里按范围找实体时原版会把所有部件过一遍，所以多体节的 NPC 别太多。

### 内置资源和外置资源

| | 放在哪 | ID 写法 | 怎么到客户端 |
|---|---|---|---|
| 内置 | 原版、各模组 JAR、资源包 | 贴图 `命名空间:路径`（= `textures/路径.png`，也可以写全 `xxx.png`）；模型 `命名空间:名字`（`lordera_models/名字.geo.json`）或实体类型 ID | 客户端自己有，按 ID 直接读 |
| 外置 | 服务端 `gdynworld/packs/<包>/assets/`：`skins/名字.png`、`capes/名字.png`、`models/名字.geo.json`（+ `models/名字.png`） | `local:skins/名字`、`local:capes/名字`、`local:models/名字` | 服务端分发 |

外置的分发：进服时只发一份清单（路径 → 内容哈希）；之后每秒看一次文件，改了的只发那一条。客户端第一次要画某个文件时才下载，按哈希存在本机
`gdynworld/asset_cache/`，内容没变就不会再下载（重连、换服也一样）；下载好之前先画默认的。单个文件最大 512 KB。
几何体是 Blockbench 导出的 Bedrock 格式（`.geo.json`，盒子 UV）。

**下载命令（OP）**，下载好直接进外置目录、一秒内分发：

| 命令 | 作用 |
|---|---|
| `/lordera asset skin <名字> <正版玩家名>` | 按原版查玩家档案的做法（和玩家头颅同一条路）取他的皮肤存成 `skins/<名字>.png`，有披风同时存 `capes/<名字>.png` |
| `/lordera asset url <skin\|cape\|model\|model_texture> <名字> <网址>` | 从 http / https 网址下载 PNG 或 `.geo.json`（查文件头和格式，最大 512 KB） |
| `/lordera asset list`、`/lordera asset delete <路径>` | 列出、删除外置资源 |
| `/lordera look <NPC 选择器> skin\|cape\|model <ID>`、`/lordera look <NPC> reset` | 直接给 NPC 换上（试效果用，脚本里用 `NpcLook`） |

例：`/lordera asset skin knight Notch` 之后 `/lordera look @e[type=gdynworld:npc,limit=1,sort=nearest] skin local:skins/knight`。

**小键盘 0 / 1 / 2 就是在改这棵树**（内置规则脚本 `core:BasicMoveRules`，关掉它修饰就不起作用）：

- 0 攻击移动：在 `lordera:move/path` 外面套「附近有敌人 → 打（按寻敌策略），否则 → 接着走」（`AttackMoveTask.wrap`）。
- 1 清路：在 `lordera:move/rules` 前加一步 `dig = true; place = true`。
- 2 游泳：同样加一步 `swim = true`。

几个修饰可以组合：攻击移动的走路分支就是原来那棵移动子树，带着 1、2。移动技能只负责把修饰传给移动节点，原来的 `onPath` 寻路事件删了。

- 默认移动会开沿路的木门。规划路线和实际开门时都会查权限：只开自己这一方、盟友或无主建筑的门。
- 清路（`dig`）也能**往下挖**：挖开脚下那格下去。只在那格是可挖的自然方块、旁边没有液体、再下面一格是实地时才走这一步。

**目标点样式。** 客户端脚本按修饰登记目标点的形状和颜色，确认时的闪烁、执行中和排队的路点都照着画（服务端把每一步命令带的修饰同步给客户端）：

```java
ClientInputs.marker("lordera:clear", ClientInputs.MarkerShape.TRIANGLE, 0x64FF8C);   // 清路：绿色空心三角
ClientInputs.marker("lordera:attack_move", ClientInputs.MarkerShape.DIAMOND, 0xFF453A);
ClientInputs.marker("lordera:swim", ClientInputs.MarkerShape.CIRCLE, 0x4DB8FF);
```

形状有 `SQUARE`（普通移动）、`TRIANGLE`、`DIAMOND`、`CIRCLE`；颜色写 0 就用任务自己的颜色。几个修饰同时有时先登记的优先。

## 生成 NPC `NpcSpawn`、名字、标签

```java
GdynNpc minion = NpcSpawn.at(level, pos).reason(SpawnReason.SUMMON).summoner(boss).lifetime(600)
        .name(Component.literal("血仆")).tag("mymod:blood").configure(n -> n.setItemSlot(...)).spawn();
NpcData later = NpcSpawn.at(level, pos).record(nbt).virtual();      // 只建数据，不放进世界
NpcSpawn.at(level, pos).into(building, "worker");                   // 直接作为住户住进去
later.materialize(level, somewhere);                                 // 要时再放出来（住户从门口出来）
```

- `spawn()` 放进世界；`virtual()` 只有数据（跟着存档，按 UUID 能读写数据列、名字、标签，带 `lordera:virtual` 标签）；`into(建筑, 职位)` 直接住进去。
- 设置：`reason` `pos` `yaw` `owner` `faction` `name` `tag` / `tags` `record`（复制库、墓档那样的实体数据，UUID 换新，`keepUuid()` 沿用） `summoner` `lifetime`（刻） `boundToSummoner`（召唤者死了跟着消失，默认是） `fullHealth` `configure`。
- 原因 `SpawnReason`：`COMMAND` `LIBRARY` `SCRIPT` `SUMMON` `REVIVE` `BUILDING` `MATERIALIZE`，原版途径（刷怪蛋、`/summon`、NPC 法杖）是 `minecraft:<类型>`；附属自己起 `SpawnReason.of("mymod:xxx")`。
- **全局修改点** `tree:lordera:npc/spawn`：规则脚本和维度脚本 `@Around("tree:lordera:npc/spawn") NpcSpawn onSpawn(ServerLevel level, Orig<NpcSpawn> orig)` 拿到它，改任何一项或 `cancel()`。原版途径也过，那时位置已定，改名字、标签、主人、阵营、召唤者、寿命照样生效。
- 召唤关系：`summoner` 自动加 `NpcTags.MINION`，没设主人时用召唤者的主人和阵营。`NpcSpawn.minionsOf(召唤者)`、`summonerOf(npc)` 反查；`NpcSpawn.dismiss(uuid)` 让它消失（不算死亡：不掉落、不进墓档）。
- **名字**在 NPC 数据表里（SoA，室内、未加载也有）：`NpcData.name()` / `setName(...)`，在场时就是原版自定义名（命名牌、命令改的都同步）。
- **标签** `NpcTags`：带命名空间的字符串，存在数据表里、跟着存档、同步给客户端。`add` `remove` `has` `of`，`tagged(标签)` 反查所有带它的 NPC（同一个入口维护，不扫表）。客户端 `NpcTags.hasClient(npc, 标签)`。

## OP：暂停 NPC 时间、NPC 复制库

- **Q+P**：暂停 / 恢复所有 NPC 的时间（整个服务器）。暂停时 NPC 不走实体刻，任务、调度、脚本的 `@Update` 和每刻回调都停，技能冷却按 NPC 时钟算也停。不存档。
- **NPC 复制库**（Q+U、控制界面工具栏右边的按钮，或者「NPC 复制法杖」）：把 NPC 的名字、标签、背包、装备、挂载的脚本和参数、属性记成一条记录（不记阵营、主人、当前生命值、冷却）。
  左边是分类，右边是记录；拖记录到分类上就移过去，输入框加按钮给记录 / 分类改名、建分类。「放出」：控制模式里关掉窗口再点地面（按住 Shift 接着放，右键取消），法杖打开的放在看着的地方。
  放出来的 NPC 主人是放的 OP（跟着 OP 的阵营），生命值满。复制法杖右键 NPC 直接记进「未分类」。
- 放出走统一生成入口 `NpcSpawn`（原因 `lordera:library`）。
- 记录存在存档目录 `lordera/npc_library/<分类>/<名字>.nbt`，一个分类一个文件夹，直接改文件夹也行。所有操作都要 OP（权限等级 2）。

## 动画（客户端脚本声明）

客户端脚本在 `init()` 里注册动画（原版 `AnimationDefinition`）和优先级，并指定默认姿势用哪个：

```java
ClientAnimations.register(ResourceLocation.parse("mymod:npc/cast"), def, 15);
ClientAnimations.setDefault("walk", null);    // 停用默认走路动画，回到原版玩家模型
```

服务端用 `NpcAnimation.play(实体, id, 刻数)` 播动作，用 `stop` 停。同步只发动画 ID、起始刻和实例号，只在变化时发；玩家开始看见这个实体时补发一次。NPC 和玩家都行：玩家套在原版人形模型上（同样的骨骼名，帽子、袖子、裤子跟着动），只套关键帧动作，原版的走路、挥手照旧在下面；程序动画、默认姿势只给 NPC。

**自定义动作 `Actions`（原版姿势 + 动画 + 身体部位）**：`Actions.act(姿势, 动画, 刻数, 占的部位)` 是一个行为树节点，NPC、玩家、原版生物共用。姿势是原版的 `Pose`：`SWIMMING` 就是原版的趴下爬行（碰撞箱变矮、能钻一格高的洞、爬行速度），还有 `CROUCHING`、`SLEEPING`、`FALL_FLYING`、`SPIN_ATTACK`……玩家两端一起设原版强制姿势，原版照常按姿势算碰撞箱、速度和视角高度，头顶挤不下就站不起来。占的部位走统一仲裁：占着腿时玩家的键盘移动被断开、NPC 的移动等着，占着手时不能用物品；不占就填 0。结束、被顶掉、被撤都恢复原来的姿势、停掉动画。

```java
// 玩家技能：趴下 3 秒（能爬着走）
return Actions.act(Pose.SWIMMING, null, 60, 0);
// 翻滚：蹲姿 + 自己的动画，12 刻里断开移动和用物品
return Actions.act(Pose.CROUCHING, ResourceLocation.parse("mypack:roll"), 12, BodyParts.LEGS.bit() | BodyParts.HANDS.bit());
// 按键切换：一直趴着，再按一次 Orders.stop
Orders.order(player, Actions.act(Pose.SWIMMING, null, 0, 0));
```
`Actions.pose(实体, 姿势)` 直接设、不自动放开（`null` 放开）。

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

写一个继承 `CustomProj` 的类，重写需要的设置和回调；同一个对象可以发很多发，每一发自己的状态在 `Proj` 里。飞行、碰撞、同步都是原版的，投射物不存档。

```java
static final class Orb extends CustomProj {
    @Override public double gravity() { return 0; }          // 不受重力（负数 = 原版默认）
    @Override public int lifetime() { return 120; }          // 到点调 onExpire 再消失（0 = 不限）
    @Override public int pierce() { return 2; }              // 能多穿 2 个
    @Override public int bounces() { return 1; }             // 撞墙弹 1 次（bounceKeep 保留速度）
    @Override public Motion motion() { return Motion.homing(0.12).after(10); }   // 先直飞 10 刻再追踪
    @Override public boolean canHit(Proj p, Entity e) { return super.canHit(p, e) && e instanceof LivingEntity; }
    @Override public void onHitEntity(ServerLevel level, Proj p, EntityHitResult hit) { hit.getEntity().hurt(...); }
}
Proj p = new Orb().launch(level, npc, from, dir.scale(0.8), new ItemStack(Items.ENDER_PEARL), 1.5F, enemy);
```

- **发射**：`launch(...)` 投掷物，`appearance` 是物品外观（空 = 不画，只靠 `Shaders.on(p.entity(), ...)` 或粒子）；`arrow(level, 主人, 起点, 速度, 伤害, 能否捡回, 目标)` 发原版箭（插地、暴击、原版伤害击退，`pierce()` 用原版穿透等级）。
- **设置**：`gravity` `drag` `lifetime` `pierce` `hitInterval`（穿透时同一实体多久能再被打） `bounces` `bounceKeep` `motion` `canHit`。
- **回调**（服务端）：`onLaunch` `onTick` `onHitEntity` `onHitBlock`（原版方块回调之后、弹跳之前） `onExpire`。默认的消失、穿透计数、弹跳在回调之后由内核做，回调里 `p.discard()` 提前结束。
- **运动 `Motion`**：每刻在原版飞行前改速度，可以 `then` 叠加、`after(刻)` 延后：`homing(转向 0～1)`、`accelerate(每刻, 上限)`、`wave(振幅, 周期)`、`orbit(半径, 每刻度数, 高度)`（绕目标或主人）、`boomerang(飞出刻数, 转向)`；自己写就是 `(p, v) -> 新速度`。运行中 `p.setMotion(...)`、`p.setTarget(...)` 换。
- `Proj`：`entity()`（原版实体）、`owner()`、`target()`、`age()`、`pierced()`、`bouncesLeft()`、`data()`（这一发的脚本数据）。

## 自定义射线和区域场

- `CustomBeam` 用原版碰撞查询先定位挡住射线的方块，再找这段以内第一个符合条件的生物。脚本通过 `accepts`、`draw`、`onHitEntity` 和 `onHitBlock` 控制资格、外观和命中行为。示例 `PrismBeam`、`PullBeam` 暂存在 `test/script-staging/`（见第 15 节）。
- **延迟补偿 `Rewind`**：玩家开枪瞄的是他屏幕上的位置，比服务器晚一点。自己写枪、激光、挥砍时用 `Rewind.ray(开枪的人, 起点, 终点, 放大, 筛选)` 代替原版的实体射线，按他看到的位置算；要打穿一串用 `pierce`，要自己判断用 `box(实体, Rewind.age(开枪的人))`。它不管方块，终点先用原版 `clip` 截短。`CustomBeam` 已经用上了。NPC 开枪不受影响；箭、弹幕、刚体和船不补偿。最多补多少在服务端设置里。
- `CustomField` 用原版效果云显示场，每 8 刻采样一次成员，提供 `onEnter`、`onStay` 和 `onLeave`。恢复法阵在进入时治疗，迟滞场给停留的敌方 NPC 刷新短缓速效果。
- 烟雾也继承 `CustomField`，用 `configure(cloud)` 配置半径变化和原版药水效果，用 `tracksMembers()` 关闭额外的脚本采样。见 `effects/SmokeCloud.java`。

## 询问节点：行为树里直接用选择树的节点

技能的选择树节点（`Select.units / enemyUnits / point / block / building / task / mode().branch(...) / option().from(...)`，
`exactly / between / within / where`）可以原样放进行为树，让 NPC 问玩家：

```java
Nodes.sequence(
    Tasks.ask("mymod.ore", GdynNpc::ownerPlayer, SelectionSpec.root()
            .then(Select.mode("how")
                .branch("dig", Select.block("at").within(32))
                .branch("buy", Select.building("shop").where((npc, b) -> ...))))
        .timeout(600),
    Nodes.run("phase.mymod.go", npc -> {
        SelectedArgs a = Exec.board().get(Tasks.ANSWER);   // 读法和技能的 target.args() 一样
        if (a.is("how", "dig")) { ... a.point("at") ... } else { ... a.building("shop") ... }
    }))
```

**服务端只管复核和收答案，怎么选全在客户端。**

- 服务端（`Choices.select`）发出去的只是树的结构；选项节点按问话的 NPC 先展开好（`from(npc)`），一起发。
- 答案回来按树复核：数量、种类、声明式规则、`where`（所属者是问话的 NPC）、`within`（从 NPC 量）、选项是不是还能选。
  不过就在动作栏提示原因、重新发同一个请求；过了写进 `Tasks.ANSWER`、调 `.then`。
- 客户端按请求的种类（`.kind(...)`，默认 `Choices.NPC`）找客户端脚本登记的渲染器：

```java
// 客户端脚本：NPC 的询问画成头顶气泡，自己选完交答案
ClientChoices.renderer("mymod:bubble", r -> {
    SelectionSpec tree = r.tree();             // 结构：节点种类、数量、分支、选项（node.listed()）
    ...
    ClientChoices.answer(r.id(), ClientChoices.args().value("how", "buy").building("shop", buildingId));
});
// 只想改标题、其余照默认：
ClientChoices.renderer(Choices.NPC, r -> ClientChoices.select(r.withTitle(...)));
```

- 没登记的种类、或渲染器调 `ClientChoices.select(r)`：默认流程，和技能的选择会话同一套——控制模式里按节点瞄准，
  模式节点 ←/→，选项节点弹窗，带 `where` 的节点每选一个问服务端一次。取消（右键 / Esc / 关弹窗）就是 `ClientChoices.reply(id, -1)`。
- 内置 `core:BasicViews` 给 `Choices.NPC` 的询问在标题前加上是谁问的，然后走默认流程。
- 语言键：标题 `ask.<询问ID>`，节点提示 `ask.<询问ID>.<节点>`，模式名 `ask.<询问ID>.mode.<值>`；选项的名字是选项自己的语言键。
- 值节点（`Select.value`）只能由输入层填，询问里请用 `optional()` 或换成选项节点。

技能和询问的区别只在发起：技能是玩家点按钮、选完整批交给 `cast`；询问是行为树抛出来、选完交回这个节点。原来的 `Tasks.pickTarget`、
`Choices.requestTarget` 和只给一串选项的 `Tasks.ask` 都删了，用一个节点的询问代替（`Select.point("at")`、`Select.option("pick").from(...)`）。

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

**防连放**：选中一招后，这招在这个 NPC 身上减分 `分数 × (1 - 力度 × 剩余比例)`，在窗口内线性恢复（默认力度 0.5、100 刻）。`selector.withRepeatPenalty(力度, 刻数)` 调，力度 0 关掉。招按候选函数认；几个候选想共用一份减分，`new Choice(分, 动作).key("mymod:fire")`。

`withOverride((npc, enemy) -> ...)` 的规则在评分前执行。比如目标超过 10 格且射击技能可用时直接返回射击节点，其余候选不再评分。返回 `null` 就继续尝试后续规则和评分。这个选招属于当前战斗任务，在执行玩家攻击命令时也能使用。战斗之外的自主行为写成常驻分支或挂在上层调度者的树里（旧的逐 NPC 技能评分扫描 `@Effect(auto)` / `utility` / `autoTarget` 已删除）。

## 改配方、标签、掉落（规则脚本）

规则脚本（`RuleScript`，Q+L 挂）重写这三个方法就能改原版和别的模组的数据，摘掉脚本就还原：

```java
public class MyPack extends RuleScript {
    @Override public void recipes(RecipeEdits r) {
        r.remove("minecraft:iron_sword");                          // 按配方 ID
        r.removeOutput(Items.TNT);                                 // 产出 TNT 的全删
        r.shaped("mypack:blaze_sword", new ItemStack(Items.DIAMOND_SWORD), new String[] {" D ", " D ", " B "},
                 'D', Items.DIAMOND, 'B', "#c:rods/blaze");          // 原料：物品、物品 ID、#标签、Ingredient
        r.shapeless("mypack:easy_bread", new ItemStack(Items.BREAD, 2), Items.WHEAT, Items.WHEAT);
        r.smelting("mypack:flesh_to_leather", Items.ROTTEN_FLESH, new ItemStack(Items.LEATHER), 0.1F, 200);
        r.json("mypack:cut", "{\"type\":\"minecraft:stonecutting\", ...}");   // 任何配方类型，模组的也行
    }
    @Override public void tags(TagEdits t) {
        t.items("c:foods", Items.ROTTEN_FLESH);
        t.add(Registries.ITEM, "mypack:blades", "#minecraft:swords", "#minecraft:axes");   // 任何注册表
        t.remove(Registries.ITEM, "c:foods", Items.POISONOUS_POTATO);
    }
    @Override public void loot(LootEdit l) {                       // 每次掉落都调：怪物、箱子、方块、钓鱼……
        if (l.is("minecraft:entities/zombie") && l.killer() instanceof Player) l.add(new ItemStack(Items.EMERALD));
        l.replace(Items.IRON_INGOT, new ItemStack(Items.GOLD_INGOT));
    }
}
```

- 配方和标签在数据包加载完（包括 `/reload`）、脚本重载后各算一次，每次都从数据包原来的内容重新算，然后发给所有玩家。用到标签的配方、掉落和别的模组马上按新的算。
- 掉落用一个全局战利品修改器（`gdynworld:script_loot`），每次掉落现改，不用重载；没有脚本写 `loot` 时什么都不做。
- 多个规则脚本按挂载顺序执行。示例：`demo/DataEditsDemo.java`。

## 伤害语义（`Damage`、`Hit`）

每一次伤害（原版的、别的模组的、脚本的）在原版算护甲之前，先过我们自己的受伤事件，带一组语义标签（和技能标签同一套，认上级）：

1. 从原版伤害类型翻译：投射物 → `projectile`、`ranged`；直接动手 → `melee`；火 → `fire`；爆炸 → `explosion`、`area`；魔法 → `magic`。
2. 脚本打的自己带：`Damage.hurt(目标, 来源, 6, PartSet.of(Parts.LIFESTEAL))`；技能执行中打出的伤害自动带这个技能的标签。
3. 依次交给：攻击者身上脚本的 `onDeal(self, hit)` → 被打的 `onDamaged(self, hit)` → 规则 / 维度脚本的修改点 `@Around("tree:lordera:combat/damage")`。都可以改 `hit.amount`、`hit.tag(...)` / `untag(...)`、`hit.cancelled = true`。

原版真的扣了血以后，`Damage.DEALT.on(d -> ...)` 的订阅者拿到这一下（`d.hit()`、`d.dealt()` 扣了多少）。真的死了发 `Damage.KILLED`。

**连击**：原版受伤后半秒内，不比上一下重的伤害都打不进去。带 `rapid` 标签（`Parts.RAPID`）的不受这个限制，每一下都算，也不会让别人的攻击打不进去。机枪、喷火、多段斩写在 `Damage.hurt` 的标签、技能的标签或伤害类型的标签里都行。击退也是每一下都有，不想把人推走就用不带击退的伤害类型。

**吸血**是默认开着的内置规则脚本 `core:BasicLifesteal`：带 `lifesteal` 的伤害扣了血，攻击者按比例（参数，默认 0.5）经 `Lifesteal.of` 回血，所以 `lordera:combat/lifesteal` 的翻倍、减疗、转吸收照样生效。让原版攻击也吸血，挂一个效果脚本：

```java
@Script(tags = "buff")
public class Bloodlust extends EffectScript<LivingEntity> {
    @Override public void onDeal(LivingEntity self, Hit hit) {
        if (hit.has(Parts.MELEE)) hit.tag(Parts.LIFESTEAL);   // 这段时间近战都吸血
    }
}
```

## 脚本物品和方块（`ScriptItem` / `ScriptBlock`）

### 独立内容脚本与已有注册对象

每个具体内容入口使用与文件同名、非抽象、有无参构造的顶层类。可以通过自定义抽象基类间接继承，也可以直接继承 `BlockScript` 或 `ItemScript`，无需 `@Script` 和世界规则挂载。每次加载每个类只创建一个共享实例。不要把单个方块或物品堆的状态放在实例字段里。

**示例一**　保存为 `LampBlock.java`。在脚本 `lang/zh_cn.json` 和 `lang/en_us.json` 分别追加 `"block.example.lamp": "晶灯"` 和 `"block.example.lamp": "Crystal Lamp"`。重载后用 `/lordera give @s example:lamp` 测试。

```java
import com.gaodynasty.gdynworld.api.script.BlockScript;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class LampBlock extends BlockScript {
    public String id() { return "example:lamp"; }
    public void configure(ScriptBlock def) {
        def.cube("minecraft:block/amethyst_block").hardness(1.5F).light(12);
    }
    public void onPlace(BlockState state, Level level, BlockPos pos) {
        level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(state));
    }
}
```

**示例二**　保存为 `AppleHook.java`。吃完原版苹果时额外恢复一点生命，苹果保留原有注册对象和外观，不分配物品空位。

```java
import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public final class AppleHook extends ItemScript {
    public String id() { return "minecraft:apple"; }
    @After("finish")
    public void afterEating(ItemStack stack, Level level, LivingEntity user) {
        user.heal(1.0F);
    }
}
```

- 新 ID 使用 `configure(ScriptBlock)` 或 `configure(ScriptItem)` 的完整 builder 和已有空位池。物品语言键为 `item.<命名空间>.<路径>`。仅重写的回调替换 builder 上的同名回调。方块定时回调须同时重写 `tickInterval()` 返回正数和 `onTick`，仅存数据可重写 `keepsData()`。掉落返回 null 时默认掉自身，空列表表示不掉落。
- 已注册的物品和方块 ID 跳过 configure，使用切面注解挂接。方块切点为 `use`、`place`、`break`，物品切点为 `use`、`useOn`、`hit`、`finish`、`tick`、`tooltip`。远程专服不会下发 Java tooltip 回调。
- 工具类的物品重写 `useFirst()` 返回 true（轻量写法 `def.useFirst(true)`）：右键点方块、点刚体时物品先生效，不会先开箱子、坐上车。点船上的方块时玩家的位置和视线也是真世界的，可以直接 `Bodies.ray`。
- `BlockScript.blockOf("example:lamp")`、`ItemScript.itemOf("minecraft:apple")` 先找逻辑绑定，再找注册表。两个类的 `holderOf(id)` 和 `registryIdOf(id)` 返回真实 Holder 和注册 ID，未找到时静态查询返回 null。实例可直接用 `block()` 或 `item()`、`stack(count)`、`is(state)` 或 `is(stack)`。在回调里查询新对象，收集阶段可能尚未绑定。

### 静态句柄

游戏运行中新加、热改物品和方块，不用重启。写成任何脚本类里的静态常量（脚本不用挂上，加载了就生效）：

```java
static final ScriptItem WAND = ScriptItem.define("mypack:frost_wand")      // ID 自己起，带命名空间
        .texture("local:items/frost_wand").handheld().emissive()           // 外观
        .shader("gdynworld:model_frozen", 0xCC88DDFF).glint()               // 特效
        .durability(64).rarity(Rarity.RARE)                                 // 性质（原版物品组件）
        .onUse((level, player, hand, stack) -> { ...; return InteractionResult.SUCCESS; });
static final ScriptBlock ORE = ScriptBlock.define("mypack:glow_ore")
        .cube("local:blocks/glow_ore").emissive().light(9)
        .hardness(4).tool("pickaxe").needsTool().drops(s -> List.of(RUBY.stack(2)));
```

- **外观**：物品有平面 `texture`（多层）、`handheld`、Java 模型 `model`（Blockbench 导出的 json，或内置模型 ID）、`obj`、3D 几何体 `geo`；方块有 `cube`（1 张或顶、侧、底 3 张）、`model`、`obj`。加 `emissive` 自发光，`.png.mcmeta` 动画贴图原样生效，物品还能 `shader` 叠一层模型着色器（开光影包时不画）。
- **文件**：外置放服务端 `gdynworld/packs/<包>/assets/items/`、`blocks/`，写 `local:items/名字`；模型 json、mtl 里引用的外置贴图和父模型一起下发。内置的直接写 ID。
- **方块的四个池子**：原版启动时按方块定死碰撞、遮挡，所以按声明自动选实心（默认）、透明（`cutout` / `translucent`）、无碰撞（`noCollision`）、自定义形状（`shape`）。硬度、亮度、声音、掉落、挖掘工具（自动进 `mineable/` 标签）、行为随时可改。
- **方块的多个状态**：所有脚本方块都有原版方块属性 `stage`（0～15）。上面写的外观、亮度、形状、信号是状态 0；`.stage(1, s -> s.cube(...).emissive().light(15).signal(15))` 给状态 1 改其中几项，没写的跟状态 0 一样。`ScriptBlock.stageOf(state)` 读，`ScriptBlock.setStage(level, pos, n)` 换（通知周围，亮度、红石跟着变），`withStage(state, n)` 只算不放。状态存在方块本身（区块存档、`/setblock 方块[stage=2]` 都认），不用方块实体。红石：`.signal(强度)` 输出信号，`.onNeighbor((state, level, pos, power) -> ...)` 周围方块或红石变了时调，`power` 是收到的最强信号。形状只在自定义形状池生效（任一状态写了 `shape` 就进这个池）。示例：`demo/StageBlockDemo.java`（开关灯、会长大的水晶芽）。
- **名字**：脚本语言表 `item.命名空间.名字`、`block.命名空间.名字`。
- **拿到**：`WAND.stack(n)`、`ScriptItem.stackOf("mypack:frost_wand", n)`、`/lordera give @s mypack:frost_wand`、创造栏「脚本物品和方块」。
- **热改**：服务端改了文件或脚本，客户端先把要用的外置文件下齐（按哈希缓存在本机），然后只换变了的贴图和模型，不重载资源，几十毫秒的事。新贴图放在方块图集预留的空白页里（512×512，大约一千张 16×16），放满了才重载一次。换世界、换空位也不重载。物品性质改了以后，世界里已有的物品马上按新的算。客户端设置「脚本物品直接换上」可以关。
- **脚本之间怎么对上**：都按 ID。物品、方块用 `define` 的 ID（`ScriptItem.stackOf` / `idOf`、`ScriptBlock.blockOf` / `idOf`），效果用效果脚本的 ID（`EffectScript.of(level, "Chill", ticks)`）。示例：`demo/SlotContentDemo.java`、`demo/Chill.java`。

## 方块实体、按键、附魔、伤害类型

**脚本方块的方块实体**：`ScriptBlock` 写了下面任何一项，就自动带一个方块实体（只有这些方块才有，矿石这种普通方块不带）：
- `geo("local:blocks/x", "minecraft:block/stone")`：3D 几何体，跟着朝向转；第二个参数是破坏粒子用的贴图。
- `shader("gdynworld:model_frozen", 0xAARRGGBB)`：再叠一层着色器特效。
- `keepsData()`：每一格存自己的数据，`ScriptBlock.data(level, pos)` 拿到 `CompoundTag`，改完 `ScriptBlock.save(level, pos)`（存档、同步客户端）。
- `onTick(间隔, (state, level, pos, data) -> ...)`：定时回调，按位置错开。

已经放着的方块改成要方块实体、要定时的，要重新放才生效。

**脚本按键**（客户端脚本）：`ClientKeys.define("mypack:dash", GLFW.GLFW_KEY_V).onPress(...)`，出现在「选项 → 按键 → 领主纪元 · 脚本」里，玩家能改键；名字在脚本语言表 `key.命名空间.名字`。同一个 ID 在本机一直占同一个位，改过的键重启也在。`ClientKeys.Where` 选游戏里、控制模式或任何时候生效。

**脚本附魔**：`ScriptEnchant.define("mypack:vampiric").items("#minecraft:swords").inTable().onDeal((等级, 攻击者, hit) -> ...)`。附魔台、铁砧、附魔书、`/enchant` 都按原版走，效果写在 `onDeal`（主手）、`onDamaged`（身上最高）、`onMine`（挖掉方块）。名字 `enchantment.命名空间.名字`，最高 5 级。`/lordera give @s enchanted_book/mypack:vampiric` 给一本书。

**脚本伤害类型**：`ScriptDamage.define("mypack:frost").tags(Parts.MAGIC).vanilla("minecraft:bypasses_armor")`，打人用 `target.hurt(FROST.source(level, 凶手), 6)`。用它打的伤害自带这些语义标签，原版标签（无视护甲、算火焰……）也生效。死亡信息 `death.attack.命名空间.名字`（`.player` 是被谁打死）。

附魔、伤害类型原版进世界时就读死了，所以用的是内置数据包里预留的空位（各 64 个，数量在 `config/gdynworld-slots.json`，不够时重启服务器按「已用 + 预留空位」扩；客户端跟着服务器走，不用重启）。示例：`demo/SlotContentDemo.java`、客户端 `client_scripts/demo/KeyDemo.java`。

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

## 加载和上传的消息：`Notices`

「正在编译」「下载到哪了」「哪里出错」这些显示在玩家右上角的小窗里，不进聊天栏。按 F9（可改）看全部，点一条就复制。开着聊天栏时点小窗也行。

```java
// 服务端
Notices.send(player, "notice.mypack.import", Notices.Level.BUSY, Component.translatable("mypack.importing"));
Notices.send(player, "notice.mypack.import", Notices.Level.GOOD, Component.translatable("mypack.imported", 12));
// 客户端，每刻调也行，进度 0～1，不知道就写 -1
ClientNotices.busy("notice.mypack.import", tr("mypack.importing"), 0.4);
ClientNotices.done("notice.mypack.import");
```

第二个参数是这一类事的语言键。同一类只占一行，新的盖掉旧的，`BUSY` 等下一条来结束。玩家自己敲命令问的结果照旧发聊天栏。

## 搜索框和输入法

自己做搜索时用 `PinyinSearch.matches(名字, 输入)`（`api.script.client`），代替 `contains`：照字面找，也认全拼、首字母、混着打，「红石火把」打 `hongshi`、`hshb`、`红shi` 都算。多音字哪个音都行，跟着玩家的「拼音搜索」「模糊音」设置走。界面库的下拉筛选、命令面板、`AssetGrid` 已经带了。

没有输入框在收文字时输入法是断开的。原版 `EditBox` 和界面库的 `textField` 会自动接上，什么都不用写；完全自己画、自己收字的控件不会，改用这两种。

## 自己写界面：`api/ui`

客户端脚本写一个 `View`，`Ui.open(new ShopView())` 打开。不依赖别的模组。

```java
import com.gaodynasty.gdynworld.api.ui.*;
import java.util.List;

public final class ShopView extends View {
    private final UiState<String> query = state("");
    private final UiState<Double> count = state(1.0);

    @Override protected void build(Build ui) {
        ui.window(tr("mypack.shop.title")).width(320).height(240).build(() -> {
            ui.row().gap(6).build(() -> {
                ui.textField(query).placeholder(tr("mypack.shop.search")).grow();
            });
            ui.scroll().grow().widthPercent(100).gap(4).build(() -> {
                for (String id : List.of("apple", "bread")) {
                    if (!id.contains(query.get())) continue;        // 读了 query，改它时只重搭这一段
                    ui.row().key(id).gap(6).center().build(() -> {
                        ui.text("[item:" + id + "] " + id).grow();    // 文字认内联标记
                        ui.button(tr("mypack.shop.buy"), () -> buy(id)).primary();
                    });
                }
            });
            Widgets.stepper(ui, count, 1, 64, 1);
            ui.canvas(p -> p.box(0, 0, p.w, 4, 2, Paint.fade(p.text(), 0.15f))
                            .box(0, 0, (float) (p.w * count.get() / 64), 4, 2, p.accent()))
              .widthPercent(100).height(4);
        });
    }

    private void buy(String id) { Ui.toast(tr("mypack.shop.done"), Ui.ToastKind.GOOD); }
}
```

- **状态。** 字段写 `state(初值)`。`build` 里读了谁，谁变了就只重搭读它的那一段。不要在 `build` 里改状态。要在 `build` 外看一眼、不想被它触发，用 `peek()`。
- **列表里的每一项写 `.key(...)`**，不然增删时焦点、滚动、动画会串。上千行用 `ui.list(...)`，只搭看得见的。
- **布局。** `row / column / stack / grid / scroll`，`grow()` 占满剩下的，`gap`、`padding`，放不下就换行写 `wrap()`。单位是界面像素，跟着玩家的界面缩放。
- **控件。** 基本的在 `Build`（按钮、输入框、滑块、下拉、标签页、树、表格、代码编辑、曲线、渐变、节点图、时间轴、实体预览……），组合的在 `Widgets`（色轮、双头滑块、三维数、方向盘、仪表、折线、雷达、热力图、火焰图、序列帧、标签、录快捷键、抽屉、对比、分步……）。素材格子用 `AssetGrid`，可拖动停靠的面板用 `Dock`，标签右边的按钮能把面板拖成单独的系统窗口；写了 `.remember("名字")`，玩家拖好的分栏记在本机。
- **窗口。** 顶层的 `ui.window(标题)` 自带标题栏、右上角的铺满和关闭、拖动、拉边拉角，位置和大小按界面类记在本机，不用自己再画叉号。
- **大小。** 自有界面不跟着原版自动缩放放到最大：按「宽至少 760、高至少 420」取最大的一档，不超过玩家设的界面尺寸。`width`、`height` 写在这个范围里就不会被压扁。
- **树。** `Graph` 连好线后调 `autoLayoutTree(横距, 纵距)` 就是从上往下的树，父节点在子节点正中间；`autoLayoutLayered` 是从左到右的。`node.folded` 写收起了几个，画成「+几」。
- **自己画。** `ui.canvas(p -> ...)`：`box line arc shape text icon image clip`，颜色用 `p.accent()`、`p.text()`、`p.color("--变量")` 才会跟着主题。鼠标写 `.onPointer(...)`，按下、拖动、滚轮都在里面，返回 true 表示用掉了。
- **文字认内联标记**（全部写法见源码仓库 `creation-expansion/docs/inline-example/README.md`），比如 `[item:apple]`、`[b]粗[/b]`、`[button:名字]字[/button]`。显示玩家写的字、文件内容时加 `.plain()`。按钮按下去做什么写在这段文字的 `.onTag(tag -> …)`。
- **命令、撤销。** 重写 `commands()` 就有 Ctrl+P 命令面板（中文可以打拼音首字母），重写 `history()` 就有 Ctrl+Z / Ctrl+Y。`Ui.contextMenu(...)` 右键菜单，`Ui.toast(...)` 通知条。
- **拖文件进来。** 控件写 `.onFiles(files -> …)`，返回 false 就往外层找，最后给 `View.onFilesDrop`。`file.kind()` 看的是文件内容（PNG、JPEG、GIF、OGG、GLB、NBT、ZIP、JSON、JAVA、TEXT），不信扩展名。
- **世界里的面板。** `Ui.world(x, y, z, 朝向, 宽, 高, view)` 摆在世界里，`Ui.onBody(syncId, 位置, 朝向, 宽, 高, view)` 装在船和车上跟着走。1 格是 128 界面像素，正面朝 +Z。第一人称准星指着能点的控件时，左右键都算点，滚轮滚列表，被方块、刚体、生物挡住就点不到。不能在上面打字。不要了调 `close()`，脚本热重载、退出世界会自动撤。
- **样子。** 主题是玩家在客户端设置「界面主题」里选的（暮色、浅色纸、原版、液态玻璃），默认暮色。单个界面要改就重写 `stylesheet()`，写法像 CSS。
- **热重载**时开着的界面原地换新，状态、滚动、焦点留着。
- **看例子**：`/lordera_client ui gallery`（基本控件）、`ui widgets`（组合控件）、`ui editor`（可视化编辑器）、`ui graph`（节点图）。`Ctrl+Shift+I` 看每个控件的位置和耗时。

### 数据在服务端的界面：`UiSession`

商店、任务板这类界面，钱和库存只能服务端说了算。服务端脚本写一个会话，客户端脚本写怎么显示，网络包不用管。

```java
// 服务端脚本：new ShopSession().open(player);
public class ShopSession extends UiSession {
    public final Synced<Integer> money = synced(0);          // 字段名就是客户端用的名字，set 之后这一刻末尾发过去
    public ShopSession() { super("mypack:shop"); }
    @Override protected void onOpen(ServerPlayer who) { money.set(Coins.of(who)); }
    @Override protected boolean stillValid(ServerPlayer who) { return who.distanceToSqr(at) < 64; }   // 每 10 刻查，走远自动关
    @UiAction public void buy(ServerPlayer who, String id, int count) { /* 价格、库存自己查，客户端发来什么都别信 */ }
}
// 客户端脚本的 init()：
Ui.session("mypack:shop", link -> new ShopView(link));
// ShopView 里：
UiState<Integer> money = link.value("money", 0);             // 只读
UiState<Double> price = link.edit("price", "setPrice", 1.0); // 给滑块、输入框用：拖的时候不会被旧值拽回去，服务端不收就变回来
ui.button("买", () -> link.send("buy", "apple", 1)).enabled(!link.busy("buy"));
```

- 值和参数只能是布尔、整数、小数、字符串，以及字符串列表、整数列表。单个字符串最多 2048 字节（中文一个字 3 字节），一次动作最多 4 KB，所有同步值加起来最多 32 KB；服务端放多了 `set` 直接报错，客户端发多了界面上会提示。
- 关掉界面会话就关。走远（`stillValid`）、死亡、换维度、断线、脚本重载、动作里抛异常也会关，`onClose` 告诉你是哪种。
- 每个对象只能开一次；一个玩家最多同时开 8 个；同一个界面再开会顶掉旧的。
- 有物品格的界面照旧用原版容器。完整例子在 `examples/ui-session/`。

## 脚本可以自己提供抽象层

用面包房举例。先看 `demo/parts/Bakery.java` 和 `demo/parts/Kitchen.java`。面包房只负责装配，厨房负责配方和供需。要让旅馆也会做面包，给旅馆加一个厨房字段即可。等多种建筑都需要同一套生产周期，再把公共流程提到抽象基类里。

| 放在哪里 | 适合放什么 |
|---|---|
| 外部脚本的公共类型和方法 | 配方接口、计算方法和数据结构。其他脚本可以直接调用，纯数据对象不需要注册。 |
| 抽象脚本基类 | 同一类脚本共用的生命周期、参数、钩子和默认流程。只挂具体子类。 |
| 实例字段组件 | 可独立复用的能力。同一脚本能放多份，也能嵌套。服务端的 `ScriptPart` 和客户端的 `ClientPart` 都是可选基类。 |
| 具体脚本 | 选择组件、传初值、决定触发时机和表现。用到哪个能力就装哪个。 |

例如下面是已有示例的两个字段。它们属于同一座建筑，生产参数分别是 `fast.runs` 和 `slow.runs`。

```java
final Kitchen fast = new Kitchen(200);
final Kitchen slow = new Kitchen(600);
```

- 公共层尽量只依赖引擎 API 和更基础的脚本类型。需要由具体玩法决定的规则，用接口或可重写方法传入，避免公共层反过来引用具体玩法。
- 组件字段名会进入参数存档路径，字段技能的名字还决定技能 ID 和冷却键。发布后改名要考虑已有存档。每份有状态的组件单独创建。
- 服务端按依赖关系重载，未变的实例可能保留。避免长期缓存其他脚本的实例，在卸载时解除自己建立的订阅。客户端脚本目前仍整套重新初始化。
- 简单脚本直接写即可。函数式 `ScriptDef` 没有脚本类可继承，需要组件树时选类式脚本。

## 脚本继承：写一个基类，别的脚本继承它

脚本类可以继承别的脚本文件里的**抽象基类**。基类本身不挂（也不会报「不是脚本」），子类挂上时基类里的东西都算它的：

| 写在基类里的 | 子类怎么得到 | 子类怎么改 |
|---|---|---|
| 技能（内部 `@Effect` 类） | 直接有，技能 id 还是类名 | 写一个**同名**内部类就顶掉基类的 |
| `@Update`、`@Before` / `@After` / `@Around` / `@Replace`、`@Button` 方法 | 直接生效 | 普通 `@Override` 重写方法、**不用再写注解**，基类的间隔 / 目标照样生效，调的是子类的实现；要改间隔、目标就在重写的方法上再写一遍注解 |
| `Param` 参数 | 直接有，基类代码里 `SHOTS.get(this)` 对子类实例照样是一次数组读 | 不能用同一个 id 再声明一遍（报错）；每个子类不一样的值写成可重写的方法 |
| `@Script(tags, cancels)` | 整条继承链合起来 | 子类再写 `@Script` 追加；`defaultOn`、`multi` 用最近那一层写的 |
| 语言键 | 技能名 `effect.基类.技能` 子类没写时自动用；参数、按钮按声明它的类找 | 写 `effect.子类.技能` 就用子类自己的 |

```java
// demo/inherit/Volley.java：基类，只写一次技能、参数、定时逻辑
public abstract class Volley extends NpcScript {
    static final Param.Int SHOTS = Param.integer("shots", 3).range(1, 10);
    protected abstract void shoot(GdynNpc npc, int index);   // 子类必须填
    @Update(interval = 40) public void idle(GdynNpc npc) {}  // 子类可以改

    @Effect(cooldown = 100)
    public class Fire extends Skill<GdynNpc> {               // 非静态内部类：直接调外面的 shoot
        @Override public Node task(SkillTarget t) {
            GdynNpc npc = t.actor(GdynNpc.class);
            for (int i = 0; i < SHOTS.get(Volley.this); i++) shoot(npc, i);
            return null;
        }
    }
}

// demo/inherit/ArrowVolley.java：子类，只写不一样的
public class ArrowVolley extends Volley {
    @Override protected void shoot(GdynNpc npc, int index) { /* 射箭 */ }
    @Override public void idle(GdynNpc npc) { /* 不用写 @Update，每 40 刻照样调这里 */ }
}
```

- 写法建议：**每个子类不一样的常量**（伤害、射速、弹匣）写成基类里可重写的方法或一个 `spec()` 记录；**玩家要在面板里调的值**才用 `Param`。
- 基类和子类可以在不同文件、不同文件夹；改了基类，继承它的脚本自动一起重编。
- 继承链只算脚本自己写的那几层，到 `NpcScript`、`LivingScript`、`BuildingScript` 这些引擎基类为止。

## 组件：用字段拼脚本

**组件**是放进脚本字段里的对象，挂脚本时跟着一起挂。**组件不用声明自己是组件**（就像基类不用声明自己能被继承）：脚本文件里写的类，只要里面有脚本的东西（`Param` 句柄、`@Update`、钩子、`@Action`、`@Button`、技能内部类、`@Part`、`onAttach` / `onDetach` / `processes` 这类方法），放进字段就是组件；只有数据的类不算。继承 `ScriptPart` 是可选的，多几个现成方法（`script()`、`name()`、`with(...)`），参数读法少一次查表。组件也能继承别的组件、组件里再放组件。脚本能写的东西组件都能写：技能（内部 `@Effect` 类）、`Param`、`@Button`、`@Update`、`@Before` / `@After` / `@Around` / `@Replace` 钩子，还有 `onAttach` / `onDetach`。回调发给组件自己，组件里直接用自己的字段。

```java
// demo/parts/Magazine.java：组件
@Part(value = "demo:magazine", implies = Parts.RANGED)    // 组件 ID：挂着它的实体就「有弹匣」，也算远程
public class Magazine extends ScriptPart {
    static final Param.Int SIZE = Param.integer("size", 8).range(1, 64);
    private final int reloadTicks;
    public Magazine(int reloadTicks) { this.reloadTicks = reloadTicks; }   // 构造参数 = 每个脚本不一样的常量

    @Update(interval = 5) public void tick(GdynNpc npc) { ... }           // 空仓自动换弹
    @Effect(cooldown = 20) public class Reload extends Skill<GdynNpc> { ... }
}

// demo/parts/Musketeer.java：脚本只写自己的事，弹匣整套拿来用
public class Musketeer extends NpcScript {
    final Magazine mag = new Magazine(60);
    @Effect public class Shoot extends Skill<GdynNpc> {
        @Override public Node task(SkillTarget t) { if (mag.take()) { /* 射 */ } return null; }
    }
}
```

- **组件名就是字段名**：面板上的参数是 `mag.size`，存档按组件名分开。同一个组件类可以放好几份（`final Magazine left = ..., right = ...;`），各是各的参数和状态。组件里还能再放组件，名字是 `外层.里层`。
- 字段要在声明处给值（`final X x = new X(...)`）。组件按**字段里实际放的对象**定类型：`final Volley wide = new SnowVolley();` 读的是 `SnowVolley` 的注解，匿名子类新加的钩子也算。同一个脚本类每次建出来的对象，各字段的组件类型要一样（不能按条件一会儿放这个一会儿放那个），不然挂载时报错。
- 组件里的技能 id 还是类名，脚本自己有同名技能时用脚本的。语言键写在组件类上（`effect.Magazine.Reload`、`param.Magazine.size`），哪个脚本用它都通用，也可以按脚本名另写一份覆盖。
- 组件里用 `script()` / `script(Musketeer.class)` 拿所在的脚本，`name()` 拿组件名；没继承 `ScriptPart` 的用 `Parts.scriptOf(this)`、`Parts.nameOf(this)`。
- 参数初始值：`new Magazine(60).with(Magazine.SIZE, 12)`（没继承基类的写 `Parts.with(new X(), X.P, 值)`）。玩家在面板上改过的存档值照样优先。
- 组件文件本身不挂，也不会报「不是脚本」。改了组件，用它的脚本自动一起重编。

**组件声明供需**：组件写 `processes(Object owner, Processes out)`，调度和脚本自己的 `processes` 一起收（建筑脚本里 `owner` 是建筑，NPC 脚本里是 NPC）。转换 ID 自动加组件名，同一个组件类放两份也不会撞：

```java
// demo/parts/Kitchen.java：任何建筑放一个就能做饭（不用继承什么）
@Part("demo:kitchen")
public class Kitchen {
    static final Param.Int RUNS = Param.integer("runs", 4).range(0, 16);   // 每座建筑、每份组件各自调
    private final int ticks;
    public Kitchen(int ticks) { this.ticks = ticks; }

    public void processes(Object owner, Processes out) {
        out.add("bread").in(Res.item(Items.WHEAT), 3).out(Res.item(Items.BREAD), 1)
           .runs(RUNS.get(this)).ticks(ticks).role(Role.RESIDENT).work(Work.PRODUCE);
    }
}

// demo/parts/Bakery.java：两条转换 fast.bread、slow.bread
public class Bakery extends BuildingScript {
    final Kitchen fast = new Kitchen(200);
    final Kitchen slow = new Kitchen(600);
    @Effect(interval = 20, button = false) public static class Bake extends ProductionSkill {}
}
```

饥饿、精力这类 NPC 属性也照这样写成组件（饿了声明一条只有输入的转换），谁要谁放一个。面板上改了参数，这个来源的供需马上重算。

**技能也是组件**：技能类（继承 `Skill`）放进字段就是一个技能，**字段名就是技能 ID**。技能类写在哪个文件都行，哪个脚本都能拿来用；同一个类放好几份就是好几个技能，冷却、参数、按钮各是各的：

```java
// demo/parts/Volley.java
@Effect(cooldown = 60, tags = Parts.RANGED)
public class Volley extends Skill<GdynNpc> {
    static final Param.Int ARROWS = Param.integer("arrows", 3).range(1, 12);   // 面板上调，每份各自
    private final float spread;                                                 // 构造参数：每份不一样的常量
    public Volley(float spread) { this.spread = spread; }
    @Override public Node task(SkillTarget t) { ... ARROWS.get(this) ... spread ... }
}

// demo/parts/Archer.java
public class Archer extends NpcScript {
    final Volley narrow = new Volley(10);                          // 技能 narrow
    final Volley wide = new Volley(60).with(Volley.ARROWS, 7);     // 技能 wide，箭数初始 7
}
```

- 给值的三种方式：**构造参数**（写死的常量，比如扇面角度）、**`.with(参数, 值)`**（参数的初始值，玩家还能在面板上改，面板上叫 `wide.arrows`）、**重写声明方法**（`@Effect` 没写的项按方法取，比如构造时传进冷却、`cooldown()` 返回它，每份不一样）。
- 语言键先找 `effect.<脚本>.<字段>`（比如 `effect.Archer.wide`），没写用技能类的 `effect.Volley`（再往基类找），`.desc` 等一样。参数键还是 `param.Volley.arrows`。
- 内部类写法照旧能用，是简写：脚本里标 `@Effect` 的内部类，技能 ID 是类名，引擎替你建一份。和字段技能重名会报错。
- 技能里也能放组件、写 `@Update` 和钩子；别的脚本用 `Parts.part(npc, Volley.class)` 找到它直接改。

**组件 ID**（`Parts`）就是原来的技能标签：标签就是不带行为的组件。技能（`@Effect(tags)`）、脚本（`@Script(tags)`）、组件类（`@Part`）共用一套，上级关系一样（近战算攻击）：

| 写法 | 作用 |
|---|---|
| `Parts.has(实体, Parts.RANGED)` | 实体有没有这个组件 ID（或它的下级），读挂着的脚本和它们的组件 |
| `Parts.of(实体)` | 实体全部组件 ID（`PartSet`） |
| `Parts.part(实体, Magazine.class)` | 实体身上第一个这种组件（子类也算），拿到以后直接调它的方法 |
| `Parts.parts(实体, Magazine.class)` | 全部这种组件 |
| `Parts.register(id, 语言键, 上级...)` | 手动登记组件 ID（`@Part` 第一次加载时自动登记） |
| `Parts.has(物品堆, id)` / `Parts.of(物品堆)` | 物品有没有这个组件 ID（两端都能用，物品脚本里声明的） |
| `Parts.part(物品堆, Magazine.class)` / `Parts.script(物品堆)` | 物品脚本里的组件、物品脚本对象（只在服务端） |

继承还是组合：**「是一种」用继承**（步枪是一种枪，共用整套技能），**「有一个」用组件**（枪有弹匣、有瞄具，别的武器也能有）。两者可以一起用：基类里放组件，子类就都有。

### 覆写组件里的方法

组件里的方法想换个做法，**在用它的地方写一个子类重写那个方法**，注解不用再写（注解跟着方法签名走）。三种写法，效果一样：

```java
// 组件：空仓时调 onEmpty，默认什么都不做
public class Magazine extends ScriptPart {
    @Update(interval = 5) public void tick(GdynNpc npc) { if (left == 0) onEmpty(npc); }
    protected void onEmpty(GdynNpc npc) {}
}

// 写法一：就地写匿名子类，只这一个脚本用
public class Musketeer extends NpcScript {
    final Magazine mag = new Magazine(60) {
        @Override protected void onEmpty(GdynNpc npc) { Gdyn.say(npc, Component.literal("没子弹了！")); }
    };
}

// 写法二：单独写一个子类文件，好几个脚本都用
public class LoudMagazine extends Magazine {
    public LoudMagazine() { super(60); }
    @Override protected void onEmpty(GdynNpc npc) { ... }
    @Update(interval = 20) public void echo(GdynNpc npc) { ... }   // 子类还能加新的回调
}
public class Grenadier extends NpcScript {
    final Magazine mag = new LoudMagazine();   // 字段写成 Magazine 也行，按实际对象读
}

// 写法三：组件留一个函数字段，用的地方传进去（不想写子类时）
public class Magazine2 extends ScriptPart {
    private final java.util.function.Consumer<GdynNpc> onEmpty;
    public Magazine2(java.util.function.Consumer<GdynNpc> onEmpty) { this.onEmpty = onEmpty; }
}
final Magazine2 mag = new Magazine2(npc -> Gdyn.say(npc, Component.literal("没子弹了！")));
```

- 写组件的人决定哪里能改：想让人改的做成 `protected` 方法（或函数字段），不想让人改的写 `private` / `final`。
- 改的是**行为**用上面的写法；改的是**数值**用 `Param` 和 `.with(参数, 值)`，玩家还能在面板上调。
- 组件里的 `@Action`、`@Replace` 被外层盖住也算覆写：脚本自己（或外层组件）写同名的 `@Action("reload")`，组件里的就不生效。

### 共享和冲突

- **共享一个组件**：同一个对象放进两个字段，就是同一份（只挂一次、回调只调一次，参数和名字跟第一次出现的字段）。想让两个组件共用一个弹匣，就在脚本里建一个，分别传给它们：

  ```java
  public class Gunner extends NpcScript {
      final Magazine mag = new Magazine(60);
      final Rifle rifle = new Rifle(mag);     // Rifle 里 final Magazine mag; 构造时赋值
      final Pistol pistol = new Pistol(mag);  // 和 rifle 用的是同一个弹匣
  }
  ```

  `new` 两个就是两份，各是各的。这就是组合里的「菱形」怎么处理：共享还是各一份，由放进去的是不是同一个对象决定。同一个脚本类每次建出来的对象要一致（这次共享、下次不共享会报错）。
- **同一个点上好几个钩子**：`@Before` / `@After` / `@Around` 都执行，先按优先级，同优先级外层在前（脚本自己 → 组件按字段顺序，基类的字段在前 → 组件里的组件）。
- **两个 `@Replace` 抢同一点**：只有一个生效。一个是另一个的外层时外层生效；两个并列的组件（或同一个类里两个方法）优先级又一样，说不清谁生效，加载时报错，给其中一个写更高的 `priority`，或者在脚本自己身上写一个盖住它们。
- **两个组件有同名的 `@Action`**：同理，并列的报错；在脚本自己身上写同名的动作选一个。
- **继承没有菱形**：Java 只能单继承，基类链是一条线；同一个方法签名取最派生的那处。

**NPC 本身只能组合**：实体类（`GdynNpc`、原版生物、玩家）是定死的，不能继承出新的实体类型。给 NPC 加行为就是挂脚本，脚本里放组件。

### 每种脚本都能继承、组合

| 脚本 | 继承 | 组件 |
|---|---|---|
| 挂在东西上的（NPC、玩家、生物、建筑、规则、维度、区块） | 抽象基类放在别的文件里，子类继承 | `ScriptPart` 字段：技能、参数、`@Update`、钩子、`onAttach` / `onDetach` |
| 物品、方块（`ItemScript` / `BlockScript`） | 同上，`@Override` 的回调和 `@Before` 等钩子沿继承链读 | `ScriptPart` 字段：`@Action`、组件 ID（`Parts.has(物品堆, id)`）、`Param` 静态句柄（多半用 `.onItem()`） |
| 客户端脚本（`ClientScript`） | 同上，回调照 Java 重写，参数沿继承链读 | `ClientPart` 字段：同一套回调（`init` `tick` `renderWorld` `renderHud` `renderStage` `close`）和参数，在脚本自己的之后调 |

客户端组件的参数在设置页显示成 `组件名.id`，本机按组件名分开存：

```java
public class Crosshair extends ClientPart {
    static final Param.Dbl SIZE = Param.decimal("size", 4).range(1, 16);
    @Override public void renderHud(GuiGraphics g, float pt) { ... SIZE.getDouble(this) ... }
}

public class GunHud extends ClientScript {
    final Crosshair cross = new Crosshair();   // 设置页里是 cross.size
}
```

### 手持物品的动作 `@Action`

物品脚本（或它的组件）里写 `@Action("动作名")` 方法，客户端脚本把一个键绑到动作名，玩家按键时手里的物品有这个动作才发给服务端。同一个键对不同物品做不同的事：

```java
// 组件：任何物品脚本放一个就能换弹
public class Reloadable extends ScriptPart {
    static final Param.Int AMMO = Param.integer("ammo", 30).range(0, 30).onItem();   // 每把枪自己的余弹

    @Action("reload")
    public void reload(ServerPlayer player, ItemStack stack) {
        AMMO.set(stack, 30);
    }
}

public class Rifle extends ItemScript {
    @Override public String id() { return "mypack:rifle"; }
    final Reloadable mag = new Reloadable();
}

// 客户端脚本：键默认 G（避开 E、R），玩家可以在按键设置里改
ClientKeys.define("mypack:reload", GLFW.GLFW_KEY_G).heldItemAction("reload");
```

- 主手有这个动作用主手，否则副手，都没有就不发。方法收 `(ServerPlayer, ItemStack)`。
- 「右键开镜」这种按住的事用原版的使用物品（`useDuration`、`onUse`），不用动作。
- 要别的手感（按住、松开、带数据），自己写 `onPress` 加客户端发往服务端的事件：

| 写法 | 作用 |
|---|---|
| `ClientEvents.toServer(ScriptEvents.of("mypack:dash").num("power", 2))` | 客户端脚本发给服务端 |
| `ScriptEvents.client("mypack:dash").on(e -> ...)` | 服务端脚本接（`e.player()`、`e.data()`；订阅随脚本热重载撤掉，要跟着挂载走写 `own(...)`） |

客户端发来的东西不可信：自己查距离、冷却、权限。每个玩家每刻最多 32 包，超出的丢掉。

## 匿名挂载定义 `ScriptDef`

在现有脚本或普通辅助类中声明 `public static final ScriptDef`，一个文件可放多份定义。加载时也会扫描嵌套类。每份定义使用独立的命名空间 ID，不能与其他定义或脚本文件 ID 重复。存档按这个 ID 找回挂载，改字段名或移动文件时请保留 ID。用 `/lordera scripts list` 检查加载结果。

```java
public static final Param.Int CHARGES = Param.integer("charges", 3).range(0, 20);
public static final ScriptDef SHIELD = ScriptDef.npc("demo:god_shield")
        .multi().tags("demo:shield").param(CHARGES)
        .hook("hurt", (script, self, args) -> {
            int left = CHARGES.getInt(script);
            if (left > 0) {
                CHARGES.set(script, left - 1);
                args.cancel(false);
            }
        });
```

上例已放在 `demo/ShieldDefinitions.java`，不要再复制相同 ID。对 NPC 调用 `demo.ShieldDefinitions.giveTwo(npc)` 或在挂载编辑器添加两次。每份默认挡三击，第一次受伤后两份应分别剩 2 和 3 次。重载或读档后次数保留。先耗尽第一份，下一次伤害才交给第二份。格挡取消后，链内层和原版受伤逻辑都不会执行。

- `npc`、`living`、`mob`、`player`、`rule` 沿用同层脚本的挂载范围和默认启用规则。用 `.defaultOn()`、`.multi()`、`.hidden()`、`.tags(...)`、`.cancels(...)` 配置。隐藏定义不列入挂载编辑器，已有挂载仍保留。
- 自带参数用 `.param(handle)` 声明，每个句柄只属于一份定义。读写传入回调首参 `script`，例如 `CHARGES.getInt(script)`。每份挂载的槽位和存档独立，外层脚本不会重复收集这个句柄。实体面板可调参，外置规则的参数进入服务端外置脚本设置。默认语言键为 `script.demo:god_shield` 和 `param.demo:god_shield.charges`。
- 外引参数用 `.uses(column1, column2)` 声明现有的 `Column` 句柄。可通过 `Mounts.columns(id)` 查看依赖。回调中用 `if (self instanceof GdynNpc npc)` 取得 NPC，再用 `column.get(npc)`、`column.set(npc, value)` 读写共享列。持久化取决于该列的 `ColumnSpec`。
- `.hook(name, fn)` 等价于 `.before(name, 0, fn)`。四类钩子都可把优先级放在名称和回调之间。优先级高的在外层，名称须对应当前层可用且无歧义的回调。每份挂载直接参与原有回调链。
- `.after(name, (script, self, args) -> ...)` 保留返回值，四参版本 `(script, self, args, result) -> ...` 返回修改后的结果。`.around(name, (script, self, next) -> next.call())` 可通过 `next.args()` 访问参数。`.replace(name, (script, self, args) -> ...)` 直接返回结果，替换 void 方法时返回 null。
- `.onAttach`、`.onDetach`、`.update(间隔刻数, fn)` 接收 `(script, self)`。规则的这些回调没有单个实体，self 为 null。定时更新使用已有调度器。`.onDeal` 和 `.onDamaged` 接收 `(script, self, hit)`，self 分别为攻击者和受伤者，规则层监听全局伤害。
- 动态挂载时用 `Mounts.enable(entity, SHIELD, source)` 获取成功标记，或用 `Mounts.add(entity, SHIELD, source)` 获取精确的挂载记录，仲裁拒绝时返回 null。多开定义每次新增一份。用 `Mounts.disable(entity, rec, source)` 暂停，用 `Mounts.enable(entity, rec, source)` 恢复原参数，用 `Mounts.remove(entity, rec, source)` 删除。`find`、`disable`、`remove` 按定义操作时取第一份。

## 常驻挂载的启停 `Mounts`

脚本里启停 NPC 的某一份挂载，只增删这一份的脚本对象、技能和回调绑定，不重建这个 NPC 的脚本宿主、不重新编译，别的脚本、冷却、进行中的任务都不动。启用只调这一份的 `onAttach`，关闭只调它的 `onDetach`；多开的几份互不影响。
最后一个参数是谁挂的（施法者、建筑，可以 null），仲裁的钩子能读到。

```java
Mounts.disable(npc, Mounts.find(npc, "local:combat/Rage"), null);         // 关掉一份（挂载记录留着）
for (var rec : Mounts.withTag(npc, "debuff")) Mounts.remove(npc, rec, caster);   // 净化：摘掉全部 debuff
```

### 脚本类型标签和抵消

```java
@Script(tags = {"debuff", "fire"})                  // 燃烧
public class Burning extends NpcScript { ... }

@Script(tags = {"debuff", "ice"}, cancels = "fire") // 冰冻：挂到燃烧的 NPC 上，两个一起没了（灭火）
public class Frozen extends NpcScript { ... }
```

- `tags`：随便起的类型标签（`debuff`、`buff`、`control`……），`Mounts.withTag`、`Mounts.tags(脚本ID)` 和仲裁的钩子按它查。
- `cancels`：抵消。动态挂这个脚本时，身上已经挂着、带这些标签的脚本被摘掉，这次挂载也不生效（`fail.gdynworld.cancelled_out`）。
  反过来，已经挂着的脚本声明抵消新来的标签也一样。同一个脚本再挂（刷新时长）不算。

### 挂载仲裁：修改点 `tree:lordera:script/mount`

动态挂、摘脚本（`Mounts` 的方法）和原版施加脚本效果都会经过挂载仲裁，参数是 `MountEdit`：

```java
// NPC 脚本「霸体」：免疫控制类
@Before("tree:lordera:script/mount")
public void unstoppable(GdynNpc npc, Args args) {
    MountEdit e = args.get(0);
    if (e.enabling() && e.has("control")) e.reject("fail.mymod.unstoppable");
}
// 规则脚本：Boss 身上的 debuff 时间减半
@Before("tree:lordera:script/mount")
public void bossResist(Object owner, Args args) {
    MountEdit e = args.get(0);
    if (e.enabling() && e.has("debuff") && e.ticks() > 0 && isBoss(e.target())) e.ticks(e.ticks() / 2);
}
```

- `MountEdit`：`op()`（`ENABLE` / `DISABLE`）、`target()`、`script()`、`tags()` / `has(标签)`、`source()`（谁挂的）、`ticks()` / `ticks(新时长)`、`reject(语言键)`。
- 顺序：规则 → 维度 → 这个 NPC 自己的脚本，优先级高的在外层；最里面是内置的抵消规则，`@Around` 不调 `orig` 就连抵消都跳过。
- OP 在编辑器里改挂载、效果到期或被清掉不经过仲裁。

### 限时挂载就是原版药水效果，效果脚本 `EffectScript`

`EffectScript.of(level, id, ticks[, amplifier])` 构造原版效果实例，`target.addEffect(instance, caster)` 负责施加。原版通过免疫检查后，挂载仲裁可以拒绝、抵消或修改时长。药水瓶、喷溅药水、滞留云、药箭和命令走同一个入口。效果生效时挂上脚本，移除时摘掉由效果产生的挂载。

```java
var bleed = EffectScript.of(target.level(), "local:combat/Bleed", 100, 0);
if (bleed != null) target.addEffect(bleed, caster);
```

`holder(server, id)` 和 `holder(level, id)` 返回原版 `Holder<MobEffect>`，首次请求时分配槽位。客户端、找不到效果脚本或池子满时，`of` 返回 `null`。`EffectScript.get(entity, id)` 查询当前等级和剩余时间。只给 NPC 使用的效果可写成 `EffectScript<GdynNpc>`。
效果栏、背包有图标和剩余时间，`/effect clear`、牛奶、死亡、别的模组的驱散都能清掉，原版所有移除方式都算。
挂载实例里的截止刻（`Mounts.until`）只是记录。已经有了再施加照原版规则：等级更高或者同级更久才换。

```java
@Script(tags = "debuff")                       // 减益：药水提示红色、算坏效果
public class Bleed extends EffectScript<LivingEntity> {
    @Override public int color() { return 0xAA0000; }
    @Override public String icon() { return "local:icons/bleed"; }   // 外置贴图 gdynworld/packs/<包>/assets/icons/bleed.png；也可以写物品 ID

    @Override public void onStart(LivingEntity e, MobEffectInstance effect) { ... }         // 第一次加上（onAttach 之后）
    @Override public void onRefresh(LivingEntity e, MobEffectInstance effect) { ... }       // 再施加、原版换成了新的
    @Override public void onEnd(LivingEntity e, MobEffectInstance effect, boolean expired) { ... }   // 到期（true）或被清掉（onDetach 之前）

    @Update(interval = 20)
    public void bleed(LivingEntity e) {
        var fx = EffectScript.get(e, "local:combat/Bleed");      // 等级、剩余时间
        e.hurt(e.damageSources().magic(), 1 + (fx != null ? fx.getAmplifier() : 0));
    }
}
```

- 进哪个池子看 `@Script(tags)`：`debuff` 和它的下级（`control`）是减益，`buff` 是增益，其余中性。原版效果的好坏注册时就定了，已经占了位的改标签不换池子。
- 名字是脚本语言表里的 `script.类名`。图标：物品 ID、内置贴图（`minecraft:textures/mob_effect/poison.png`）、外置贴图（`local:路径`，放在 `gdynworld/packs/<包>/assets/` 下，进服自动下载），什么都不写画一个颜色块。颜色、图标、名字改了重载脚本就生效。
- 命令：`/lordera effect give <实体> <脚本ID> [秒] [等级]`、`clear <实体> [脚本ID]`；`/lordera slots` 看所有空位池用了多少。原版 `/effect` 也能用，要写空位名。
- **空位。** 原版效果只能在启动时注册，所以启动时先注册一批通用效果（增益、减益、中性各 64 个，`gdynworld:effect_debuff_3` 这样），脚本第一次用时占一个，跟着存档记住哪个脚本占了哪个位。已用加上预留的空位（服务端设置「空位池 → 预留空位」，默认 16）超过现有数量时，下次启动按这个数注册；用完了这次加不上，聊天栏红字提示 OP。数量存在 `config/gdynworld-slots.json`，只会变多，想缩小直接改文件。客户端连上空位更多的服务器会断开，同时记下服务器的数量，重启客户端就能进。

## 九类独立内容脚本

每个文件写一个与文件同名、有无参构造的顶层类，继承下表中的基类，重写 `public String id()` 返回带命名空间的逻辑 ID。配置写在对应的 `public void configure(句柄类型 def)` 里。引擎在收集阶段创建实例并传入句柄，脚本不需要挂到世界规则上。`/lordera scripts list` 会列出这些内容，挂载编辑器不会列出它们。

| 基类 | configure 参数 | 反查和实例方法 |
|---|---|---|
| `FluidScript` | `ScriptFluid` | 静态 `fluidOf(id)`、`blockOf(id)`、`bucketOf(id)`。实例 `fluid()`、`bucket()`、`is(state)`，判断时包括流动形态。 |
| `ArmorMaterialScript` | `ScriptArmor` | `holderOf(id)`、`materialOf(id)` 返回材质引用和材质。 |
| `AttributeScript` | `ScriptAttribute` | `defaultValue()` 默认 0，可重写。用 `attributeOf(id)`、`holderOf(id)` 查询，用 `value(entity)` 读取、`base(entity, n)` 设置基础值。 |
| `PotionScript` | `ScriptPotion` | `potionOf(id)`、`holderOf(id)` 查询，`stack()` 生成一瓶普通药水。 |
| `EnchantScript` | `ScriptEnchant` | `keyOf(id)` 返回附魔注册键。可重写 `onDeal(int, LivingEntity, Hit)`、`onDamaged(int, LivingEntity, Hit)`、`onMine(int, Player, BlockPos, BlockState)`。 |
| `DamageTypeScript` | `ScriptDamage` | `keyOf(id)` 返回伤害类型注册键。 |
| `TabScript` | `ScriptTabs` | `tabOf(id)` 查询创造栏。 |
| `SoundScript` | `ScriptSounds` | 必须重写 `public String source()` 返回外置音频路径，例如 `"local:sounds/roar"`。用 `soundOf(id)` 查询声音事件。 |
| `StatScript` | `ScriptStats` | `statOf(id)` 查询自定义统计项，`award(player, amount)` 为服务端玩家累加正数。 |

例如，保存为 `SpringWater.java`。这个流体只处理实体进入流体的回调，不开启定时更新。

```java
import com.gaodynasty.gdynworld.api.script.FluidScript;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;

public final class SpringWater extends FluidScript {
    @Override public String id() { return "example:spring_water"; }
    @Override public void configure(ScriptFluid def) {
        def.color(0xFF58DAD1).light(5);
    }
    @Override public void onInside(Level level, BlockPos pos, FluidState state, Entity entity) {
        if (entity.isOnFire()) entity.clearFire();
    }
}
```

- 定时更新需要同时重写 `public int tickInterval()` 返回正数和 `public void onTick(ServerLevel level, BlockPos pos, FluidState state)`。`ScriptFluid.tickRate(...)` 控制流动速度。只重写间隔不会注册空回调。重写的回调优先于 configure 里设置的同名回调。
- 静态字段和独立类可以并用。同一类内容的相同 ID 只保留先收集的一份，跨类别的同名 ID 独立。不要依赖文件加载顺序覆盖定义。
- 反查先找已绑定的逻辑 ID，再按原版或其他模组的实际注册名查找，未命中返回 null。附魔和伤害类型的原版键需要当前服务器的动态注册表。新内容在绑定完成后才能可靠反查，建议在运行时回调中查询。
- 自定义内容用 `@Override` 实现自身行为。对已有对象的切面沿用已经开放的 `@Before`、`@After`、`@Around`、`@Replace` 切点。上述九类提供内容定义和反查，未增加新的原版事件切点。

## 脚本维度 `ScriptDimension` 和临时世界 `Arenas`

维度类型（高度、天空、光照这些）只能在启动时注册，所以和效果、附魔一样走空位池：启动时先注册 `gdynworld:dimension_slot_N`（默认 8 个，参数暂时都和主世界一样），世界本身在运行中建。

**常驻维度**。脚本类里放静态句柄，重载脚本时按 ID 占一个类型空位、把世界建起来，之后原版照常推进和存档（`世界/dimensions/<ns>/<路径>/`）：

```java
public static final ScriptDimension MIRROR = ScriptDimension.define("mypack:mirror").terrainLike(Level.OVERWORLD); // 地形借主世界的生成器
// 别处：MIRROR.level() 取世界；Dimensions.teleport(实体, MIRROR.key(), 位置) 送过去（走原版换维度）
```

删掉句柄后，已经加载的世界这次开服还在，下次启动不再建。还没做：按句柄改维度类型参数、自己的生成器、客户端天空和雾（现在可以用客户端脚本的 `ClientEnv` 按维度改）。

**临时世界（竞技场、副本）**。运行中开一个独立的平地或虚空维度，用完关掉，连同存档文件夹一起删掉。所有临时世界共用一个类型空位，开多少个都只占一个。

```java
ServerLevel arena = Arenas.open(Arenas.spec()
        .floor(Blocks.BEDROCK, 1).floor(Blocks.SMOOTH_STONE, 64)    // 从 y = -64 往上叠，不写就是虚空；这样地面在 y = 1
        .biome("minecraft:plains")                                   // 默认 the_void
        .template("mypack:arena_ring", new BlockPos(-16, 1, -16))   // 可选：放一个原版结构模板（内置蓝图也行）
        .closeWhenEmpty(600)                                         // 没玩家 30 秒自动关；不写就不自动关
        .onClose(level -> { /* 关之前：发奖励、记成绩 */ }));
Arenas.enter(player, arena, new Vec3(-6.5, 1, 0.5));   // 记下来处再送进去；NPC、原版生物一样
Arenas.close(arena);                                    // 下一个服务器刻末尾关
```

- 关掉时：用 `enter` 进来的实体回到进来前的位置（从一个竞技场进另一个，回最初的地方），其余玩家回主世界出生点，其余实体随世界删掉。
- 世界 ID 是 `gdynworld:arena/<随机编号>`，`Arenas.isArena(level)`、`Arenas.all()` 可查。
- 不存档：关服时全部关掉，开服时清掉崩溃留下的文件夹。在竞技场里下线的玩家，下次上线由原版放回主世界的同一坐标。
- 类型空位要提前注册好：池子满了第一次开会失败并红字提示 OP，重启后才有。
- 另一种更轻的做法是在一个常驻维度里按坐标分块（每场比赛一块远处的地），不用建世界，但要自己清场地。

示例 `demo/ArenaDemo.java`（挂到玩家）：技能「决斗」指着一个单位放，开竞技场把你们俩送进去，在里面再放一次就关掉。

**按世界记东西**：脚本里要给每个世界（维度）记一份数据时，表用 `PerLevel.map()` 建：`final Map<ServerLevel, State> table = PerLevel.map();`。用 `HashMap` 或 `WeakHashMap` 的话，临时世界关掉以后内存放不掉。

## 原版流体空位 `ScriptFluid`

在脚本里声明带命名空间的静态句柄。每个流体占用一组固定注册项，包含类型、源流体、流动流体、流体方块和桶。默认 16 组，空位分配随存档保存。扩容后需要重启，联机两端使用相同的空位数量。

```java
static final ScriptFluid OIL = ScriptFluid.define("lordera:oil")
        .color(0xFF1A1614).viscosity(4000)
        .tickRate(15).flowDistance(4).infinite(false)
        .flammable(true);
```

- `color` 接受 ARGB，RGB 会补为不透明。默认复用原版动态水纹，`textures(still, flowing)` 可传贴图 ID 或 `local:blocks/example`。外置 PNG 和可选的 `.png.mcmeta` 放到 `gdynworld/packs/<包>/assets/` 对应路径，脚本中省略扩展名。贴图下载并进入图集前显示原版水纹。
- `fogColor` 默认跟随色调的 RGB，`light` 范围是 0–15。可设置黏度、密度和温度，黏度独立于 `tickRate`。平地流动距离为 1–8 格，下落和寻坡遵循原版流动规则。
- `onInside((level, pos, state, entity) -> ...)` 在服务端处理接触。`onTick(interval, ...)` 复用原版定时方块刻，只给声明了回调的流体安排周期任务。`flammable(true)` 允许火焰在液面上存留，脚本决定何时放置火焰。
- 分配后可用 `source()`、`flowing()`、`block()`、`bucket()`、`bucketStack()` 和 `is(state)`。静态反查为 `fluidOf(id)`、`bucketOf(id)`、`blockOf(id)`、`idOf(fluid)`。未绑定时对象反查返回 `null`，`bucketStack()` 返回空堆叠。
- 示例见 `demo/slots/OilFluidDemo.java`。输入 `/lordera give @s lordera:oil` 取得石油桶，`/lordera give list fluid_bucket` 查看已绑定流体。创造栏的「脚本物品和方块」也会显示流体桶。名称键为 `fluid.lordera.oil` 和 `item.lordera.oil_bucket`。流动规则热改后由下一次已排定的流体刻采用新值。

## 着色器里引用公共文件

公共代码写成包的 `shaders/` 下的 `.glsl`，三种写法各管一处：

| 写法 | 找哪里 |
|---|---|
| `#include "common/noise.glsl"` | 自己的包，相对当前文件，可以写 `../`。`#moj_import "…"` 一样 |
| `#include <mylib>:common/noise.glsl` | 依赖的包，从它的 `shaders/` 算起。要写进 `depends` 或 `optionalDepends`；它写了 `exports` 时还得导出这个文件 |
| `#moj_import <gdynworld:effect_depth.glsl>` | 原版和模组资源包里的公共文件，在客户端找 |

- 前两种在服务端展开好再发给客户端，客户端不用装那个包。公共文件改了，用到它的着色器自动重新编译。
- 每个文件在一份着色器里只展开一次，不用自己写防重复。`#include` 要单独占一行；写在 `#if` 里的也照样展开，展开的内容受那个 `#if` 管，所以同一个文件别在两个分支里各引用一次。
- 公共文件里不用写 `#version`，写了也以主文件的为准。
- 引用出错（没有这个文件、没声明依赖、互相引用成环）和编译报错都会告诉 OP，带包名、文件和行号，比如 `mylib:common/noise.glsl:12`。出错时继续用上一版。
- 展开后最多 64 个文件、65,536 个字符。

`.json` 里的 `"blend"` 决定怎么混合，只对 `Shaders`、`ClientShaders`、`draw.shaderMesh` 画的有用：不写是普通半透明，`{"srcrgb": "1", "dstrgb": "1-srcalpha"}` 是预乘（透明度给 0 就是纯加色，发光用这个）。

## 批量导入 `ScriptImport`

服务端主线程调用 `ScriptImport.apply(server, entries)`。每项传白名单目录、相对路径和字节数组，`null` 表示删除。先校验整批，单个文件用同目录原子替换。试编失败会还原文件，再重载旧版。返回 `result.ok()` 和 `result.errors()`。调用方负责授权，核心提供的远程导入包要求 OP 二级权限。

| 根目录 | 相对位置 | 后缀 |
| --- | --- | --- |
| `SCRIPTS` | `gdynworld/packs/<包>/server_scripts` | `.java` |
| `CLIENT_SCRIPTS` | `gdynworld/packs/<包>/client_scripts` | `.java` |
| `SHADERS` | `gdynworld/packs/<包>/shaders` | `.fsh`、`.vsh`、`.glsl`、`.json` |
| `ASSETS` | `gdynworld/packs/<包>/assets` | `.png`、`.mcmeta`、`.json`、`.obj`、`.mtl`、`.glb`、`.ogg` |
| `LANG` | `gdynworld/packs/<包>/lang` | `.json`，键值都是字符串 |

```java
var result = ScriptImport.apply(server, List.of(
        new ScriptImport.Entry(ScriptImport.Root.SCRIPTS, "demo/Gather.java",
                source.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
```

文本文件最多 512 KiB，着色器受同步协议的 65,536 字符限制，经 `ScriptImport` 一次写入的单个素材最多 960 KiB（更大的声音放进包目录或用声音编辑器导入）。服务端调用每批最多 128 个文件、16 MiB，远程包每批最多 64 个文件、960 KiB 内容。路径须在白名单内，目录跳转和符号链接会被拒绝。
导入着色器和素材会触发在线同步。公共的 GLSL 用 `#include` 引用，见「着色器里引用公共文件」。
多人联机的 Java 客户端脚本仅在客户端启动参数配置了 `-Dlordera.trustedClientScriptServer=服务器地址`，且地址与多人列表一致时运行。远程脚本留在本次连接内存中，断开后卸载。单人游戏使用本机目录。

## 临时修饰 `Modifiers`

基础值（存档的阵营、主人、权限）不动，每条修饰按 NPC、种类、来源独立登记。同来源再施加只更新值和截止刻，较早的到期不会提前撤掉续期过的记录。临时阵营几条同时有效时最后施加的生效，全部撤掉回到基础阵营；不听令有一条有效就不听令。临时值不存档。

```java
Modifiers.faction(enemy, "mymod:charm", caster.faction(), 200);   // 魅惑 10 秒：临时归到施法者的阵营（敌友、阵营标记都按它）
Modifiers.faction(enemy, "mymod:charm", caster.faction(), 200);   // 再中一次：只把同一条记录续到 10 秒后
Modifiers.faction(npc, "mymod:rogue", null, 100);                 // 临时无阵营
Modifiers.disobey(enemy, "mymod:confuse", 60);                      // 混乱 3 秒：玩家下不了命令，队列留着
Modifiers.remove(enemy, "mymod:charm");                              // 提前解除这个来源的（别的来源、基础阵营不动）
```

## 生产：在自己的建筑工位里做

生产就是写了 `ticks` 的转换（见「转换：需求和供给合在一起」）。建筑挂一个 `ProductionSkill` 被动效果，它按评分在这些转换里挑一个做：
只有正在做的那条对外要原料（调度派人送），齐了、职位有人在岗、工位方块在时计时；做完扣原料、产物进库存（进了库存就是供给）。
**不读原版工作台、熔炉和配方表**（会被别的模组改），一切按转换声明结算；蓝图里的工作台、铁砧只当工位和外观。

```java
@Override
public void processes(BuildingInstance b, Processes out) {
    out.add("forge:sword")
       .in(Res.item(Items.IRON_INGOT), 2).in(Res.item(Items.STICK), 1)
       .out(Res.item(Items.IRON_SWORD), 1)
       .ticks(200).role("forge:smith").station(Blocks.ANVIL).work("lordera:produce");
}

@Effect(interval = 20)                       // 每 20 刻推进一次
public static class Forge extends ProductionSkill {}
```

- 默认评分：产物库存没到 `cap`（默认 64）就想做，越少越想，原料已经齐的再加一点。`.score(b -> ...)` 自己写。
- `runs(0)` 的不做（只登记到转换图）。
- 推荐的修改点 `lordera:production`：建筑上挂的脚本写 `@Around("tree:lordera:production") Object x(BuildingInstance b, Orig<Object> orig)`，拿到原来的 `Production`，返回 `withCandidate` / `withOverride` 改过的。

## 谁在打谁 `Targets`、寻敌策略 `Targeting`、反应 `Reactions`

**目标索引**（两层，分开查）：

```java
List<Group> fights = Targets.groups(enemy);     // 以它为目标的分组（已登记的，不管有没有人开始追）
List<GdynNpc> hunters = Targets.attackers(npc); // 正在实际锁定它的 NPC（真的在追、在瞄的）
Entity mine = Targets.lockedBy(npc);            // 这个 NPC 现在锁定的
Targets.register(group, target);                // 自己的分组登记目标（分组结束自动撤掉）
Targets.lock(npc, target);                      // 自己写的行为报「现在锁定谁」，停下时报 null
```

普通攻击任务建好就登记目标；攻击、攻击移动、空闲索敌每刻报实际锁定（没变不动）。目标死了、离开世界，任务结束、有人退出、换目标都会清掉。

**被盯上的通知**（不轮询）：任何生物（NPC、原版和模组的 Mob）换了锁定目标时调一次。两个来源：原版 `setTarget`，和 NPC 的实际锁定（攻击任务、`Targets.lock`，不一定调 `setTarget`）；同一次变化只发一次。

```java
own(Targeting.TARGET_CHANGED.on(c -> {           // 规则脚本 onAttach 里订阅，挂载摘掉时撤
    if (c.to() instanceof ServerPlayer) Hud.mark(c.mob(), 40);   // 谁盯上了玩家：在它头上点名两秒
}));
```

**吸血 `Lifesteal`**：吸血都调 `Lifesteal.of(攻击者, 受害者, 回多少)`（返回实际回了多少），回血走原版 `heal`。装备、Buff、Boss 机制在修改点
`lordera:combat/lifesteal` 统一改：规则脚本 `@Around("tree:lordera:combat/lifesteal")` 拿到 `Lifesteal.Heal`，改 `multiplier`（翻倍、减疗）、
`cancelled`（禁疗）、`overflowToAbsorption`（回满后多出来的转金心，上限 `absorptionCap`）。
带来源标签：`Lifesteal.of(攻击者, 受害者, 量, PartSet.of(Parts.MELEE))`，改写方用 `h.tags.has(...)` 区分「近战吸血翻倍、法术不变」。
查询只读这个目标自己的桶。内置的 A 点地就是用 `Targets.groups` 找落点附近现成的战斗加入。区块战斗也按寻敌策略的 `candidate` 判断打不打；被打还手（`lordera:retaliate`）按策略的 `retaliate`。

**谁算敌人（`Sides`）。** NPC、玩家、原版和模组生物统一一个入口：`Sides.key(实体)` 是它属于哪一方，`Sides.relation(a, b)` 是两方的关系。NPC 按归属，玩家按加入的阵营（没加入就是自己一方），原版和模组生物用脚本设的（`Sides.set(e, "f:red")`），被驯服的跟主人，其余无主。默认：

- NPC **只主动打敌对阵营**（NPC 和玩家都算）。原版生物（包括怪物）、无主的、中立阵营一视同仁不主动打，同阵营、盟友不打。
- 被打了还手（策略的 `retaliate`：不是自己人、不是盟友就还手，原版怪物打过来也还手）。
- 手动下令攻击、技能手动选目标不受这条限制。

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
`keep`（默认活着且在两倍范围内）、`recheck`（见下）都能单独重写。优先级高的策略生效。
`score` 是默认（按距离）时由近到远一圈圈区块找，近处凑够候选就停，射程很大（神明 96 格、几百格）也只看附近有人的区块；重写了 `score` 就全范围找完再排。

**看到敌人时做什么**（通知式，不轮询）：

```java
Targeting.onSighted("mymod:guard", 6, (npc, enemy) -> Tasks.attack(enemy));   // 闲着、比手上的事急时才问
Targeting.removeSighted("mymod:guard");
```

闲着的 NPC 登记在射程覆盖的区块上，这些时候才找一次：有活体进来（进世界、跨区块）或在这里换了阵营、它自己闲下来或换了区块、
阵营关系改了、策略换了；上次范围里有候选只是看不见（被墙挡着）时一秒后再看。附近没人的闲着的 NPC 不花时间。
候选条件会自己变的策略（烟散了、天黑了）有两种办法：变的时候叫一下 `Targeting.wakeAround(level, 位置, 半径)` / `Targeting.wake(npc)`，
或者重写 `recheck(npc)` 返回一个定时间隔（刻）。

空闲主动寻敌就是内置规则脚本 `core:BasicCombat` 登记的 `onSighted`。关掉它 NPC 就不会自己去找敌人；被打还手、手动攻击、攻击移动照常。

**反应**：被打时、闲着时（每秒问一次，只适合真要定时做的事）问一下，可以回一个任务（优先级和 `Autonomy` 一把尺子，听令的不问）：

```java
Reactions.onHurt("mymod:flee", 14, (npc, attacker) -> npc.getHealth() < 4 ? Tasks.walkTo(home) : null);
Reactions.onIdle("mymod:patrol", 3, npc -> nextPatrolStep(npc));
Reactions.remove("mymod:flee");
```

## 组合特效 `Vfx`（数据驱动，不用懂着色器）

每个特效是一个 JSON 定义：内置在数据包 `data/<命名空间>/lordera_vfx/<名字>.json`（ID `命名空间:名字`，`/reload` 重载），外置在服务端 `gdynworld/packs/<包>/vfx/<名字>.json`（ID `local:名字`，改了自动重载）。附近的玩家都看得见。

```java
Vfx.play("local:my_burst", Vfx.args(boss).target(enemy).radius(4).color(0xFF453A).set("power", 2));
Vfx.Handle h = Vfx.play("gdynworld:aura", Vfx.args(boss).radius(2.5).color(0x34C759));   // 有循环层的返回句柄
h.stop();
// 内置的简写：charge slam explosion lightning beam slash teleport magicCircle shield aura heat fireball shake
Vfx.slam(level, pos, 6, 0xFF453A);
```

定义是一串层，每层一种：

```json
{ "layers": [
  {"shader": "gdynworld:shockwave", "shape": "ground", "size": "radius*1.8", "seconds": 0.7, "color": "color", "params": [0.18]},
  {"shader": "gdynworld:glow", "follow": true, "loop": true, "size": "h*0.8", "y": "h*0.5", "params": {"1": 0.4}},
  {"beam": "gdynworld:energy_beam", "from": "self", "to": "target", "width": 0.35, "seconds": "seconds", "y": "h*0.6"},
  {"particle": "minecraft:flame", "count": 40, "spread": "radius*0.3", "speed": 0.12, "y": 0.5},
  {"particle": {"texture": "local:particles/spark", "color": -30652, "size": 0.3, "life": 16, "glow": true}, "count": 20, "spread": 1},
  {"sound": "local:sounds/boom", "volume": 1.5, "pitch": 0.9, "source": "hostile", "delay": 0.2},
  {"shake": true, "size": "radius*3", "seconds": 0.6, "strength": 14}
]}
```

- 数值可以写数字或表达式（`+ - * /`、括号、`min` `max`）。变量：`Args.set` 设的、`radius` `seconds`、`color`、`h` `w`（主体高宽）、`th`（目标高）、`dist`（from 到 to 的距离）。颜色还可以写 `"#RRGGBB"`。
- 锚点 `at`：`self`（默认；没有主体就是 `pos`）、`target`、`pos`、`from`、`to`；`y` 往上、`forward` 沿主体朝向往前。`follow` 跟着锚点实体走；`loop` 一直放到 `stop`（音效循环要实体锚点）；`delay` 延后几秒。
- 试：`/lordera vfx <ID>`（OP；主体是自己，落点在面前 5 格，目标是最近的生物，一直挂着的 5 秒后撤）。

### 粒子发射器 `emitter`

层里写 `emitter` 就是一个粒子发射器，和别的层一样有 `at`、`follow`、`y`、`forward`、`delay`、`seconds`、`loop`。粒子在各人的电脑上算（一般由显卡算），同一个种子，大家看到的一样。

```json
{"emitter": {
  "rate": 40, "burst": 0, "life": [0.6, 1.2], "max": 300,
  "shape": {"type": "cone", "angle": 20, "radius": 0.3}, "direction": "up",
  "speed": [2, 4], "gravity": -3, "drag": 0.4, "turbulence": 0.5, "collide": "bounce", "bounce": 0.5,
  "size": {"curve": [[0, 0.2], [0.3, 1], [1, 0]], "scale": [0.2, 0.3], "smooth": true},
  "color": {"gradient": [[0, "#FFF2C0"], [0.4, "color"], [1, "#30201000"]]},
  "spin": [-90, 90], "render": "billboard", "texture": "local:particles/smoke", "frames": [4, 4],
  "blend": "alpha", "soft": true, "light": 0.5, "trail": {"seconds": 0.2, "width": 0.5}
}, "at": "self", "follow": true, "y": "h*0.5", "seconds": 2}
```

| 项 | 意思 |
|---|---|
| `rate` `burst` | 每秒几个；一次喷出几个。至少写一个。一直喷（`loop`）时 `burst` 每秒来一次 |
| `life` `max` | 活几秒；同时最多几个（默认 300，最多 4096） |
| `shape` | `point` `sphere` `hemisphere` `cone`（`angle` 半角、`radius` 口多大）`ring` `box`（`size` 边长，一个数或 `[x, y, z]`）`line`（到层的 `to`）`surface`（跟着的实体的外表）。`shell` 只从外壳出 |
| `direction` | 往哪喷：`up`（默认）`down` `forward` `target`，或 `[x, y, z]` |
| `speed` `gravity` `drag` `turbulence` | 格/秒；往上的加速度（负数往下掉）；空气阻力；乱飘多少格 |
| `collide` | 碰到方块：`none` 穿过去、`die` 没了、`bounce` 弹（`bounce` 留几成速度）、`stop` 停住。船和车不算 |
| `size` | 半边长（格）：一个数、`[小, 大]`，或曲线，再乘 `scale` |
| `color` | 一个颜色，或渐变 `[时间, 颜色, 透明度]`，透明度也能写成 `#RRGGBBAA` 的最后两位 |
| `render` | `billboard` 面向镜头、`stretch` 沿速度拉长、`flat` 平放、`mesh` 小方块 |
| `texture` `frames` | 贴图写法同粒子库，不写是柔边圆点；一张图分几格 `[横, 竖]`，按寿命放一遍 |
| `blend` `soft` `light` | `alpha` 或 `add`（叠加发光）；碰到地面时边缘变淡；自己亮多少（0～1，大于 0 会照亮周围一点） |
| `trail` | 拖尾几秒、比粒子宽多少倍；写 `true` 用默认 |
| `local` | 粒子跟着发射口一起走（默认喷出来就留在原地） |

- `[小, 大]` 是每个粒子随机取。单个数字都能写算式。
- 整个画面最多 16384 个粒子，画质调低、帧数不够时更少，先减远处的。
- 写错了日志里会说哪个文件、第几层、哪一项。
- 层里写 `"off": true` 这一层就不放，`"name"` 是给自己看的名字。
- 不想手写就用编辑器：装了创造附属后 `/lordera_creation vfx`。预览只有自己看得见，存到脚本包的 `vfx/` 里（要二级 OP 或者是那个包的所有者），全服自动生效。
- 现成的：`fire` `smoke` `sparks` `magic` `heal` `poison` `snow` `leaves` `energy_trail` `blood` `dust`，都在 `gdynworld:` 下。
- 开着光影包时粒子改由处理器算，`soft` 不起作用，其余一样。

「挂到实体上」的意思：特效是一块平面（地面、面向镜头、或两点之间的光束），每一帧放在实体的位置（脚下加高度偏移）跟着走，不改实体的模型。
**光束**：`Shaders.beam(半宽)`，`Shaders.beam(level, 起点, 终点, 着色器, look)`、`Shaders.beam(实体, 实体, …)`、`Shaders.beam(实体, 点, …)`，
uv.x 沿着光束 0→1。内置着色器一共：`shockwave` `glow` `vignette` `heat_haze` `shock_distort` `screen_warp` `magic_circle` `shield`
`energy_beam` `lightning` `vortex` `fireball` `slash`（都在 `gdynworld:` 下）。

## 传送门

两扇门连在一起，从一扇的正面看得到、走得进另一扇的正面。玩家、生物、掉落物、箭、单个刚体都能过，速度和朝向跟着转。

```java
var a = Portals.open(level, 门底中间, player.getYRot() + 180, 2, 3);   // 立着的，正面对着玩家，宽 2 高 3
var b = Portals.open(level, 正中间, new Vec3(0, 1, 0), new Vec3(0, 0, 1), 2, 2);   // 躺在地上：正面朝哪、上边朝哪
if (a != null && b != null) a.link(b);                                 // 服务端关了、开满了是 null
a.roll(90, 20).size(4, 4, 20).shape(Portals.star(5, 0.5), 20);         // 20 刻里边转边变大边变成星形
a.close();
```

- 核心只管看穿和过去。门框、声音、谁能开由脚本写，客户端用 `ClientPortals.all()` 拿到位置画门框。示例是创造附属的 `PortalItem`。
- **单面。** 背面什么都没有，要双面的就背靠背再开一对。两扇要在同一个维度，不存档。
- **大小不一样的两扇**，看过去是放大缩小的；打开 `resize(true)`，活物穿过去也跟着变大变小。刚体不变。
- **刚体能一半在这边、一半在那边**，两边都受力、都碰得着、都能放方块挖方块。骑着东西的、坐着人的、用连接连着的刚体过不去。
- **太大的过不去。** 刚体卡在门框上，换个方向塞得进就能过；两扇不一样大按小的算。生物比门大就不送。
- **门过门。** 门只是一个位置，不会被另一扇门送走。两扇交错时，先碰到哪扇就进哪扇，一刻最多连着穿四扇。
- **隔着门能动手。** 准星穿过门接着走，放、挖、打、开箱子都行，距离按走过门的路算。怪不会隔着门看见你。
- 客户端设置「性能 → 传送门」调同时看穿几扇、门里能看几层，层数设 0 就不画门里的画面，照样能走；服务端设置「性能 → 传送门」有总开关和数量上限。

## 音效库 `Sounds`

内置和外置写法一样：内置是任何声音事件 ID（原版、模组、资源包 `sounds.json` 里的），一次性的走原版放音包；外置 `local:sounds/名字` = 服务端 `gdynworld/packs/<包>/assets/sounds/名字.ogg`（OGG 或 WAV，单声道才有方位，最大 8 MB），进服只发清单，第一次放时客户端才下载，按哈希缓存，改了文件自动换。

```java
Sounds.at(level, pos, "minecraft:entity.generic.explode", 1.2F, 0.8F);
Sounds.on(boss, "local:sounds/roar", 2.0F, 1.0F);           // 跟着实体
long hum = Sounds.loop(boss, "local:sounds/hum", 1F, 1F, 0); // 循环（后来看见 Boss 的玩家也会听到），实体没了自动停
Sounds.stop(level, hum);
Sounds.to(player, "local:sounds/ding", 1F, 1F);             // 只给一个玩家
```

跟着刚体一直响的（发动机、螺旋桨、风声）能随时改音量和音调，每刻调也行，没怎么变的不发，客户端平滑过渡：

```java
long hum = Sounds.loop(car, "local:sounds/engine", 0.5F, 0.6F);   // 走远了客户端自己停，回来接着响；刚体没了自动停
Sounds.tune(hum, 1.0F, 1.4F);                                     // 音调 0.5～2
```

现成的组件是 `physics/parts/HumPart`：每刻 `run(开没开, 转得多快, 出多大力)`，小轿车和螺旋桨用的就是它。

**回声、隔墙变闷、开过去变调**是客户端自动算的，原版和别的模组的声音也算，脚本不用管。玩家在客户端设置里可以分别关掉。
- 回声看耳朵周围的空腔多大、漏多少、墙是什么。吸音的方块在标签 `gdynworld:sound_soft`（羊毛、树叶、雪），硬的在 `gdynworld:sound_hard`（石头、玻璃、金属），其余算中间。数据包可以往里加。
- 自己站在船上时，船上发出的一次性声音跟着船走。
- 音乐、界面声和 `Sounds.to` 不受影响。双声道的 OGG 没有方位，也就没有这些效果，做成单声道。

### 声音事件：一个声音怎么变写在 JSON 里

`assets/sounds/engine.sound.json` 就是 `local:sounds/engine`（和 OGG 同名时用它），内置的放 `assets/<命名空间>/lordera_sounds/`。没写 JSON 的就是普通声音。脚本只给参数，音量、音调、分几层由 JSON 定，改文件马上生效。

```json
{ "bus": "vehicle", "distance": [4, 48], "loop": true, "limit": 6,
  "params": { "load": { "min": 0, "max": 1, "smooth": 0.15 } },
  "layers": [
    { "samples": ["local:sounds/engine"], "volume": { "by": "load", "curve": [[0, 0], [1, 1]] } },
    { "samples": [{ "synth": [{ "wave": "saw", "freq": 42, "seconds": 2, "loop": true, "cutoff": 180 }] }], "volume": 0.4 } ] }
```

```java
Sounds.emit(level, pos, "gdynworld:blast").param("radius", 6).range(260);     // 放一次，也能跟着实体、刚体
Sounds.Playing hum = Sounds.attach(car, "local:sounds/engine");              // 一直响，没了自己停
hum.param("load", 0.7);                                                       // 可以每刻调
Sounds.hold(player, "mypack:stun", "world", 0.2, 0.1, 5);                     // 压住世界的声音 5 秒：耳鸣、水下、过场
```

| 键 | 是什么 |
|---|---|
| `samples` / `layers` | 只有一层直接写 `samples`；几条里随机挑，写成 `{sound, volume, pitch, weight}` 能分别调。每层还有 `name` `delay` `loop` `off` `grain {at, size}`（把长录音切碎，按参数挑位置，变调不变快慢） |
| `volume` `pitch` `high` | 一个数，或 `{by: 参数, curve: [[参数, 值], …]}`，或几个这样的数组相乘。`high` 是高频剩几成。自带参数 `distance`、`time` |
| `params` | `min` `max` `default` `smooth`（几秒跟上） |
| `jitter {volume, pitch}` | 每次随机差一点，不会机关枪一样 |
| `distance` `falloff` | 多近开始变小、多远听不见；`smooth` `linear` `none` |
| `limit` `cooldown` `priority` `loud` | 同时几个、隔几秒、挤的时候留谁、多少分贝（响的压过轻的） |
| `bus` `duck` | 归哪条总线：`combat` `creature` `vehicle` `physics` `ambient`（都在 `world` 下）、`music` `ui` `voice`。`duck {bus, to, high, attack, release}` 响的时候压低别人 |
| `travel` `spatial` `subtitle` | 远处晚到、有没有方位、字幕键 |
| `synth` | 不用录音，直接合成：`wave`（sine square saw triangle noise rumble）`freq` `to` `seconds` `attack` `hold` `curve` `cutoff` `cutoffTo` `low` `ring` `vibrato` `fm` `drive` `crush` `loop` `seed` |

客户端脚本用 `ClientSound.play / at / loop / hold`，界面声也走它。`at(id, 位置, 音量, 参数)` 能单独给这一次定音量。内置的动态环境（`core:ambient/`）全是这样写的，声音都在 `lordera_sounds/ambient/`。

**会变的音乐** `music {bpm, beats, start, fade, sections}`：每段有几层，换段等到小节末尾。`ClientMusic.play(id, 1, 40)`、`param("danger", 0.8)`、`section("boss")`。

做声音不用手写 JSON：创造附属按 F7 打开创作台，进「声音编辑器」，把音频拖进去就行。`/lordera_creation sound debug` 看现在在响的每一个。MP3、FLAC 要电脑上装了 ffmpeg。

音量大于 1 传得更远（16 × 音量 格）。下载：`/lordera asset url sound <名字> <网址>`。

## 粒子库 `Particles`

`Particles.of("minecraft:flame")` 取原版或模组的无参数粒子；`Particles.sprite(贴图)` 是贴图粒子：内置 `命名空间:路径`（= 资源包 `textures/路径.png`）、外置 `local:particles/名字`（服务端 `gdynworld/packs/<包>/assets/particles/名字.png`）。参数链式改：`color(ARGB)` `size` `life` `gravity`（负数往上飘） `frames`（竖排多帧） `glowing()`（叠加发光） `noFade()` `spin`。发：`Particles.send(level, 粒子, 位置, 数量, 散布, 速度)`、`Particles.line(...)`。走原版粒子包，贴图还没下载好的那一个不画。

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
- 自己写：`ModelFx.apply(npc, "local:my_fx", ModelFx.Mode.OVERLAY, 秒数, 颜色, 参数)`。片段着色器里有皮肤贴图 `Sampler0`、`uv`、`lightColor`（光照）、
  `normal`、`vertexColor`（颜色）、`fx.x`（进度 0~1）、`fx.y`（参数）、`GameTime`。服务端 `gdynworld/packs/<包>/shaders/` 下写 `.fsh` 也行（自动配内置的
  `gdynworld:model_fx` 顶点着色器，热编译）。参考内置的 `gdynworld:model_frozen`。

## NPC 渲染优化

- **合批**：NPC 的模型、盔甲、手持物品先攒在 NPC 自己的缓冲里，所有实体画完时每种贴图只提交一次（原来每换一种贴图提交一次，几百个 NPC 是几千次）。
- **近处细节名额**：只有离镜头最近的 64 个 NPC 画全细节（影子、完整动画层），再多的自动降一档。
- 原来的三档渲染 LOD 照旧（客户端设置里调边界）。

## 玩家脚本 `PlayerScript` 和玩家技能

挂在玩家身上，和 NPC 脚本平级：`onAttach(ServerPlayer)`、`onDetach`、`@Update(ServerPlayer)`。挂载列表和参数存在玩家身上，死亡重生、换维度都会重新挂。
OP 可以用脚本法杖右键玩家，潜行右键编辑自己，也可以在控制模式选中玩家按 **Q+J**。添加后保存，只影响选中的玩家。

### ScriptModel 通用模型（0.2.2）

#### Blender GLB 模型（0.2.8）

在 Blender 中选中模型，应用缩放，把原点放到挂点，导出 glTF 2.0 的 GLB，保留默认 Y 向上，关闭 Draco 压缩。将 `crown.glb` 放进 `gdynworld/packs/<包>/assets/models/`。联机协作时放在对应服务器镜像的 `assets/models/` 并和脚本一起推送。

```java
import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class CrownLook extends PlayerScript {
    static final ScriptModel CROWN = ScriptModel.define("demo:crown")
        .glb("local:models/crown").attach(ScriptModel.Bone.HEAD)
        .offset(0, -8, 0).scale(1);

    @Override public List<ScriptModel> models() { return List.of(CROWN); }
}
```

脚本法杖开启后按 F5 查看。模型 1 单位对应 1 格，offset 仍按 16 像素一格。外置 GLB 2.0 可以包含多个节点、三角网格、浮点 UV0、法线、基础色、透明材质与内嵌 PNG/JPEG。同名外置 PNG 可以覆盖整件模型的贴图，显式 texture 优先。

#### GLB 局部发光与 RGB

在 Blender 给外壳、水晶、灯条分别指定材质。保留材质名并导出 GLB。发光区域与非发光区域共用材质时，将黑底白纹或彩色发光贴图接入自发光颜色，使用 UV0。导出时检查 emissiveFactor、emissiveTexture 和 KHR_materials_emissive_strength。没有脚本覆盖时使用资产自带的发光参数。

```java
static final ScriptModel ARMOR = ScriptModel.define("demo:armor")
    .glb("local:models/armor")
    .attach(ScriptModel.Bone.BODY)
    .material("Shell", m -> m.tint(0x8899aa))
    .material("Crystal", m -> m.color(0x00ffff).emissive(2.4).pulse(2.5, 0.45))
    .material("LightStrip", m -> m.emissive(2).rainbow(8));
```

- 材质名大小写敏感，每个模型最多覆盖 16 个名称。重名部件共用覆盖，找不到的名称不影响其他部件。对同名材质再次调用 material 会替换该组设置。
- tint 乘到基础色，color 指定发光色。rainbow 以秒为周期改变发光色。pulse 的两个参数是周期秒数和最低强度比例。周期可用 0.25 到 3600 秒，0 关闭。emissive 范围 0 到 64，0 关闭发光。使用白色发光纹理可完整保留 RGB 颜色，彩色纹理会与发光色相乘。
- 主视图开启自定义渲染且 config/gdynworld-client.toml 中 modelLights 为 true（默认）时，每个可见人形 GLB 挂件最多贡献一个动态点光源。按发光材质的颜色、强度、脉冲和彩虹混色，位置由动画网格采样估算，不逐像素计算遮罩面积。仅照亮画面中有深度的表面，不改变世界亮度或刷怪。快速画质最多 1 盏，其他最多 4 盏，优先保留脚本显式点光，22 至 28 格淡出。模型泛光开关独立。无贴图时指定发光会覆盖整块材质。动画由客户端本地计时，不保证不同客户端同一瞬间颜色一致。

#### GPU 蒙皮与距离分级

只需引用主文件，例如 `.glb("local:models/aurora_wings")`。可在同一目录额外放入两个简化版，保持原点、比例、动作名和材质名一致。

| 文件 | 默认距离（模型缩放 1） | 羽翼示例三角形数 |
| --- | --- | --- |
| aurora_wings.glb | 小于 48 格 | 2040 |
| aurora_wings_lod1.glb | 48 到 96 格之间 | 880 |
| aurora_wings_lod2.glb | 96 格及以上 | 256 |

分级按相机与实体的距离选择，阈值读取客户端 lod.medium 和 lod.far，并乘以 ScriptModel.scale。下载首选档位时会继续使用已经就绪的其他档位。只提供主文件也可以使用。客户端主动调用 ClientModels.draw 时，可用第五个参数传相机距离的平方，省略时使用近景。

开启自定义渲染且未使用光影包时，标准实体缓冲中的不透明模型可使用 GPU。每个 GLB 按文件哈希缓存网格，带法线的索引网格可复用顶点。CPU 采样动画和骨骼矩阵，GPU 对顶点蒙皮并合成发光。使用半透明混合材质、特殊缓冲、光影包或着色器不可用时走 CPU 路径。不支持自动减面，简化模型由作者导出。

#### 原版渲染挂点 RenderHooks

在 ClientScript.init 注册，close 时释放。开启客户端自定义渲染后生效，光影包接管时跳过。只改客户端显示，不修改天气、实体、碰撞或存档。以下可保存为 client_scripts/VioletClouds.java。把云抬高 24 格，混入紫色，把降水绘制强度降至四分之一。

```java
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.world.phys.Vec3;

public final class VioletClouds extends ClientScript {
    private RenderHooks.Binding height, tint, rain;

    @Override public void init() {
        height = RenderHooks.CLOUD_HEIGHT.on((frame, y) -> y + 24f);
        tint = RenderHooks.CLOUD_COLOR.on((frame, rgb) -> rgb.lerp(new Vec3(.7, .4, 1), .5));
        rain = RenderHooks.PRECIPITATION.on((frame, strength) -> strength * .25f);
    }

    @Override public void close() {
        if (height != null) height.close();
        if (tint != null) tint.close();
        if (rain != null) rain.close();
    }
}
```

每个通道使用 on((上下文, 上一步结果) -> 新结果)，按注册顺序传递。返回的 Binding 可以单独 close，客户端脚本整批重载、退出世界时也会清理。所有回调都在客户端渲染期间同步执行。不要在回调中读文件、扫描世界或反复注册。回调抛错或返回无效值会移除该回调并保留上一步结果。同一通道递归调用时返回输入。

| 通道 | 上下文与返回值 |
| --- | --- |
| SKY / CLOUDS | Frame 和是否显示原版天空或云。返回 false 跳过这一层，后续可用 renderStage 绘制自己的内容 |
| SKY_COLOR / CLOUD_COLOR / FOG_COLOR | Frame 和 Vec3 RGB，通常每分量 0 到 1。云色变化会触发原版云网格更新，避免每帧大幅改变 |
| CLOUD_HEIGHT | Frame 和云层高度 Float，单位为格。原本无云的维度或玩家关闭云时不强制绘制 |
| PRECIPITATION | Frame 和降水渲染强度 Float，0 到 1。雨雪类型仍取决于生物群系，不改声音、粒子和世界天气 |
| FOG_RANGE | Fog 和 Range。可读取 frame()、mode()、medium()，返回 new RenderHooks.Range(近端, 远端, 形状)，远端必须大于近端 |
| ENTITY | Entity 和是否绘制。仅过滤主世界画面的原版逐实体调用，不影响 GUI 预览、交互、独立批绘和其他模组另画的图层 |

Frame 包含 camera() 世界坐标与 partialTick()。天空颜色在 ClientEnv.sky 之后处理。雾使用 NeoForge 的视口事件，在常规优先级之后合成。其他维度渲染器接管天空、云或雨雪时不强行替换。控制视角隐藏云、原版已有的可见性筛选仍然有效。其他渲染器完全替换目标方法时，对应挂点可能不会触发。


##### 天体、天气粒子、实体图层与双手

| 通道 | 回调参数和用途 |
| --- | --- |
| SUN_TEXTURE / MOON_TEXTURE | Frame 与 ResourceLocation。可返回资源包完整贴图路径，或外部 local:sky/sun，对应 gdynworld/packs/<包>/assets/sky/sun.png。外部 ID 省略 .png，未下载时沿用原图。月相贴图遵循原版四列两行布局 |
| SUN_SIZE / MOON_SIZE | Frame 与非负 Float。原版四边形半宽为 30 和 20，返回 0 可隐藏。仅影响可见尺寸 |
| MOON_PHASE | Frame 与 0 到 7 的 Integer，仅改变绘制的月相 |
| STARS | Frame 与 0 到 1 的 Float，原版仍会按降水衰减亮度 |
| RAIN_HIT | 落点 Vec3 和 Optional<ParticleOptions>，可以替换落地水花或热表面烟粒，返回 Optional.empty() 跳过单次粒子。与雨幕、声音独立 |
| LIVING_LAYER | Layer 和是否显示。用 entity() 识别生物，renderer() 判断披风、护甲等图层。仅处理世界渲染期间走原版 LivingEntityRenderer 图层循环的对象 |
| HAND / HAND_POSE | Hand 和是否绘制、或局部 Pose。可读 side()、stack() 副本、partialTick()、swing()、equip()。先判断显示再应用位移、XYZ 角度、正数等比缩放，作用于原版整只手及持物。其他模组通过 NeoForge 接管的手部不会再调用 |

##### 方块与流体染色 TerrainTints

block(block, rgb) 仅覆盖原版区块模型标记了染色索引的面。fluid(fluid, rgb) 覆盖原版流体网格颜色，包含同类静止与流动变体。两者保留原有透明度，使用与 RenderHooks 相同的 Binding。相同目标后登记者优先，撤销恢复上一层。替换了原版网格生成路径的渲染器可能不经过这里。

脚本在客户端线程注册，区块编译线程只看不可变颜色表。每刻合并变化，有效表改变时标记当前渲染区块重新构建。适合长期规则，不要逐帧改色。频繁变化或局部选区优先用 WorldMask。下面的 DreamSky.java 展示多种独立规则，按需保留。默认不会安装这个效果。

```java
import com.gaodynasty.gdynworld.api.render.RenderHooks;
import com.gaodynasty.gdynworld.api.render.TerrainTints;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.Optional;

public final class DreamSky extends ClientScript {
    private final ArrayList<RenderHooks.Binding> hooks = new ArrayList<>();

    @Override public void init() {
        hooks.add(RenderHooks.SUN_SIZE.on((frame, r) -> r * .65f));
        hooks.add(RenderHooks.MOON_SIZE.on((frame, r) -> r * 2));
        hooks.add(RenderHooks.MOON_PHASE.on((frame, phase) -> 0));
        hooks.add(RenderHooks.STARS.on((frame, light) -> Math.max(light, .35f)));
        hooks.add(RenderHooks.RAIN_HIT.on((point, particle) -> Optional.empty()));
        hooks.add(RenderHooks.LIVING_LAYER.on((layer, show) ->
                show && !(layer.renderer() instanceof CapeLayer)));
        hooks.add(RenderHooks.HAND_POSE.on((hand, pose) ->
                hand.side() == InteractionHand.OFF_HAND
                ? new RenderHooks.Pose(pose.offset().add(0, -.08, 0), pose.degrees(), pose.scale())
                : pose));
        hooks.add(TerrainTints.block(Blocks.OAK_LEAVES, 0xaa88ff));
        hooks.add(TerrainTints.fluid(Fluids.WATER, 0x52dacc));
    }

    @Override public void close() {
        hooks.forEach(RenderHooks.Binding::close);
        hooks.clear();
    }
}
```


#### 地形分层着色器与材质 ID `TerrainLayers`

按区块层（`SOLID`、`CUTOUT_MIPPED`、`CUTOUT`、`TRANSLUCENT`、`TRIPWIRE`）把原版地形程序换成自己的，原版的区块网格、视锥、排序、图集、光照纹理、雾和矩阵照用，只换登记了的那一层。

```java
var pass = TerrainLayers.pass(TerrainLayers.Layer.CUTOUT_MIPPED)
        .shader("local:my_terrain")                         // my_terrain.vsh + .fsh，必须自带顶点着色器
        .output("normal", TerrainLayers.Format.RGBA16F)       // 片元 layout(location = 1)
        .output("material", TerrainLayers.Format.R16UI)       // 片元 layout(location = 2)
        .uniform("GrassId", () -> new float[] {TerrainLayers.materialIndex("mypack:grass")})
        .install();                                           // close() 撤掉，重载脚本自动撤
var grass = TerrainLayers.material("mypack:grass", List.of("minecraft:short_grass", "#minecraft:small_flowers"), List.of());
```

- **着色器**：原版 `BLOCK` 顶点格式（`Position`、`Color`、`UV0`、`UV2`、`Normal`），`#version 330`。材质编号 `layout(location = 5) in uint MaterialId;`（1～255，0 = 没声明）。`ChunkOffset`、`Sampler0`（图集）、`Sampler2`（光照纹理）、`ModelViewMat`、`ProjMat`、`ColorModulator`、`FogStart` / `FogEnd` / `FogColor` / `FogShape` 由原版填。
- **输出**：0 号是画面本身，深度共用画面深度；其余输出和画面同尺寸，每帧第一次写时清零，后处理用 `terrain:<名字>` 读（`.texture("@input:采样器", "terrain:normal")`，整数格式用 `usampler2D`）。几层可以写同一个名字。原版实体后画时不清这些图，要准确遮挡就把 `gl_FragCoord.z` 也写一张。
- **材质**：按方块 ID、`#方块标签`、流体 ID（静止和流动算一种）声明，后登记的覆盖先登记的，每代最多 255 种。规则或标签变了，下一个客户端刻重建区块网格。没有任何规则时不写编号。
- **图集（不用重建区块）**：`.atlasRects()` 绑 `AtlasRects`（按图集网格存每格贴图的 `(u0, v0, u1, v1)`，算贴图内局部 UV；动画贴图每帧同一矩形）。`.spriteMaterials()` 绑整数图 `AtlasMaterial`，编号来自 `TerrainLayers.spriteMaterial(键, 贴图ID或前缀*)`，用来区分同一方块里的不同贴图。`.atlasData(采样器, "_n", 0x8080FFFF)` 按贴图名加后缀读资源包里的配套图（LabPBR 法线 `_n`、高光 `_s`），排成和方块图集一样的布局，线性数据；第一次用和 F3+T 后在后台读图，好之前是默认值，动画贴图只取第一帧。`#moj_import <gdynworld:terrain_atlas.glsl>` 提供取矩形、局部 UV、屏幕导数求切线基、LabPBR 法线解码。
- **一致性**：区块编译整段用同一代材质表；材质表换代后整体重建区块，旧任务的结果被丢掉。图集重拼后旁路纹理按新布局重算，改通道参数或着色器不重建区块。
- **水和透明层**：半透明层里水、冰、玻璃共用一个程序，按 `MaterialId` 分支只改要改的，其余调 `#moj_import <gdynworld:terrain_vanilla.glsl>` 的 `terrain_vanilla(...)`（和原版同样的贴图 × 顶点色 × 雾），保证每个面只画一次。`TerrainLayers.waterlogged(键, 流体)` 给含水方块里的流体单独一个编号。原版流体顶点法线一律朝上，`gdynworld:terrain_fluid.glsl` 用屏幕导数求：`terrain_face_normal`（真实面朝向）、`terrain_fluid_horizontal`（顶面 1 / 侧面 0）、`terrain_fluid_level`（这一格液面高度）、`terrain_fluid_flow`（贴图 +v 的世界方向，顶面上就是流向；要分静止 / 流动就给 `*_flow` 贴图登记贴图材质）。
- **不透明深度和透明深度**：着色器声明 `uniform sampler2D OpaqueDepthSampler;`，半透明层画的时候拿到这一帧不透明物体画完时的深度（水厚度、折射），别的层是 1.0。世界后处理通道也能声明它（不透明边界之后的阶段才有，之前的阶段这个通道这一帧不画）。最近一层透明面的深度自己写：`.output("water_depth", Format.R32F, Blend.MIN, 1, 1, 1, 1)` 再写 `gl_FragCoord.z`。
- **输出的混合、清除值、深度写入**：`.output(名字, 格式, Blend.REPLACE | ALPHA | ADD | MIN | MAX, 清除值...)`，默认 REPLACE、清成 0；整数格式只能 REPLACE；REPLACE 以外要显卡支持逐目标混合（`TerrainLayers.perTargetBlend()`，不支持时按 REPLACE 写）。`.depthWrite(false)` 让这一层不写场景深度。
- **天空和环境**：`SkyState.current()` 给太阳 / 月亮方向、时间、雨、雷、相机所在介质、维度和它的天空类别、有没有天空光、天空变暗、星星亮度。着色器里 `SunDir`、`MoonDir`、`CameraMedium`（介质 0 空气 1 水 2 熔岩 3 细雪；天空 0 主世界式 1 下界式 2 末地式 3 其他；有天空光；天空变暗）地形通道和世界后处理都会填。替换天空、云、雨雪、天体沿用 `RenderHooks` 的 `SKY`、`SKY_COLOR`、`CLOUDS`、`PRECIPITATION`、`SUN_SIZE` / `MOON_SIZE` / `STARS` 等通道：自己的资源准备好以后再关原版的。维度自带天空渲染器（模组维度）时原版这些挂点不走，`SkyState.effects()` 是 `OTHER`。
- **兼容**：只在原版区块渲染器下生效。装了 Sodium 0.6.x（含 Iris 关包）照常可用（见 `RenderSupport` 一节的 Sodium 说明），其他区块渲染模组返回 `"terrain_renderer_unsupported"`，Iris 光影包开着返回 `"shader_pack"`，原因列表见 `RenderSupport`，这时登记了也不生效，画面保持原样。
- 完整示例见 `examples/terrain-layers`（材质着色、法线、光照、局部 UV 显示和摆动的草）和 `examples/water-surface`（只改水、水厚度、流向、液面、水下暗角、手持物描边）。
- **会动的方块**：船身这类物体上的方块也走同一个地形程序，但要在顶点着色器里声明 `uniform mat4 BodyMat;`，位置写成 `BodyMat * vec4(Position + ChunkOffset, 1.0)`，法线乘 `mat3(BodyMat)`。普通区块里它是单位矩阵。没声明的话船照原版画。
- **远景**：`TerrainLayers.far("法线输出名", "光照输出名")` 让视野远景也交底色：画面写没受光、没加雾的颜色，两张图写（法线，离相机多远）和（方块光、天光、0.75 = 水）。不登记时远景照原版的光照和雾画。
- 一整套完整的例子是内置光影 `core:shaders/CelestialShaders`。它只是内置资源，核心代码不认识它：脚本在 `lordera_scripts/shaders/`，着色器在 `shaders/core/celestial/`，公用函数在 `shaders/include/celestial/`，只用公开接口。改画面用资源包盖掉同名着色器就行，想自己做一套就照着抄进自己的包。它的「光线追踪」（中、高档，默认开）把镜头周围一百多格的方块装进一张三维图，每个像素每帧打一条反弹光线、一条照灯的影子光线，和前面几十帧攒在一起：灯有影子，彩色的墙会把颜色映到旁边。只认方块，船、车、生物不挡光，船身照普通光算；56 格以外照普通光算。

#### 动态几何的对象号、材质和速度 `ObjectLayers`

主画面里原版渲染器画的实体和方块实体（连同盔甲、手持物、发光层、NPC 合批、GLB 模型）可以再画一遍，写进脚本自己的输出图：对象号、材质号、逐像素速度。登记了通道才记录，`close()` 撤掉，重载脚本自动撤。

```java
var pass = ObjectLayers.pass()
        .shader("local:object_motion")                        // 要自己写 .vsh 和 .fsh
        .output("velocity", TerrainLayers.Format.RGBA16F)       // 片元 layout(location = 0)，后处理读 object:velocity
        .output("object", TerrainLayers.Format.RGBA16UI)        // layout(location = 1)，后处理读 object:object
        .entities(e -> e instanceof LivingEntity).maxDistance(48).budget(128)
        .install();
var armor = ObjectLayers.material("mypack:armor", List.of(), List.of(), List.of("minecraft:textures/models/armor/*"));
```

- **顶点**：原版 `NEW_ENTITY` 格式（位置 0～5）再加 `layout(location = 6) in vec4 PrevPosition;`（同一顶点上一帧的位置，相对上一帧相机；`w` 为 1 有效）和 `layout(location = 7) in uvec4 ObjectInfo;`（对象号、材质号、这个对象里第几种绘制类型、种类 1 实体 / 2 方块实体）。对象号写在每个顶点上，共享批次也不会串对象。
- **上一帧**：按顶点顺序对齐上一帧这个对象的记录。新出现、一帧挪了 8 格以上、绘制类型或每段顶点数变了（换模型、换细节档、换装备）、上一帧没记录或相机切镜时 `PrevPosition.w` 为 0。副视图、阴影不推进记录。
- **材质**：`ObjectLayers.material(键, 实体类型或 #标签, 方块实体类型, 贴图或前缀*)`，贴图规则优先（盔甲、鞘翅可以单独一种），最多 255 种；`materialIndex(键)` 取编号。
- **速度**：`#moj_import <gdynworld:object_motion.glsl>` 的 `motion_uv(当前裁剪坐标, 上一帧裁剪坐标, FrameJitter, ScreenSize)` 返回左下为原点的屏幕 UV 位移（当前减上一帧，去掉两帧各自的抖动），上一帧裁剪坐标 = `PrevViewProjMat * vec4(PrevPosition.xyz, 1.0)`。地形通道也填了上一帧矩阵，方块的上一帧位置是 `Position + ChunkOffset + PrevCameraDelta`。
- **什么时候画**：不透明边界（所有不透明物体画完、半透明地形之前），深度只读、按 LEQUAL 测试（被挡住的不写），输出每帧第一次写时清成清除值。`Sampler0` 是这一组的贴图，镂空部分自己 `discard`。
- `ObjectLayers.tracked()` 列出最近一帧记下的对象（对象号、实体或方块位置、材质、速度是否有效）。光影包开着时 `unavailable()` 返回 `"shader_pack"`，不记录。
- 完整示例见 `examples/object-motion`（速度、对象号、材质、绘制类型四种显示）。
- **物理物体**：刚体外观、软体、碎块、船上的箱子默认也记（对象种类是 3），不要就写 `.scene(false)`。船身的方块不在这里，走地形通道。
- **一地掉落物**：同一种物品一帧超过 8 份时核心会合起来一次画（客户端设置「物品合批」，默认开）。被这里记下的实体照原来的画法走，不合批，所以 `maxDistance` 和 `budget` 开得越大，合批省得越少。

#### 额外视图 `RenderViews` 与区段数据 `SpatialData`

- **视图**：`RenderViews.view(id).orthographic(朝光源方向, 半边长) | perspective(...) | matrix(...)`，`.resolution`、`.every(帧)`、`.atlas(图集, 边长, x, y)`（多级阴影共用一张深度图集）、`.color()`、`.layers(地形, 实体, 方块实体)`、`.terrainShader(id)`（和主画面同一个地形程序，`ViewPass` = 1）、`.publish(前缀)`。着色器里读 `前缀Matrix`（主相机相对坐标 → 视图裁剪坐标）、`前缀Region`、`前缀Info`、`前缀Depth` / `前缀Color`。只画已编译的区块和附近模型，不递归渲染世界；每帧按像素预算，超了沿用旧图；没人读两秒不画。
- **区段数据**：`SpatialData.subscribe(中心, 半径, 向下, 向上)` 按范围通知变了的区段（方块、光照、区块加载卸载），`poll` 取键；`SpatialData.section(键)` 给状态（未加载 / 空 / 有数据）、版本、不透光和流体位图、发光方块、方块光和天空光。
- **方块颜色**：`SpatialData.tones(键)` 给 4096 个格子大概的颜色和挡光，体素化、光线追踪用。按 RGBA8 排，能直接 `Volume.pack` 上传（无缝平铺的体积贴图再调一次 `Volume.repeat()`）；透明度高 4 位是挡光（15 整块、9 树叶、3 染色玻璃、0 不挡），低 4 位是发光等级，发光的格子颜色就是光的颜色。都从地图颜色和贴图算，模组方块不用配。每次现算，自己按 `poll` 到的区段更新。`SpatialData.glow(方块状态)` 单问一种方块的光色。注意数据按 y、z、x 排，三维图要 z、y、x，上传前换一下。
- 完整示例见 `examples/view-shadows`（三级阴影图集、级联着色、区段统计）。

#### 镜片里的放大画面 `ZoomView`

瞄准镜、望远镜这种「镜外不动，镜里放大」：同一个机位、同一个朝向，用更窄的视野把世界再画一遍，存进一张方图，脚本拿去贴在镜片上。

```java
private ZoomView scope;
@Override public void init() { scope = ZoomView.open("mypack:scope", 768, () -> aiming ? 12 : 0); }   // 竖直视野（度），0 = 现在不用
// RenderHandEvent 里画镜片：
if (scope.ready()) RenderSystem.setShaderTexture(0, scope.texture());   // v 朝上是画面上方
```

- 地形、实体、船、天空、水、粒子、天气都在里面。手、界面、描边和自己写的着色器效果不进去，也不会画面套画面。开着自己的光影时，镜片里是原版的光。
- 图盖住屏幕正中多大一块由视野决定：想让占屏高 `c` 的镜片放大 `m` 倍，视野填 `2 * atan(tan(主视野 / 2) * c / m)`。
- 不用时没有开销，两秒不用放掉显存；热重载、换世界、开光影包自动收掉。一帧只画一个。
- 等于把世界多画一遍，帧数会掉，只在举镜时开。「极佳」画质和别的地形渲染模组下用不了，`ZoomView.unavailable()` 给原因，这时退回放大整个视野。

#### 渲染能力和所有权 `RenderSupport`

- `RenderSupport.reasons(Feature)` 列出某项功能现在不能用的全部原因（`TERRAIN_LAYERS`、`OBJECT_LAYERS`、`RENDER_VIEWS`、`WORLD_POST`），`available` 判断能不能用；各功能的 `unavailable()` 返回第一条。原因：`custom_rendering_off`、`shader_pack`、`shader_pack_unknown`（装了 Iris 但查不到状态，先让出，之后自动重试）、`terrain_backend_pending`（Sodium 上这项还没接好）、`terrain_renderer_unsupported`。
- `shaderPack()`（`none` / `off` / `on` / `unknown`）、`terrainBackend()`（`vanilla` / `sodium` / 模组 ID）、`version()`；`onChange(Runnable)` 在状态变了的下一个主帧开头通知，`close()` 撤掉。
- 状态每个主帧开头取一次。光影包开关切换时，上一帧历史、命名目标历史和额外视图都作废，`GpuStream` 和 `ZoomView` 的显存放掉；脚本登记的通道和句柄保留，关包后自动恢复（粒子流从头开始）。
- **Sodium 0.6.x 下的地形分层**：同一份 BLOCK 着色器照常写，核心在编译前加一段前置代码，把 `Position` / `Color` / `UV0` / `UV2`、`ChunkOffset`、`ModelViewMat` / `ProjMat`、`Sampler0` / `Sampler2`、雾 uniform 接到 Sodium 的压缩顶点和 uniform 上，`ColorModulator` 恒为 1；脚本自己的 uniform、采样器、多输出和不透明深度照旧。区别：`Normal` 为 0、`MaterialId` 最大 31（Sodium 的紧凑顶点只空出 5 位，`TerrainLayers.materialLimit()` 按当前后端报 255 或 31，超出的方块写 0；种类多时用 `spriteMaterials()` 在片元里按 UV 查），`Position` 是区段在 Sodium 区域里的位置（加 `ChunkOffset` 仍是相对镜头），镂空层和 Sodium 一样合成一层（登记在 `CUTOUT` 或 `CUTOUT_MIPPED` 都行），透明度裁剪由着色器自己 `discard`。着色器里可以用 `#ifdef LORDERA_SODIUM` 区分。出问题时启动参数加 `-Dlordera.sodiumTerrain=false` 让 Sodium 原样画。额外视图（`RenderViews`）在 Sodium 下同样能用：核心按每个视图自己的视锥从 Sodium 已上传的区段里挑，用 Sodium 的区块渲染器画实心和镂空两层（透明层的排序属于主相机，不画），`terrainShader` 照样生效。脚本不用分后端。

#### 逐面材质、帧号、透明厚度

- `TerrainLayers.faceMaterial(键, 方块, 朝向集合, 贴图)`：只给这些方块里朝某些面、用某些贴图（ID 或前缀`*`）的面写这个材质键，盖过整块的编号（草方块顶面、原木横截面）。原版和 Sodium 都生效，和 `material` 共用编号。
- `Builder.atlasFrames()`：`uniform usampler2D AtlasFrames;`，布局同矩形表，`r` 当前帧序号、`g` 下一帧、`b` 插值进度（0～65535）、`a` 帧数（0 = 不是动画）。可以做帧间插值，或按帧号去 `GpuResources.layers` 的纹理数组里取逐帧法线、高光。
- 多层透明厚度：半透明层通道写三个输出（深度 MIN、深度 MAX、层数 ADD），`#moj_import <gdynworld:terrain_thickness.glsl>` 里有写法和换算（`thickness_write`、`thickness_span`）。要逐目标混合（`perTargetBlend()`）。

#### 深度数组

`RenderViews.define(...).array("Cascades", 4, i)`：几个视图（同分辨率）画进同一张深度纹理数组的第 i 层，着色器 `uniform sampler2DArray Cascades;` 一次采样任意一级；每个视图的 `<前缀>Info.w` 是层号，`<前缀>Matrix` 照旧。只有深度，不能和 `atlas` 同时用。

#### 粒子与天气 `ParticleLayers`

`ParticleLayers.program("local:my_particles", Set.of(Sheet.TRANSLUCENT, Sheet.WEATHER))`：这些类别的粒子和雨雪换成脚本程序（原版 `PARTICLE` 顶点格式：`Position`、`UV0`、`Color`、`UV2`，服务端着色器要自带 `.vsh`）。`uniform int ParticleSheet;` 是当前类别（`TERRAIN`、`OPAQUE`、`TRANSLUCENT`、`LIT`、`OTHER`、`WEATHER` 的序号），同一个程序可以分支。`GpuResources`、`SceneLights` 照常可读。光影包接管时让出。

#### 原版光照和雾的开关

- `RenderHooks.VANILLA_LIGHT.on((帧, 原值) -> false)`：光照图填白，原版程序画的实体、粒子、方块实体、手不再按方块光、天空光和夜晚变暗，脚本在自己的通道里按 `UV2` 算光（Sodium 地形同样读这张光照图）。
- 雾：`RenderHooks.FOG_RANGE.on((雾, 原值) -> new RenderHooks.Range(1e6f, 2e6f, 原值.shape()))` 就等于没有原版雾，脚本在后处理里自己加。

#### 计算着色器 `GpuCompute`

```java
var sim = GpuCompute.program("mypack:fluid", """
        #version 430
        layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
        layout(rgba16f) uniform image3D FieldImage;
        uniform float Time;
        void main() { imageStore(FieldImage, ivec3(gl_GlobalInvocationID), vec4(sin(Time), 0, 0, 1)); }
        """);
var field = GpuResources.volume("Field", GpuResources.Format.RGBA16F, 64, 64, 64, true);
var run = sim.every(GpuCompute.Stage.BEFORE_TERRAIN, () -> new int[] {8, 8, 8});
```

- 程序声明 `<资源名>Image`（`image3D`、`image2DArray`、`imageBuffer`，格式写在 `layout` 里，要和资源一致）就能写 `GpuResources` 的资源，声明同名 `sampler*` 就能读；之后地形、对象、后处理着色器按名字采样。自动 uniform：`Time`、`FrameIndex`、`CameraPos`、`SunDir`、`LightCount`；`uniform(名字, Supplier<float[]>)` 加自己的。
- `dispatch(x, y, z)` 立刻派发（渲染线程），`every(阶段, 组数)` 每帧在 `BEFORE_TERRAIN`（天空之后、地形之前）或 `AFTER_LEVEL` 派发。每次派发后自动插内存屏障。资源包里的写 `program(ResourceLocation)`，读 `assets/<命名空间>/shaders/compute/<路径>.comp`。
- 要 OpenGL 4.3：`GpuCompute.unavailable()` 返回 `compute_unsupported` 时派发什么也不做，脚本自己准备 CPU 兜底。

#### 通用 GPU 资源 `GpuResources`

- `GpuResources.buffer(名字, 格式, 纹素数)` 缓冲纹理（着色器 `uniform samplerBuffer 名字;`，整数格式 `usamplerBuffer`，`texelFetch` 读），只收 32 位格式；`volume(名字, 格式, 宽, 高, 深, 线性)` 3D 纹理（`sampler3D`）；`layers(名字, 格式, 宽, 高, 层数, 线性)` 纹理数组（`sampler2DArray`）。可选 `uniform vec4 名字Size;`（宽、高、深或层数、分量数）。
- 局部更新：缓冲 `set(起始纹素, float[] 或 int[])`，3D `set(x, y, z, 宽, 高, 深, 数据)`（x 最快），数组 `set(层, x, y, 宽, 高, 数据)`。RGBA8 的 3D 图用 `pack(x, y, z, 宽, 高, 深, int[])`，一格一个 int（低位是红），比浮点快得多。同名再建顶掉旧的；`close()` 释放；脚本重载自动释放。最多 16 个，占 32 号起的高位纹理单元，地形、对象通道和世界后处理着色器按名字都能读。
- `supports(Feature)`：`BUFFER_TEXTURE`、`TEXTURE_3D`、`TEXTURE_ARRAY` 是基线（OpenGL 3.3），`COMPUTE`、`STORAGE_BUFFER` 要 4.3，`PER_TARGET_BLEND` 要 4.0；缺了不要硬用。`maxSize(Feature)` 查上限，`bytes()` 查显存。只在渲染线程调用。

#### 光源 `SceneLights`

- `SceneLights.batch(ID).set(灯列表)` 按批提交，`Light.point(位置, 0xRRGGBB, 强度, 范围)`，`withDir`、`withParams`（四个自定参数：光型、锥角……）、`withMask`。核心每帧合并（默认连同 GLB 模型的发光部件，`includeModelLights(false)` 关）、裁剪、排序、上传一次。
- 着色器：`uniform samplerBuffer LightBuffer; uniform int LightCount;`，第 i 盏占 4 个纹素：位置（相对镜头）+ 范围、方向 + 遮罩、颜色 + 来源（0 脚本、1 模型）、四个参数。光型、衰减、阴影、分簇都写在着色器里。
- 默认裁剪：在视锥里、离镜头不超过范围 + 渲染距离，由近到远，最多 `max()`（默认 256，可设 1～4096）。`SceneLights.culler((候选, 视图, 上限) -> 选中的)` 换成自己的分区裁剪（最后登记的生效）。

- **会动的灯**：`SceneLights.glow(键, 位置, 0xRRGGBB, 强弱 0～1, 范围)` 在 `renderStage(ENTITIES)` 里每帧调，不调就灭。没开光影时核心把最近的几盏画在画面上，开了光影就进 `LightBuffer`；白天的室外自动变淡，不改世界光照，不影响刷怪。
- **光影自己画灯**：光影脚本登记 `SceneLights.paint()`，核心就不再往画面上画一遍；`close()` 恢复。
- 内置客户端脚本 `core:BasicGlow`（会动的光，默认开）就是用 `glow` 写的：掉在地上的火把、手里拿的灯、着火的东西照亮周围。三样各有开关，在客户端脚本设置里。

#### 光影包 `ShaderPacks`

- 一个光影包就是一个客户端脚本：`ShaderPacks.define("mypack:aurora").requires(RenderSupport.Feature.TERRAIN_LAYERS).needs("mypack:base").after("other:bloom").presets("low", "high").setup(ctx -> { ...登记通道、资源、光源... ; ctx.onTeardown(...); }).register();`
- 核心管：依赖（`needs` 的包要已装上）、顺序（`after`）、能力（要的功能不可用时先撤下，恢复后自动重装）、预设（`ShaderPacks.preset(ID, 名字)` 撤下重装，`ctx.preset()` 读）、失败回滚（`setup` 抛异常就撤掉这个脚本登记的全部渲染内容，依赖它的一起撤下）。撤下时释放通道、GPU 资源、光源、监听，并作废上一帧历史。
- `enable(ID, 开关)`、`state(ID)`（`DISABLED` / `WAITING` / `ACTIVE` / `FAILED`）、`reason(ID)`（`disabled`、`needs:<包>`、能力原因代号、`failed:<消息>`）、`ids()`。启停和预设记在本机 `config/gdynworld-shaderpacks.json`。每个脚本只定义一个包。

#### 材质筛选与多层后处理

将 examples/surface-passes 中的 client_scripts 与 shaders 合并到 gdynworld 目录。模块只提供 API，默认不绘制。以下客户端脚本对光滑金属先叠加青光，经过景深和调色后再轻微压低红色分量。两次筛选都使用模型原始材质。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.SurfacePass;

public final class CoolMetal extends ClientScript {
    private SurfacePass glow, finish;

    @Override public void init() {
        var polished = SurfacePass.Material.ALL.metal(.7f, 1).roughness(0, .35f);
        glow = SurfacePass.mix(20, polished, SurfacePass.Blend.ADD, 0x00CFFF, .24f);
        finish = SurfacePass.mix(210, polished, SurfacePass.Blend.MULTIPLY, 0xAAFFFF, .35f);
    }

    @Override public void close() {
        if (finish != null) finish.close();
        if (glow != null) glow.close();
    }
}
```

- Material.ALL 指当前可见且写入 GPU 材质缓冲的 GLB 像素。无数据、被遮挡、透明混合或回退到 CPU 时跳过。原版方块与流体可用 WorldMask。材质筛选无法区分使用相同材质的不同实体。
- metal 和 roughness 接受 0 到 1 的闭区间，粗糙度解码下限 0.12。facing(direction, minDot) 按世界法线与指定方向的点积筛选。color(rgb, tolerance) 按归一化 RGB 距离筛选，基础色为 RGB565，建议留量化容差。多个条件取交集。
- mix 的混合方式有 TINT、ADD、MULTIPLY，强度 0 到 1。关闭用 close()。不要每帧重建。
- 自定义着色器可用 SurfacePass.open(order, shader, Shaders.screen().loop())。需要材质时用 filter.bind(look) 并导入同目录 surface_filter.glsl，JSON 声明见 surface_mix.json。贴图和参数仍可自行指定。
- 执行顺序由 .uniform("PostOrder", 数字) 控制，范围 -32768 到 32767，越小越早，同序按注册先后。表面合成在前，普通 WorldPost 默认 0，原有景深 100，调色 200，之后仍在 HUD 之前。每次需要 SceneSampler 的后续阶段会复制更新后的画面，深度继续复用。顺序只影响世界后处理。


##### 离屏目标、历史帧与通道传图

安装 examples/surface-passes 的 client_scripts 与 shaders。以下 EchoFrame.java 实现屏幕空间残影。第 10 层混合当前画面和上一帧结果，只写入 demo:echo。第 11 层读取本帧结果显示到画面上。修改 .75 可以调节残影，值越接近 1，衰减越慢。默认不装这个调用脚本。

```java
import com.gaodynasty.gdynworld.api.script.Shaders;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.SurfacePass;

public final class EchoFrame extends ClientScript {
    private SurfacePass accumulate, show;

    @Override public void init() {
        String id = "demo:echo";
        var look = Shaders.screen().loop().param(0, .75);
        SurfacePass.previous(look, "LayerSampler", id);
        SurfacePass.output(look, id);
        accumulate = SurfacePass.open(10, "local:surface_blend", look);
        show = SurfacePass.blend(11, id, false, 1);
    }

    @Override public void close() {
        if (show != null) show.close();
        if (accumulate != null) accumulate.close();
    }
}
```

- SurfacePass.capture(order, name) 在该顺序位置保存画面。SurfacePass.blend(order, name, previous, weight) 以 0 到 1 的权重混入目标，previous 为 true 时取上一帧。返回的每个通道均应在 close 中释放。
- 自定义着色器用 SurfacePass.output(look, name) 指定输出，input(look, sampler, name) 读本帧，previous(look, sampler, name) 读上一帧。先绑定，再 open。JSON 必须声明自定义 sampler2D。可额外声明一个 float，名称为采样器名后接 Valid，如 LayerSamplerValid，读取历史时 0 表示首帧用当前场景代替，1 表示历史有效。
- 目标名用 namespace:path。每个目标每帧仅接受按绘制顺序最先声明的写入者。没有生产者或本帧读取早于写入时跳过该读者。反馈循环请用 previous。切换世界、尺寸、HDR 格式、更新脚本或生产者时会重置历史。
- 默认输出是和主画面同尺寸的颜色贴图，普通模式 RGBA8，HDR 模式 RGBA16F。深度仍来自原场景。每个普通目标一张贴图，读取历史时两张交替使用。命名目标的颜色贴图合计上限 512 MiB，超出时跳过分配。1080p 普通历史目标约 15.8 MiB。每个通道多一次目标范围绘制。此示例使用固定的每帧权重，没有运动矢量重投影，转动相机也会留下残影。

##### 自定义离屏目标与通道计时

外部脚本 examples/surface-passes/client_scripts/visuals 下的 TargetSpec 负责输出布局，PassGroup 管理一组常驻通道。二者依赖 SurfacePass。按实例持有 PassGroup，替换时先释放旧组，装配异常时撤销已打开的通道。客户端脚本的 close 中调用 group.close()。客户端重载可复用未修改的编译结果，但类加载器会更新，不要跨代保留旧实例。

```java
var layout = TargetSpec.scale(.5f, TargetSpec.Format.RGBA16F);
var copy = layout.temporary(Shaders.screen().loop(), "sample:half");
group.open(30, "local:surface_copy", copy);
var mix = SurfacePass.input(Shaders.screen().loop(), "LayerSampler", "sample:half");
group.open(31, "local:surface_blend", mix.param(0,.25));
```

- scale 接受大于 0 且不超过 1 的比例，各轴向上取整。pixels(w,h,format) 指定 1～16384 的固定像素尺寸，实际受设备和总预算限制。SCENE 跟随主画面，另有 R8、RG8、RGBA8、R16F、RG16F、RGBA16F、R32F、RG32F。bytes(w,h,hdr,history) 估算单个目标的颜色存储字节数。
- layout.output 保留到目标不再声明。layout.temporary 允许最后一次本帧读取完成后复用同尺寸同格式纹理。previous 读取自动保护历史双缓冲。空闲池最多 8 张，计入 512 MiB 总预算，压力下优先淘汰，闲置超过 30 个路由帧后释放。停止整个路由、切世界、改变窗口尺寸或切换 HDR 会清空池。
- GLSL 和 JSON 声明 vec2 TargetSize，使用 gl_FragCoord.xy / TargetSize 得到归一化坐标。用 textureSize(输入采样器,0) 获取源尺寸。深度、原始场景和历史首帧回退可能与目标尺寸不同。具体采样与重建交给着色器。
- 在客户端线程调用 com.gaodynasty.gdynworld.api.render.RenderMetrics.current()。pressure() 为 0～3，targetFps() 为自动预算目标，停用时为 0。targetBytes() 含空闲纹理，idleBytes() 为其中空闲部分。读取只返回统计信息。passes() 里名字以 stage: 开头的是整个阶段的耗时，和单个通道有重叠，别加在一起。
- **浮点世界**：登记 RenderHooks.FLOAT_SCENE 后世界画在 RGBA16F 上，亮过 1 的值不丢，自己在 PostStage 8 压回 0～1，看 FrameInfo.w 知道这一帧是不是真的浮点。
- **世界分辨率**：玩家可以把世界画小再放大（客户端设置「世界分辨率」「自动降分辨率」），界面不受影响。着色器里要用 ScreenSize 或 TargetSize，别写死窗口大小。
- 开启性能面板且设备支持时间戳时，gpuTiming() 为真。passes() 每约半秒更新，按目标名或主画面着色器 ID 汇总平均毫秒、峰值毫秒和采样次数。每帧最多计前 12 个已绑定的脚本世界后处理通道，异步查询未就绪时可能缺样。统计范围从绑定后到提交结束，包含离屏准备，不含之前的场景快照和脚本 CPU 时间。面板显示其中平均耗时最高的三项。
- 参见 examples/adaptive-glow。默认不安装，主手拿荧石方块按潜行切换。

##### 分阶段后处理与场景输入

公共脚本 SceneInputs、PassGroup、TargetSpec、SurfacePass 位于 examples/surface-passes/client_scripts/visuals。调用端在 init 或效果触发时注册，close 时调用 group.close()。脚本方法 renderStage 仍适合即时绘制几何体。持续运行的屏幕通道只需注册一次。

```java
// 字段为 private final PassGroup group = new PassGroup();
group.replace(g -> {
    SceneInputs.depth(g, SceneInputs.Stage.SOLID, 90, "sample:opaque");
    var layer = SceneInputs.at(SceneInputs.Stage.BLOCK_ENTITIES);
    SurfacePass.input(layer, "OpaqueDepth", "sample:opaque");
    g.open(-10, "local:study_rim", layer.param(0,.8));
});
```

这段示例还需要 surface-passes/shaders 下的 scene_depth.json、scene_depth.fsh、scene_surface.glsl 和 scene-inputs/shaders 下的 study_rim.json、study_rim.fsh。脚本库不自动安装。SceneInputs.depth 保存设备深度到全尺寸 R32F，读取时建议 texelFetch。scene_surface.glsl 提供考虑目标缩放的像素定位、相机相对坐标重建和屏幕空间法线估算，背景深度 1 应先跳过。

| 编号 | SceneInputs.Stage | 执行点 |
|---|---|---|
| 1 | SKY | 天空完成 |
| 2 | SOLID | 实心与镂空地形完成 |
| 3 | ENTITIES | 实体阶段事件末尾 |
| 4 | BLOCK_ENTITIES | 方块实体阶段事件末尾 |
| 10 | OPAQUE | 不透明边界：实体、方块实体、旗帜、盾牌、附魔光效和破坏裂纹都已提交，半透明地形、粒子、云和天气还没画。在这里写回画面就是半透明物体的背景（照明合成放这里），`DepthSampler` 是完整的不透明深度。编号 10 是后加的，执行顺序在 4 和 5 之间 |
| 11 | HAND | 手画完以后、GUI 之前，单独跑，不进帧内路由：读不到命名目标，`SceneSampler` 含手，`DepthSampler` 只有手（别处 1），`WorldDepthSampler` 是画手之前的世界深度。原版不画手（旁观等）时不跑。世界的抖动、景深、运动模糊放 FINAL 不会碰到手和准星 |
| 5 | TRANSLUCENT | 半透明地形阶段事件末尾 |
| 6 | PARTICLES | 粒子阶段事件末尾，GLB 材质和模型泛光已收尾 |
| 7 | WEATHER | 天气阶段事件末尾 |
| 8 | BEFORE_TONE | 世界绘制返回前，处于 HDR 映射之前，关闭 HDR 时也会运行 |
| 9 | FINAL | 世界 HDR 映射后，内置表面合成后，与景深和调色按顺序混排，手持物与 HUD 之前 |

先按阶段执行，再按 PostOrder 升序，同序保持注册顺序。不声明阶段默认 FINAL。有早期通道时在天空阶段建立本帧计划，之后新增的通道等下一帧，已停止的通道从待执行列表移除。只在安全的主画面执行，缺失阶段不会补画。本帧的命名目标可跨阶段读取，每帧只交换一次历史缓冲。SCENE 格式由写入阶段决定，开启 HDR 时映射前为 RGBA16F，FINAL 为 RGBA8。临时目标在跨阶段最后一个读者完成后才可复用。

###### 脚本和着色器可读数据

Java 在客户端世界渲染回调内调用 com.gaodynasty.gdynworld.api.render.SceneFrame.current()，回调外可能返回 null。按需生成每帧共享快照，矩阵访问器返回副本。camera、sun、partialTick、day、rain、thunder、width、height、worldHdr 可直接读取。project(world) 返回左下角为原点的归一化 UV 和 0～1 设备深度，背后点返回 null，视锥外可越界。unproject(u,v,depth) 使用调用方提供的深度，非法输入可能返回 null。均不从 GPU 回读画面。

GLSL 和 JSON 只声明实际使用的数据。vec2 SceneSize 是主画面尺寸，TargetSize 是当前输出尺寸。mat4 SceneViewMat 和 SceneViewProjMat 用相机相对世界坐标，配合 SceneProjMat、InvProjMat 和 InvViewMat。vec4 FrameInfo 依次给出阶段编号（上表的编号）、partialTick、预算压力和当前是否处于 HDR。vec4 EnvironmentInfo 给出原版 getTimeOfDay、雨强、雷强和本帧世界是否启用 HDR。SceneSampler 和 DepthSampler 根据着色器描述按需采样。跨阶段重新判定快照，单阶段内沿用未变化的附件。

| 请求 | 最早阶段 | 着色器输入与限制 |
|---|---|---|
| SceneInputs.Input.MATERIAL | PARTICLES | MaterialSampler、MaterialDepth、int UseMaterial。覆盖可用 GLB 材质，UseMaterial 为 0 时不要采样。 |
| SceneInputs.Input.SUN_SHADOW | PARTICLES | sampler2D ShadowMap、mat4 ShadowMatrix、vec3 ShadowDirection。复用本帧太阳投影，遵循客户端太阳阴影开关和日照条件。 |
| SceneInputs.Input.SECONDARY | FINAL | sampler2D ViewSampler、ViewDepth、mat4 ViewMatrix 和 vec3 ViewOffset。需另行注册 world_view。将相机相对位置减去副视点偏移后使用 ViewMatrix。 |
| SceneInputs.Input.EXPOSURE | FINAL | sampler2D ExposureSampler 的像素 (0,0) 红通道是当前 HDR 曝光倍率。无 HDR 时跳过。 |

用 SceneInputs.at(stage, input...) 请求以上数据。缺少阴影、曝光或副视图时跳过依赖通道。额外的独立方向用 SceneInputs.directional(stage, toward, extent) 注册，最早 PARTICLES，输入仍为 ShadowMap、ShadowMatrix、ShadowDirection。toward 指向光源，允许朝下和反向。正交图以主相机为中心，extent 为半边长 1～48 格，沿光轴正负各两倍半边长。ShadowMatrix 乘相机相对位置，结果从 [-1,1] 转换为 [0,1] 后与深度比较。偏移、过滤、颜色和衰减均由外部 GLSL 决定。

每帧第一份有效的独立投影请求占用唯一额外视图，同方向同范围复用，冲突请求跳过。普通档 1024，快速画质或压力 1 使用 512，压力 2 使用 256，压力 3 跳过。沿用地形缓存、模型预算和渲染器兼容限制，未使用两秒后回收。默认不申请，不改变内置太阳和地面反射开关。完整示例见 examples/scene-inputs。

##### 时域历史、运动和 Hi-Z

以下公共组件均在 examples/surface-passes。基本安装和四种模式见 examples/temporal。没有注册时域通道或投影偏移时，核心不会为它创建历史纹理或改变原版投影。

```java
// 每份效果用独立的字段和命名空间。卸载或更换时调用 temporal.close()。
private final TemporalPass temporal = new TemporalPass();

// 在触发点调用一次，后三项是起始顺序、60 Hz 参考历史权重和是否开启子像素偏移。
temporal.open("sample:resolve", SceneInputs.Stage.FINAL, 300, .88f, false);
```

TemporalPass 依赖 SceneInputs、SurfacePass、PassGroup、TargetSpec 和 scene_depth、temporal_resolve、temporal_present、temporal_common.glsl。使用三个连续顺序，先存深度，再合成到独立颜色目标，最后写回场景。首帧、镜头历史无效、纹理历史无效、遮挡变化、越界和快速运动时降低历史权重或回退当前帧。算法与权重在外部 GLSL。若在较早阶段开启世界投影偏移，要考虑之后绘制的内容也会使用偏移投影。

###### 相机历史契约

在世界渲染回调每帧调用 SceneFrame.previous() 以订阅上一帧。首次、漏帧和切镜头时返回 null。SceneFrame.current() 是当前快照。只有完整结束的帧可作为下次历史。脚本的普通 tick 不适合采集渲染帧。分辨率、维度、HDR、视角、相机实体改变，帧间隔超过 500 ms，单帧位移超过 16 格，朝向变化达到约 60 度，或投影比例明显突变时，核心使相机历史失效。渲染线程可在切镜头时调用 SceneFrame.cut() 主动作废全局相机历史。单个效果只需关闭并重新注册自己的生产者。命名目标的历史有效性与相机有效性分开，采样前同时检查。

脚本用 SceneInputs.at(stage, SceneInputs.Input.TEMPORAL) 或给世界着色器的 Look 设置 uniform("TemporalInput",1)。GLSL 与 JSON 声明实际使用的 uniform。核心只在请求时绑定，上一帧不可用时矩阵为单位矩阵。

| 变量 | 内容 |
|---|---|
| vec4 TemporalInfo | x 为相机历史有效位，y 为帧间秒数，z 为连续帧号对 4096 取余，w 为连续帧龄 |
| vec4 FrameJitter | xy 为本帧世界投影偏移，zw 为上帧偏移，单位是物理像素，正 Y 向上 |
| mat4 ClipToPrevious | 当前裁剪坐标到上帧裁剪坐标，含相机平移和两帧实际投影，使用后除以 w |
| vec3 PrevCameraDelta | 当前相机减上一帧相机，先用双精度相减，再转 float |
| mat4 PrevProjMat、PrevViewMat、PrevViewProjMat | 上一帧投影、视图和组合矩阵，世界坐标须相对上一帧相机 |
| mat4 PrevInvProjMat、PrevInvViewMat | 以上投影、视图的逆矩阵 |

RenderHooks.PROJECTION_OFFSET 接受 PixelShift(x,y,requireOutput)，两轴各限正负 1 像素。第三项可为 null，或指定上一帧成功写入且尺寸和世界仍匹配的命名目标。只影响主世界，在手持物和 HUD 之前恢复。裁剪视锥仍使用原始投影。关闭时释放返回的 Binding。RenderMetrics.pressureLevel() 可无分配读取压力。WorldPost 的 MaxPressure 标记限制通道参与的最高档位。CaptureColor 让同阶段深度生产者提前一起复制颜色，供后续消费者复用。

###### 运动与分层深度

- temporal_common.glsl 提供 previousSurface(uv,depth,out previous)。归一化坐标以左下角为原点。已有投影偏移体现在实际矩阵中，不要重复叠加。
- TemporalPass.motion(group,stage,order,name,scale) 需要 temporal_motion 与 temporal_common.glsl，输出可共享 RG16F 当前 UV 减上一帧 UV，(2,2) 表示无效。仅按静态表面推算。合成本身直接计算，无需额外速度目标。
- 每个移动物体或骨骼挂点各持有一个 MotionTrack。在渲染回调调用 sample(worldPoint,maxDistance)，返回 Sample 或 null。deltaUvDepth 是两帧位置分别投影后的差值。切换跟踪对象或卸载时 reset()。WorldDraw.shaderMesh 可传 track.bind(look)，GLSL 导入 temporal_object.glsl，声明对应 JSON 的 PreviousOrigin、PrevViewProjMat 和 TemporalInfo。previousObject(oldLocal,out uvDepth) 接受以旧原点为基准、已按旧姿态变换到世界轴的顶点。脚本需自己提供旧姿态与局部形变。
- DepthPyramid(prefix,levels) 逐级以 2×2 归约最小与最大设备深度，使用 RG32F，奇数边界向上取整。需要 hiz_first、hiz_reduce、hiz_common.glsl。build(group,stage,order) 注册 1～12 级，首级为半宽半高。消费者用 input(look,sampler,index) 指定层级，索引从 1 开始，原始像素坐标除以 2 的 index 次方后向下取整。先注册所有通道，未继续使用的层级在末次读取后可复用。通过 group.close() 撤销。



#### 定向体积光与吸光

安装 examples/volume-light 下的 client_scripts 和 shaders 到同一个 gdynworld 目录。该模块只提供 API，进入世界时不自动绘制。调用者保存返回值，重建前和 close 时释放。下面的客户端脚本在玩家前方 3 格创建由下向上扩张的光束，位置固定在生成时的世界坐标。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import visuals.VolumeLight;

public final class RisingLight extends ClientScript {
    private VolumeLight light;

    @Override public void tick() {
        var player = Minecraft.getInstance().player;
        if (player == null || light != null) return;
        Vec3 base = player.position().add(player.getForward().multiply(1, 0, 1).normalize().scale(3));
        light = VolumeLight.between(base, base.add(0, 6, 0), .15, 1.2, VolumeLight.DEFAULT);
    }

    @Override public void close() {
        if (light != null) light.close();
        light = null;
    }
}
```

between 的参数为起点、终点、起始半径、结束半径、样式。长度 0.01 到 128 格，半径 0 到 32 格，较大的半径至少 0.01 格。半径相同为圆柱，交换两端坐标可反转方向。渲染距离仍受客户端特效距离限制。

可将最后一项替换为 new VolumeLight.Style(0x80CCFF, .45, .55, -.3, .35, -1)。参数依次为 RGB、强度（-8 到 8）、边缘柔和度（0 到 1）、散射方向偏好（-0.9 到 0.9）、扰动量（0 到 1）、轴向流速（-16 到 16 格每秒）。正强度混入颜色，负强度按穿过的距离压暗，零强度不提交绘制。正的散射偏好沿传播方向更亮，负值反向更亮。负流速让纹理逆向运动。光束只计算相机到可见表面的区间，不计算光源到场景的投影阴影，也不修改原版亮度。

自定义算法可复用 gdynworld:effect_volume 顶点着色器和 effect_depth.glsl、effect_volume.glsl。通过 Shaders.billboard(包围球半径).uniform("VolumePass", 1) 加入体积预算。快速画质最多同时一个，其他画质四个。核心提供 StepLimit 和相机数据，着色器自行决定体积形状和颜色。自定义渲染关闭或光影包接管时跳过。


#### 局部体积雾与能量场

使用 Shaders.billboard(radius) 传半径（格），由着色器求视线与球的交段，在第一层不透明表面处截止。可以从外面观察，也能走入内部。三维噪声跟随效果中心，在局部坐标中连续流动。与其他效果一样支持 Shaders.at / on 和 ClientShaders.at / on。两个例子任选其一。

```java
ClientShaders.at(pos, "gdynworld:volume_mist",
    Shaders.billboard(3).color(0xBCD8F4).param(0, 3).param(1, 2.2).param(2, 0.32).seconds(12));
ClientShaders.at(pos, "gdynworld:energy_field",
    Shaders.billboard(2.4).color(0x65DCFF).param(0, 2.3).param(1, 2.7)
        .param(2, 0.65).param(3, 5).seconds(12));
```

- 参数 0 是归一化密度（默认 2.2，上限 12），1 是噪声频率（默认 2.5，正数限制在 0.25 到 6），2 是流动速度（0 取默认 0.45，可用负数反向）。能量场参数 3 控制背景折射距离（0 到 12 像素）。雾只采样深度，能量场还读取当前画面快照。
- 快速画质两类合计最多显示 1 个，每条视线最多 8 步。其他画质优先显示最近 4 个，近处 12 步、远处 20 步。光影包接管、关闭自定义渲染或画面采样不安全时跳过。只影响画面，不改变 NPC 感知和世界亮度。透明表面若未写深度，无法截断体积。
- 试玩脚本 examples/volume-field/client_scripts/VolumeField.java 需使用包含以上着色器的新版客户端。主手拿紫水晶碎片或雪球，按一次潜行键，在视线前方最多 5 格生成 12 秒的能量场或雾，遇到方块时停在命中面外侧。再次触发会移走上一组效果。

#### 接触暗部（SSAO）

客户端设置中，模型泛光下方的「接触暗部（SSAO）」默认关闭，无需脚本。开启自定义渲染后可用。在墙角、台阶或模型脚下观察效果。快速画质每像素最多采样 6 次，其他画质最多 12 次。视深 18 至 36 格渐隐。只根据当前画面深度估算，屏幕外物体和不写深度的透明材质无法提供遮蔽。与景深、调色同时开启时先算接触暗部。

#### 地面反射（SSR）与 GLB 金属反射

这是可移除的外部模块。将 examples/ground-reflections 下的 client_scripts 和 shaders 合并到当前实例的 gdynworld 下，保留目录结构。单人开发实例已安装。客户端打开自定义渲染，再在设置的「光影」页开启「地面反射（SSR）」。开关默认关闭，光影包接管时停用。单开开关不会自动安装模块。

其他 ClientScript 可直接 import visuals.GroundReflections，在客户端线程使用这组脚本 API。调用者和模块要一起安装、一起编译。示例只保留金属反射，并在调用者关闭时还原。

```java
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import visuals.GroundReflections;

public final class DryGround extends ClientScript {
    @Override public void init() {
        GroundReflections.set("weather:dry", new GroundReflections.Settings(0, 1, 8, .94f));
    }
    @Override public void close() {
        GroundReflections.remove("weather:dry");
    }
}
```

Settings 依次为地面强度、金属强度、追踪距离（1 到 10 格）、地面法线向上分量下限。其余三项范围均为 0 到 1。current() 读当前参数，默认值为 1、1、10、0.94。每个调用者使用独立 ID，最后一次 set 生效，remove 后恢复上一份参数。两项强度均为零时停止绘制。脚本不能通过这个 API 打开玩家关闭的总开关。

改 client_scripts/visuals/GroundReflections.java 调整默认值或触发条件，改 shaders/reflections.fsh 调整追踪、粗糙度过滤和边缘淡出，shaders/reflections.json 声明输入。保存后走脚本和着色器热重载。只反射屏幕内可见信息，普通地形按朝向筛选，草地也可能反光。GLB 金属依赖 GPU 材质缓冲。快速和其他画质最多追踪 12 和 24 步。

通用世界后处理使用 ClientShaders.screen 配合 Shaders.screen()。以下标记通过 .uniform("WorldPost", 1) 一类调用传入，按键是否存在判断，关闭时省略该键。WorldPost 默认在世界表面合成后、景深和调色前执行，可通过 PostOrder 调整顺序，跳过 HUD 阶段。MaterialInput 请求材质缓冲。RequiresReflections 遵守客户端反射开关。着色器 JSON 可用稳定的 包ID:资源名引用自己的阶段，热重载由核心处理版本。TapCount 是核心按画质和预算提供的 int 采样数。

##### 只让选中的表面反射

需要完整安装 examples/ground-reflections 的两个脚本和三个着色器文件，包括 visuals/WorldMask.java 和 world_cells.glsl。客户端脚本在 init 中任选一种调用，在 close 中调用 GroundReflections.remove("pond:surface")。

```java
// 原版水、脚本流体逻辑 ID 或模组流体注册 ID。包含同类流动态，排除含水方块。
GroundReflections.onlyFluid("pond:surface", "minecraft:water", GroundReflections.DEFAULT);

// 自定义选择规则。这里选取海平面以上的冰。
GroundReflections.set("pond:surface", GroundReflections.DEFAULT,
    (world, pos, state) -> pos.getY() >= world.getSeaLevel()
        && state.is(net.minecraft.world.level.block.Blocks.ICE));
```

两种选择模式都只使用地面强度，不给其他金属模型额外加反射。普通 set(owner, settings) 可恢复无筛选模式。选择器只读，位置对象会复用，不要保存它或在里面加载区块。

WorldMask 是独立脚本库。它用客户端已经加载的方块状态生成选择贴图，可给任意屏幕效果复用。创建时给独立的非 server 命名空间 .png ID 和选择函数，通过 mask.bind(look) 添加 CellSampler 和 UseCells，每个客户端 tick 调 mask.tick()，卸载时 mask.close()。着色器导入 #moj_import "world_cells.glsl"，JSON 声明 CellSampler、UseCells 和 CameraLocal，再用 selectedCell(相对相机的世界坐标) 查询。CameraLocal 是核心将相机各轴按 256 格取正余数的 vec3，避免远离出生点时丢失小数精度。

窗口为相机周围 32×16×32 格。贴图被请求后才扫描，通常四个游戏刻刷新一次，相机移动四格提前刷新。首帧可能尚无选择。通过可见深度估计像素所属方格，未写深度的透明面、同格内多个物体和遮挡边缘无法保证逐像素区分。反射仍需通过朝向和距离筛选。

#### 世界 HDR、曝光和太阳阴影

「世界 HDR（实验）」默认关闭。开启后，世界绘制阶段暂用 RGBA16F 颜色纹理，沿用原深度；在手持物和 HUD 前压缩高光并恢复主目标。可再单独关闭「自动曝光」。测光覆盖 12×8 个样本，曝光倍率限制在 0.72～1.55。没有改变显示器输出格式，着色器内部已截断的亮度无法恢复。外部光影、极佳画质、超过 900 万像素或不兼容帧缓冲跳过世界 HDR。

「地形太阳阴影」默认关闭。使用太阳方向正交投影，快速画质 512，其他画质 1024。相机附近 17 至 23 格渐隐。已编译的实心和镂空地形及下列动态模型可以投影，半透明层不参与投影。

第二视图和太阳阴影支持玩家、默认人形 NPC、部分原版生物、箱子、床和潜影盒。每个视图优先绘制附近的生物，快速画质最多 32 个，其他画质最多 96 个。方块实体上限为对应数量的一半，性能压力大时自动下调。

人形实体可显示标准盔甲和 ScriptModel 骨骼挂件（GLB、Geo）。GLB 保留动作切换和骨骼动画，近处优先使用 LOD1，远处优先使用 LOD2，缺少对应资源时使用已加载的其他精度。顶点或材质批次预算不足会跳过整个 GLB 挂件。第二相机支持 GLB 自发光遮罩、脉冲、彩虹与半透明。半透明批次按实体距离从远到近混合，不写深度，同一模型内交叉的透明面可能出现排序误差。太阳阴影跳过半透明和发光效果。第二相机沿用「模型泛光」设置，开启时从可见 GLB 发光区域生成光晕。关闭后保留自发光。两台相机使用独立缓冲，副视图不额外重绘发光模型。双手物品支持标准第三人称烘焙模型，以及原版盾牌及其旗帜图案、三叉戟、箱子、陷阱箱、末影箱、床和潜影盒。其他专用物品渲染器、盔甲纹饰和附魔光效暂不支持。副视图不执行自定义玩家绘制回调或改写主视图挂点。

#### 客户端地形第二视图 gdynworld:world_view

使用 ClientShaders.screen 注册并用返回句柄停止。每帧最多一台，最后注册者生效。使用独立视锥和方形离屏纹理，快速画质 256，其他画质 512。绘制当前维度已编译的实心及镂空区块网格和上述动态模型，采用贴图和顶点颜色，背景为固定天空色。不额外加载区块，不含水面、动态天气或完整光照。与太阳阴影一样，在关闭自定义渲染、开启光影包或检测到 Sodium / Embeddium / Rubidium 时停用。

- ViewOrigin 为可选三分量世界坐标，省略时使用当前相机位置。
- 参数 0、1 分别为原版偏航角和俯仰角（度），参数 2 为垂直视野（默认 60，限制 5～120）。
- 参数 3 取 0 表示固定朝向，1 表示相对当前镜头的角度；取 -0.5 或 -1 分别对应固定或相对朝向且仅输出纹理。
- ViewRect 为从屏幕左下角起的归一化 x、y、宽、高，省略时在右下角显示方形画中画。其他外置屏幕着色器可声明 uniform sampler2D ViewSampler 读取同一张纹理。未生成视图时跳过依赖它的绘制。

#### 按需启用世界调色和景深

在客户端脚本里用 ClientShaders.screen，或服务端用 Shaders.screen。两项默认关闭，世界绘制后、手持物与 HUD 之前运行。先景深再调色，同类只绘制最近启动且仍有效的一项。有限时长在末尾 20% 淡出。使用 loop 时请保留句柄，并在退出效果或脚本卸载时 stop。

```java
long grade = ClientShaders.screen("gdynworld:color_grade",
    Shaders.screen().param(0, 0.15).param(1, 0.22).param(2, -0.08).param(3, 0.12).seconds(6));
long focus = ClientShaders.screen("gdynworld:depth_focus",
    Shaders.screen().param(0, 0).param(1, 1.5).param(2, 4).seconds(6));
```

- 调色参数为曝光补偿（-2 到 2 档）、冷暖、饱和度增量、对比度增量（后三项均 -1 到 1）。全零保持原色。只采样颜色，使用原版 LDR 画面。
- 景深参数为对焦距离（格，0 跟随屏幕中心的可见深度）、清晰区域半宽（默认 1 格）、模糊半径（像素，默认 5）。快速画质 4 次邻域采样、半径上限 3，其他画质 12 次、上限 8。透明物体没有写入深度时可能按后景对焦。
- 可用 color(0x80FFFFFF) 减半效果强度。关闭自定义渲染、第三方光影接管或非主目标时自动跳过。使用 ClientShaders.stop(grade) 或 ClientShaders.stop(focus) 可提前停止。
- 每帧在变的数值用 `ClientShaders.set(句柄, uniform, 值...)`，不用停了重放。

#### 实例化粒子、时间轴和节点摆动

从 0.3.1 起，可以在仓库的 `examples/scene-sequence/client_scripts/` 找到可选外部组件 `visuals.EffectTrack`。把它复制到实例的 `gdynworld/packs/<包>/client_scripts/visuals/`，然后在客户端脚本里声明 `final EffectTrack scene = new EffectTrack();`。用 `scene.play(5, clip -> clip.shader(0, () -> ClientShaders.screen("gdynworld:color_grade", Shaders.screen().param(0, .1).seconds(5))))` 播放五秒。再次播放、调用 `scene.close()` 或脚本卸载时自动回收句柄。多条独立轨道用多个字段。

在客户端脚本为每段表演创建一份 EffectTimeline。把 elapsedSeconds 从 0 开始按游戏时间递增传给 advance，返回 false 后可丢弃。at 只执行一次，during 收到 0 到 1 的进度，漏帧跨过终点仍补发 1。stop 取消后续回调，已创建的循环效果用 ClientShaders.stop 单独回收。

```java
var sequence = new EffectTimeline()
    .at(0, () -> ClientShaders.at(pos, "gdynworld:swarm",
        Shaders.billboard(2).color(0x60EFFF).param(0, 512).param(1, 0.035)
            .param(2, 0.45).param(3, 4).seconds(3)))
    .at(0.25, () -> ClientShaders.at(pos, "gdynworld:point_light",
        Shaders.billboard(3).color(0x78FFFF).seconds(2)));
```

swarm 沿用 Shaders.at / on，半径为包围盒半宽。参数依次为粒子数量、半尺寸、每秒循环次数、旋转弧度。GPU 根据实例编号和时间直接计算螺旋上升轨迹。快速画质上限 4 组各 256 粒，其他画质 16 组各 2048 粒。光影包接管或关闭自定义渲染时跳过。

GLB 节点的 extras.lorderaSwing 为带符号的最大摆角（度，限制 ±45）。Blender 可添加同名数值自定义属性并导出 Custom Properties。按实体竖直速度驱动局部 X 轴弹簧，适合吊坠与翼梢。每模型最多 64 个 TRS 节点，不处理 matrix 节点、布料或碰撞。未标记的模型不运行弹簧。

将 swarm 参数 2 设为负值即启用下落模式，绝对值是每秒循环数，参数 3 为反弹系数（0 到 0.95）。在半径最多 3 格的圆盘随机分布，从中心高度竖直下落，按平方时间加速，一周期自由落距等于半径（最多 3 格），最多反弹 3 次。只检测附近完整碰撞方块的顶面，移动发射器会带动整个粒子群。无实体碰撞或横向运动。

#### 跨帧 GPU 状态流（0.3.1）

需要粒子保留速度、年龄或其他独立状态时，使用 `com.gaodynasty.gdynworld.api.render.GpuStream`。简单周期运动继续用 swarm，连续轨迹用 FxTrail。仓库的 `examples/persistent-particles/` 提供完整涡流脚本和 GLSL 接口说明，依赖外部组件 `visuals.EffectTrack`。

- 在客户端建立 `GpuStream.create(数量, 更新代码, 顶点代码, 片元代码)`。三个 GLSL 150 文本块分别实现 `void update(inout vec4 a, inout vec4 b)`、`void point(vec4 a, vec4 b)` 和 `vec4 shade(vec4 tint, vec2 uv)`。每条记录初始为零，a 和 b 的语义由脚本决定。
- 三维粒子用 `GpuStream.mesh(数量, Mesh模板, 是否不透明, 更新代码, 顶点代码, 片元代码)`，沿用同一套粒子模拟。顶点入口改为 `void vertex(vec4 a, vec4 b, vec3 position, vec2 uv, vec4 color)`，输出 `gl_Position` 和 `Tint`。用 `gl_InstanceID` 取粒子编号，`gl_VertexID` 只表示模板内的顶点编号。color 为归一化 RGBA，shade 收到插值后的模板 UV。创建时复制模板，之后修改原 Mesh 不会改变已创建的流。
- 单模板需 3 到 65535 个顶点且能组成完整三角形，顶点数乘记录数最多 2097152。不透明模式写入深度并关闭混合，镂空部分用 discard。透明模式测试深度但不写入，按记录顺序混合，未做逐粒子距离排序。多种形状可分别创建流。当前入口接受静态 Mesh，不直接解码 GLB 骨骼动画。
- 世界绘制时调用 `stream.draw(draw, 世界原点, 已过游戏秒数, control)`，control 为 JOML Vector4f。用 `clip.onStop(stream::close)` 或脚本 close 释放。单组最多 16384 条记录，同时最多 8 组。按每秒 60 步更新，每次最多补 4 步，长卡顿会跳过积压时间。
- 仅客户端视觉用途。每个粒子只写自身记录。自定义渲染关闭或主画面不兼容时跳过。热重载脚本会回收旧状态。

需要跨记录通信时，在更新 GLSL 中导入 `#moj_import <gdynworld:stream_history.glsl>`。当前记录可写 `StreamSignal`，下一个模拟步用 `previousSignal(i)`、`previousA(i)`、`previousB(i)` 读取。信号每步清零。`streamCount()` 返回记录总数，越界读取为零。双缓冲每条记录从 64 增至 96 字节。外部脚本 `visuals.FxEvents` 以此实现出生、碰撞和消亡事件，每个主粒子预留两个可回收的子槽。

绘制时可用 `stream.texture("local:textures/fx/render_lab_sprites")` 引用资源目录内的 PNG，传 `null` 解绑。点顶点函数可读 `vec2 ViewSize`（视口像素），片元函数可读 `sampler2D StreamTexture` 和 `bool HasTexture`。外置贴图未就绪时先检查 HasTexture 再采样。示例 `visuals.FxMaterial` 实现沿屏幕速度拉伸、序列帧插值和无贴图光点回退。

粒子光照按需启用。在点顶点代码中单独写一行 `#moj_import <gdynworld:stream_light.glsl>`，调用 `streamLight(localPosition)` 可读方块光和天空光两个原始等级（0 到 15）。位置相对流原点，超出 8×6×8 网格或区块未加载时返回零。网格按方块缓存，最长复用四个游戏刻。`SkyDarken` 是当前世界的天空光衰减值。光色、环境底亮度和自发光强度由脚本决定。

片元代码按需导入 `#moj_import <gdynworld:stream_scene.glsl>`，`HasScene` 为真时可用 `streamScene(vec2(dx,dy))` 读取绘制本批粒子之前的场景 RGB，偏移单位为帧缓冲像素，正 Y 向上。也可直接采样 `StreamScene`。同批粒子共享快照，分开绘制多个流可能触发多次全屏复制。需要避开前景时另导入 `stream_depth.glsl` 并检查 `HasDepth`。已有辅助库导入的片段不要重复导入。未导入光照或场景片段的流不会为此读取光照或复制场景颜色。

点粒子和网格粒子都可以在第一次绘制前调用 `stream.samples(16)` 保留 2 到 64 步的 GPU 历史。显示顶点代码直接读取当前粒子的 `sampleA(age)`、`sampleB(age)`，age 为整数，0 是当前步，1 是上一步，越界返回零。`SampleCount` 是当前可用步数。采样频率为每秒 60 个模拟步，重复时间不会追加。一次跳过超过 4 步时丢弃旧历史，只保留最后 4 步补算结果。它与更新阶段的 `previousA(index)` 不同，后者按记录编号查询上一模拟步。

历史在 GPU 内复制，不回读 CPU。额外显存为记录数 × 步数 × 32 字节，启用跨记录信号时每项 48 字节。每条流最多额外 16 MiB，并受设备纹理缓冲大小限制。未启用时无历史复制。对粒子拖尾可参考 `visuals.FxRibbon`，脚本自行决定断点、宽度、颜色和衰减。追踪实体骨骼等 CPU 已知的世界坐标仍可使用 `FxTrail`。

传入可变长度数据时调用 `stream.inputs(data, count)`，复制 float 数组前 count × 4 项。更新 GLSL 用 `StreamSize` 和 `StreamData[i]` 读取，count 为 0 到 48，传 0 清空。输入在下一个模拟步生效，持续到下一次提交。外部 `visuals.FxFields` 用它组合引力、排斥、旋涡、球壳和实体扰动，示例安装时需一起复制 FxEvents.java、FxFields.java、FxMaterial.java、FxRibbon.java、EffectTrack.java 和 PersistentParticles.java。

在更新 GLSL 中单独写一行 `#moj_import <gdynworld:stream_environment.glsl>` 可选取本地环境数据。`worldCell(p)` 返回 known、solid、opaque、medium、height，p 是相对 stream.draw 原点的坐标。`mediumAt(p)` 区分液面上下，分类为 MEDIUM_NONE、MEDIUM_WATER、MEDIUM_LAVA、MEDIUM_OTHER。仅完整碰撞方块标为 solid。与点光共用 8×6×8 缓存，每 4 刻按需刷新，范围外和未加载格为未知。反弹、阻力、浮力等策略由脚本实现，详见 `examples/persistent-particles/README.md`。

在更新或片元 GLSL 中按需加入 `#moj_import <gdynworld:stream_depth.glsl>`。更新阶段用 `streamSurface(position, reach, hit, normal)` 查询可见深度表面，输入和返回的位置都相对流原点，搜索半径以格为单位。只在返回 true 时读取 hit 与朝向相机的 normal。片元阶段用 `smoothstep(0.0, .09, streamGap())` 调节交界处透明度。天空和无深度时不淡出。只检测屏幕内已写深度的表面，具体反弹与淡出策略见外部 PersistentParticles.java。

#### 屏幕空间光照、贴花与软粒子

沿用 Shaders.at / on 或 ClientShaders.at / on，通过已有句柄 stop。以下为客户端脚本片段，pos 为世界坐标。服务端写法把 ClientShaders.at(pos, ...) 换成 Shaders.at(level, pos, ...)。

```java
ClientShaders.at(pos.add(0, 1, 0), "gdynworld:point_light",
    Shaders.billboard(4).color(0x54CAFF).param(0, 0.7).seconds(3));
ClientShaders.at(pos, "gdynworld:projected_decal",
    Shaders.billboard(2).texture("Pattern", "local:textures/fx/rune")
        .param(0, 0.6).param(1, 0.3).seconds(3));
ClientShaders.at(pos.add(0, 0.4, 0), "gdynworld:soft_particle",
    Shaders.billboard(0.8).color(0x77DDFF).param(0, 0.35).seconds(2));
```

- 点光使用可见表面的深度导数估算法线。半径按格，参数 0 为强度。参数 1 为局部遮挡强度（0 默认关闭，1 完全挡光）。启用后沿光源至表面逐格检测完整不透明方块，光源应放在空气中。仅作用于画面，不改变游戏亮度规则。与下落粒子共用中心附近 8×6×8 的方块缓存（X/Z 偏移 -4 至 +3，Y 偏移 -3 至 +2，每 4 刻更新），范围外、未加载区块、半砖和实体均不提供遮挡。
- 贴花沿 Y 轴投影至朝上的可见表面。参数 0 是垂直半高，参数 1 是旋转弧度。请自备 assets/textures/fx/rune.png。深度没有实体分类，范围内的实体也可能收到投影。
- 软粒子为径向渐隐光斑，参数 0 是与表面相交的消隐距离。透明材质未写入深度时不参与相交检测。
- 快速画质预算为 4 个灯和 8 个贴花，其他画质为 16 和 32，均计入原有效果上限。光影包接管、关闭自定义渲染、非主目标、局部视口、启用模板测试或多重采样时跳过需要画面或深度的效果。普通着色器不依赖这些输入。

#### 模型泛光与 MeshFx

客户端「模型泛光」可单独关闭。只有使用自定义渲染的主世界视图才提取 GLB 自发光，光晕不照亮方块。超过 900 万像素、透明混合回退、光影包接管时跳过。第一次出现发光模型才分配缓冲。发光提取和模糊使用 RGBA16F，材质及脚本强度经脉冲调制后最多取 32，合成时按最亮通道压缩光晕并保留色相。强度超过 1 会产生更亮的光晕。关闭世界 HDR 时，仅泛光内部保留 HDR。

在 ClientScript.renderWorld(WorldDraw draw) 里按帧创建批次。所有位置传世界坐标。形状顶点相对放置点，原点建议用相机位置。每批最多 16384 个三角形，超预算时 particle / frame 返回 false。不同贴图分批。

```java
var fx = new MeshFx(draw.camera(), 512);
fx.particle(Mesh.ring(0.12, 0.2, 12), pos, 1, 0xBB88FFFF);
fx.draw(draw);
var atlas = new MeshFx(draw.camera(), 64);
atlas.frame(pos, new Vec3(0.5,0,0), new Vec3(0,0.5,0), 4, 4, frameIndex, -1);
atlas.drawAtlas(draw, "local:textures/fx/sparks");
MeshFx.vat(draw, mesh, pos, "local:textures/fx/offsets", fractionalFrame, 2f);
```

序列图从左上角逐行排列，帧号从 0 开始，两个向量为半宽与半高。VAT 采用自定义 RGB8 PNG 位移格式，每行一帧，每列对应 Mesh 展开后的一个三角形顶点（最多 4096 列，需同时满足资产图片限制）。通道值为 round(128 + 127 * 位移 / extent)，XYZ 对应 RGB。使用线性数据图，支持小数帧插值和循环。示例中的 pos、mesh、frameIndex、fractionalFrame 由脚本提供。参考 AuroraTrails 的 Mesh.ribbon 批绘制与快速画质回退。

#### GLB 金属与粗糙度材质

在 Blender 使用 Principled BSDF，导出内嵌图片的 GLB，使用第一套 UV。基础色为彩色贴图，其他材质数据图选 Non-Color。金属度读 B、粗糙度读 G，遮蔽读 R，可共享同一张 ORM 图。法线贴图选切线空间、OpenGL 方向。支持 metallicFactor、roughnessFactor、normalTexture.scale 与 occlusionTexture.strength。无需额外脚本。没有 UV 的模型可直接设置金属度和粗糙度常量。

GPU 路径使用双方向光、游戏光照贴图和近似天空/地面反射。法线依据变形后的三角形和 UV 求切线，退化 UV 使用几何法线，未使用导出的 TANGENT。发光独立叠加。透明混合、特殊渲染环境或 GPU 回退时保留基础色与发光，不提供上述材质光照。

主视图中，脚本 point_light 和挂件灯都能照亮采用 GPU 材质路径的 GLB。点光与方向光共用 GGX 高光计算，金属度、粗糙度和法线图影响亮斑颜色与宽度。模型被挡住时，前景沿用自身受光。仅挂件灯首次出现时，第一帧可能先用普通点光。

这项效果对每个参与的网格多绘制一次材质，1080p 约占 24 MiB 额外显存。渲染目标超过 420 万像素、自动预算进入最高压力档或缓冲不可用时，点光退回普通受光。

#### 按实体状态切换动作

```java
static final ScriptModel FLIGHT = ScriptModel.define("demo:aurora_wings")
    .glb("local:models/aurora_wings").attach(ScriptModel.Bone.BODY)
    .offset(0, 4, 5)
    .animation("Soar", 0.8)
    .when(ScriptModel.Motion.CROUCHING, "Fold")
    .when(ScriptModel.Motion.SPRINTING, "Dash")
    .when(ScriptModel.Motion.FALL_FLYING, "Glide")
    .when(ScriptModel.Motion.AIRBORNE, "Soar", 1.65)
    .transition(0.32);
```

按 FALL_FLYING（鞘翅滑翔）、SWIMMING、CROUCHING、AIRBORNE、SPRINTING、WALKING 的固定优先级匹配。只匹配已声明且 GLB 中存在的动作，没有匹配时使用 animation。每个实体和挂载 ID 独立过渡。transition 的单位为秒，默认 0.2，范围 0 到 5，0 表示直接切换。过渡被打断时从当前混合姿态衔接。动作在客户端循环播放，按同一时钟采样。手工绘制且没有绑定实体时只播放默认动作。

#### 客户端特效挂点

在 Blender 的骨骼或节点下添加有唯一名字的空物体，导出 GLB 时保留这些节点。每档 LOD 保留相同的挂点名。客户端脚本在 tick 或 renderWorld 中调用以下代码，第二个参数是 ScriptModel.define 声明的 ID。

```java
var tip = ClientBones.socket(player, "demo:aurora_wings", "wing_tip_r");
if (tip != null) {
    var p = tip.position();
    var v = tip.forward().scale(0.025);
    player.level().addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD,
        p.x, p.y, p.z, v.x, v.y, v.z);
}
```

返回世界坐标 position() 和单位方向 forward()、up()，对应节点局部 -Z、+Y。按需采集，首次查询、重复名称、节点不存在或超过两帧未绘制时可返回 null。该接口用于可视效果，不能用作服务端判定。完整示例见 examples/aurora-wings/client_scripts/AuroraTrails.java。

#### 骨骼和动作

```java
static final ScriptModel WINGS = ScriptModel.define("demo:aurora_wings")
    .glb("local:models/aurora_wings")
    .attach(ScriptModel.Bone.BODY).offset(0, 4, 5)
    .animation("Soar", 0.8);
```

- 省略 animation 时循环第一个可用动作。按导出的动作名精确匹配，找不到或速度为 0 时显示绑定姿态。速度范围 0 到 8。共享播放时钟，按每秒 30 个采样点计算。可在同一份模型上用不同的脚本定义选择不同动作。
- Blender 导出时开启动画、蒙皮和 UV，烘焙约束，每顶点保留最多 4 根骨骼，使用线性或阶梯插值。三次样条按关键帧值线性近似。每套蒙皮最多 256 根骨骼。支持节点移动、旋转、缩放，不读取形态键、外部 URI、压缩扩展或完整 PBR 材质。
- 单 GLB 最大 8 MiB，按块下载后校验哈希。单场景最多 8 万三角形、128 个图元组、8 张不超过 2048×2048 的内嵌贴图。批量 NPC 优先使用低面数模型。客户端与服务端需要相同网络协议版本。
- 示例位于仓库 examples/aurora-wings。将 assets、server_scripts 和 client_scripts 合并到 gdynworld 目录。使用脚本法杖对自己启用 AuroraWings，按 F5 查看。

使用 **脚本法杖** 给一名玩家启用「紫晶冠饰与肩甲」，按 F5 查看。示例里的冠尖来自 `assets/gdynworld/lordera_models/crystal_crown.geo.json`，金环和肩甲由客户端回调绘制。两种方式可并用。

**常驻外观**。把 Blockbench 导出的 Bedrock 模型和贴图分别放在 `gdynworld/packs/<包>/assets/models/wings.geo.json` 与 `gdynworld/packs/<包>/assets/models/wings.png`。资源和下方 Java 文件可一起从工作区推送，无须另写客户端脚本。

```java
import com.gaodynasty.gdynworld.api.script.*;
import java.util.List;

@Script(defaultOn = false)
public class Wings extends PlayerScript {
    static final ScriptModel WINGS = ScriptModel.define("demo:wings")
        .geometry("local:models/wings")
        .attach(ScriptModel.Bone.BODY)
        .offset(0, 3, 2.5).rotate(0, 0, 0).scale(1);

    @Override public List<ScriptModel> models() { return List.of(WINGS); }
}
```

- `models()` 也可写在 NpcScript 和 LivingScript 上。挂载变化时发送模型快照，新进入跟踪范围时补发。存档保存脚本挂载，重建时重新读取声明。不要在这里写逐帧动画。
- `define` 的 ID 必须有命名空间。默认几何路径与 ID 相同。资源包内 `demo:wings` 对应 `assets/demo/lordera_models/wings.geo.json`。默认贴图同名，可用 `.texture("local:models/blue")` 指定另一张 PNG。外置路径省略扩展名。资源未到时跳过该部件。
- `HEAD / BODY / LEFT_ARM / RIGHT_ARM / LEFT_LEG / RIGHT_LEG` 对应骨骼枢轴。模型以 Blockbench 原点贴到枢轴，偏移单位为模型像素（16 像素一格），Y 正向朝下，Z 正向朝背后。旋转为角度。所有变换方法返回新定义，复用原定义不会串值。
- 支持标准玩家、常规人形 NPC 和使用 HumanoidModel 的生物渲染层。自定义整身替换渲染器、第一人称手臂、非人形骨骼需要单独适配。每个实体快照最多 32 个几何模型。同 ID 只画一个，挂载列表中后声明者优先。

**临时外观**。服务端技能、物品等可以调用 `Models.attach(entity, WINGS)`。同 ID 临时定义覆盖常驻定义，结束时用 `Models.remove(entity, WINGS)` 恢复。临时模型不存档，脚本作者负责在结束、取消和卸载时成对清理。需要两份同时显示就使用不同 ID。

**自绘与骨骼**。客户端在已有模型坐标系内调用 `ClientModels.draw(def, pose, buffers, light)`，自行选择挂点。玩家和人形 NPC 可用 `ClientBones.of(entity, "right_hand")` 获取最近帧世界坐标。首次查询或没有渲染时可能返回 null。OP 可用 `/lordera scripts delivery` 检查在线客户端脚本回执，`/lordera scripts resend <玩家>` 定向重发客户端脚本。这两个命令不验证模型贴图下载状态。

### 给玩家挂身体模型（客户端自绘）

运行示例见核心内置的 `lordera_scripts/CrystalRegalia.java`（紫晶冠饰与肩甲）。切第三人称观察。它不占装备栏，显式声明 `@Script(defaultOn = false)`，每位玩家单独启用。

1. 服务端 `PlayerScript` 重写 `public String bodyModel() { return "demo:outfit"; }`，返回固定的带命名空间 ID。不同 ID 可叠加，同一 ID 只画一次。
2. 客户端 `ClientScript.init()` 里调用 `ClientPlayerModels.register("demo:outfit", frame -> { ... });`。外置脚本将两端分放在 `server_scripts` 和 `client_scripts`，观看者也需要加载对应的客户端脚本和资源。
3. 在回调中用 `frame.part(frame.model().leftArm, () -> { ... });` 取得当前手臂的局部坐标，内部通过 `frame.pose()`、`frame.buffers()`、`frame.light()` 绘制模型。也可选 `head`、`body`、`rightArm`、`leftLeg`、`rightLeg`。模型像素用 1/16 格，Y 轴向下。一个回调可画多个部位，不要改动共享的原版骨骼。
4. 这是第三人称玩家附加层，保留原皮肤和装备。隐身和旁观时不画。重新加载客户端脚本时旧注册自动清空。

玩家脚本里的 `@Effect` 就是这个玩家自己的技能。目标是准星指着的（64 格内的实体，或者方块）：`target = UNIT` 要指着单位，`POINT` 是指着的点，`NONE` 不用指。执行者 `t.actor(ServerPlayer.class)`。

- **放**：不在控制模式时按技能键 **Alt + 1～6**（可改键）放当前页技能槽里的技能，**反引号 `** 切页（两页共 12 个槽）；准星没指中时自动吸附视线 ±13° 内最近的敌人（`ClientPlayerSkills.softTarget`，客户端脚本可以拿它画提示框）；按**鼠标侧键 5**（可改键）打开技能界面，点技能再点槽位放进去（本机记住），双击直接放，右键槽位清空。
- **马上生效的**：`task` 里直接做、返回 null，当场扣消耗、进冷却。
- **要做一会儿的**：`task` 返回 `Behavior<ServerPlayer>`，交给玩家自己的执行器跑。执行器和 NPC 的一样，有身体部位仲裁、守卫、计时、并行，成功结束才扣消耗、进冷却。
  - 占着**腿**时玩家自己不能走（键盘移动、跳、潜行断掉）；占着**手**时不能挖、放、攻击、用物品、中键。没声明部位的节点默认全身。
  - 只占手的写 `Behaviors.uses(BodyParts.HANDS.bit(), 节点)`，可以边走边读条。
  - 按**退格**（可改键）中止玩家自己的行为树。死亡时全部撤掉。
- **移动节点用通用的 `Go`**（见第 8 节「给任何实体下树」）：`Go.to(点, 距离)`、`runTo`（疾跑）、`approach(实体, 距离)`、`follow(实体, 距离)`（不结束）、`root(刻)`（定身）。
  - 玩家执行时，路线用 NPC 的寻路算（门、建筑权限、非整方块踏面都一样），客户端按路线换算成前后左右的输入自动走，镜头不动。玩家的移动和物理还是原版在客户端算。
  - 卡住 2 秒或者目标挪远了会重算，连续三次找不到路就失败。
- **脚本直接下给玩家**：`Orders.order(player, 树)`（替换）、`queue`（排后面，部位不冲突就并发）、`front`、`resident`、`stop`、`busy`、`held`。

```java
@Effect(target = TargetType.POINT, cooldown = 200)
public static class Charge extends Skill<ServerPlayer> {
    @Override public Behavior<ServerPlayer> task(SkillTarget t) {
        return Behaviors.sequence(
                Go.<ServerPlayer>runTo(t.pos(), 1.5),                                               // 跑过去（占腿）
                Behaviors.uses(BodyParts.HANDS.bit(), Behaviors.waitTicks("phase.mymod.slam", 10, p -> {})),   // 蓄力半秒（只占手）
                Behaviors.run("", p -> Vfx.slam(p.serverLevel(), p.position(), 4)));
    }
}
```

- **显示全在客户端脚本**：核心只给数据 `ClientPlayerSkills`（`list`、`slot`、`assign`、`cast`、`cancel`、`legsLocked`、`handsLocked`、`path`），
  内置客户端脚本 `core:PlayerHud` 画右下角的技能栏（当前页）、「自动行进中」提示，以及技能界面（界面 ID `player_skills`，`ClientUi.replaceScreen` 可以整个换掉）。

示例 `player/HeroSkills`（闪现、落雷、护盾）暂存在 `test/script-staging/`（见第 15 节）。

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

## 上层调度者 `Coordinator`

战斗、攻城、主调度器这类**不对应实体**的行动：和 NPC 一样有自己的执行器和树，默认每 `interval()` 刻（20）`decide()` 一次，
通过**派单**把个体动作交给 NPC。NPC 的树只跑收到的那一条分支。

```java
public static class Battle extends Coordinator {
    Battle(ServerLevel level) { super(level, "mymod:battle"); }
    @Override protected void decide() {
        for (GdynNpc npc : ...) {
            Group g = Targets.groups(enemy).stream().findFirst().orElse(Groups.get(level()).create(Groups.attack(enemy)));
            assign(npc, g, 7);                      // 让它加入分组（自主优先级 7）
        }
        if (平静了) end();                           // 撤掉自己派的单，授权交还
    }
    @Override protected void onReceipt(Dispatch.Ticket t) { ... }   // 单子结束、被顶掉、被拒的回执
}
Battle b = Coordinator.start(level, new Battle(level));
b.addChunk(c); Coordinator.covering(level, Battle.class, chunk); b.absorb(other);   // 管区块、按区块查、合并
```

- `dispatch(npc, 节点或分支, 优先级)` 派单，返回票据；`revoke(票据)` / `revoke(npc)` 只撤这张单的分支，不碰玩家命令。上层 ↔ NPC ↔ 分支有双向索引。
- `authorize(npc)` / `release(npc)`：临时接管一组 NPC，主调度器和别的上层不派它们。没授权就派单时自动先申请（被别人拿着就派不了）。
- 派单按自主规则仲裁：比 NPC 手上冲突的都急才接、听令不接、玩家命令顶掉它。
- 区块都在远处（LOD HIGH）时不决策，区块都卸载了就结束。
- **主调度器**就是一个普通的上层调度者，写在内置规则脚本 `core:BasicDispatch` 里（见下面「自动调度」）。`main()` 返回 true 的上层不申请授权，只派没被别的上层授权的 NPC。

**内置 `core:BasicBattle`**（区块脚本）：区块被叫醒时看有没有交战，没被战斗管着就并入附近的战斗（挨着两场就合并），都没有就开一场（3×3 区块）。
战斗每秒：区块跟着双方扩张；敌人按寻敌策略的 `candidate`；按血量从低到高集火，每个目标限制围攻人数；连续 3 秒没交战就结束、撤掉派出的单子。
已经有人在打的目标（比如玩家下的命令）只加入那个分组，战斗结束不会收掉玩家的命令。

## 自动调度（供需撮合）

核心只有**机制**（`SupplyDemand`）：收集需求和供给、查余量、执行撮合的结果。**怎么配对、派谁、多久一次**全在脚本里：
内置规则脚本 `core:BasicDispatch`（默认开）给每个维度开一个主调度器（`Coordinator`，`main() = true`），按间隔撮合一轮。
关掉它自动调度就停了（派出去的单照常做完）；想整个换掉就关掉它、写自己的调度器。

| 机制 `SupplyDemand` | 作用 |
|---|---|
| `collect(level, 修理人数)` | 收集一轮：建筑和 NPC 脚本的转换、肯共享的仓储、坏了的建筑、有人等料的工地、行为树需求节点、常驻需求上报；需求的急迫沿转换图往上游传。返回 `Snapshot`（需求列表 + 按资源分好的供给）。需求带 `process`（哪条转换要它）和 `cause`（急迫从哪种产出传上来） |
| `wanted(level, 需求)` / `remaining(level, 供给)` | 还缺多少（减掉在路上的）/ 还能分多少（减掉分出去的，增量记账，不遍历分组） |
| `accepts(需求, 供给, 渠道)` | 两边都接受这个渠道，而且这对需求和供给能走它（同一方、远程要两座建筑……） |
| `available(npc, 优先级, 资源, 渠道)` | 这个人能不能接：不听令、没有玩家命令、没授权给别的上层、比手上的急、脚本 `acceptsJob` 不拒绝 |
| `canFetchForSite(npc)` / `backingOff(npc)` / `nearby(level, 位置, 范围, 一方)` | 等料的建造者能自己去拿 / 上门失败还在退避 / 附近同一方的 NPC（只查这个范围） |
| `transfer` / `repair` / `visit` / `haul` | 执行：远程转运、派人修、让要服务的人上门、派人搬运。都按传进去的上层派单（带回执） |
| `canStaff(npc, 需求)` / `staff(上层, npc, 需求, 任务类型)` | 缺人：在这里做的生产（写了 `ticks` 和 `role` 的转换）职位有空位时，核心发 `Res.staff(职位)` 需求（数量 = 空位），调度挑附近闲着、愿意的人去入职。路上的人从 `wanted` 里扣；没进去（走不到、满了、被拒）退避一阵 |

**试玩**：`run/gdynworld/packs/local/server_scripts/demo/DispatchDemo.java`（默认开）给原石提炼厂（4 圆石 → 1 铁粒）和铁匠铺（9 铁粒 → 1 铁剑）写了转换。
造一座仓库放圆石、一座提炼厂、一座铁匠铺，旁边留几个不听令的 NPC：调度会派人入职两座生产建筑、把圆石搬去提炼厂、把铁粒搬去铁匠铺。

### 改默认调度：修改点 `tree:lordera:dispatch/policy`

`core:BasicDispatch` 每一轮建一份 `DispatchPolicy`（默认值来自它的参数：间隔、心跳、修理人数、找供给的距离），交给这个修改点。
规则脚本或维度脚本拿到它、加规则、返回（和战斗选招的效用选择器一样，每个 `with...` 是累加的，不盖掉别人加的）：

```java
@Around("tree:lordera:dispatch/policy")
public DispatchPolicy depotsFirst(ServerLevel level, Orig<DispatchPolicy> orig) {
    return orig.call()
            .withSupplyScore((snap, d, s) -> s.building() != null && isDepot(s.building()) ? 32 : 0)   // 偏向仓库
            .withDemandFilter((snap, d) -> !d.key().startsWith("b:") || !paused(d.building()))         // 某些需求先不管
            .withOverride((snap, d) -> handledByMyCaravan(snap, d));                                    // 自己处理，返回 true 就跳过默认撮合
}
```

| `DispatchPolicy` | 默认 | 作用 |
|---|---|---|
| `interval(刻)` / `heartbeat(刻)` / `repairCrew(n)` / `range(格)` / `haulRange(普通, 紧急)` | 20 / 400 / 2 / 128 / 64、128 | 看变化的间隔、全部重算的间隔和其他数值 |
| `channels(...)` | 远程 → 上工 → 上门 → 搬运 | 渠道顺序，取第一个两边都接受的；不在里面的不用 |
| `order(比较器)` | 急的先 | 需求处理顺序 |
| `withDemandFilter` / `withOverride` | — | 过滤需求 / 自己处理某些需求（新加的先跑） |
| `withSupplyFilter` / `withSupplyScore` | 一条「越近越高」 | 候选供给过滤、加分（分数相加，取最高的；返回负无穷就排除） |
| `withHaulerScore` | 一条「越近越高」 | 挑搬运工的加分（需求自带的帮手总是优先） |
| `clearScores()` | — | 去掉默认的「越近越好」，只用自己加的 |

维度范围的修改点用 `HookPoints.wrap(level, "ID", 值)` 跑，自己的调度器也可以这样把策略交出去。

### 通知式：没变化就不撮合

核心每个维度记一本供需账，按来源（建筑、工地、NPC）存。来源状态变了才**标脏**，收集时只重算脏的来源，没变就直接用上次的快照：

| 自动通知 | 时机 |
|---|---|
| 建筑 | 经 `Stock` / 搬运存取库存、完整度变化、住户 / 归属 / 拆除变化、建筑被移除 |
| 工地 | 有人加入或离开、建造者开始或停止等料 |
| NPC | 进世界（生成、读档、出屋）、任何数据列（`NpcData`）变了、手上的命令分支结束（空下来了） |
| 行为树需求节点、需求上报 | 声明或撤回时 |
| 在途 / 已分出去的量 | 派单、拿完、退出时（只让调度器再撮合一次，不重算来源） |

`SupplyDemand.version(level)` 没变就是什么都没变：`core:BasicDispatch` 每 `interval`（默认 20 刻）只比一下这个数，变了才撮合。
没有通知的变化（玩家直接往箱子里放东西、脚本的需求取决于时间）靠保底心跳（参数 `heartbeat`，默认 400 刻全部重算一次），
或者脚本自己调 `SupplyDemand.touch(建筑)` / `touch(npc)`。

## 区块普查 `ChunkCensus`（运算复用）

每个区块里的活体列表按事件维护（实体进世界、跨区块、离开世界时改），谁问都用同一份、不过期：寻敌（`Targeting.find`）、区块脚本、上层任务都从这里取候选，不做范围查询。
实体跨区块的事件也用来叫醒在附近等敌人的 NPC。
`ChunkCensus.in(level, chunk)`、`ChunkCensus.around(level, pos, range, 条件)`。视线走原版 `Sensing`（同一刻同一对只算一次）。
逻辑 LOD 的区块档位按维度缓存，只在玩家换区块时重算。

## 着色器 `Shaders`：服务端写、自动分发、热编译

### 从哪里改渲染效果

先确定改的是哪一层。开发单人实例的游戏目录是仓库下的 creation-expansion/run/client。下表路径都相对当前游戏目录。

| 想改什么 | 入口 | 何时生效 |
|---|---|---|
| 触发条件、位置、颜色、持续时间 | gdynworld/packs/<包>/client_scripts/，使用 ClientScript 与 ClientShaders | 单人游戏保存后等待脚本刷新。持有的句柄在 close 中停止 |
| 一个新法阵、屏幕滤镜或模型效果 | gdynworld/packs/<包>/shaders/ 下的 .fsh、可选同名 .vsh 和 .json，脚本按 包ID:路径 引用 | 单人集成服或服主改动后自动同步，已使用的着色器在客户端重编 |
| 模型挂件、贴图、动作 | gdynworld/packs/<包>/assets/ 放 GLB 和贴图，gdynworld/packs/<包>/server_scripts/ 用 ScriptModel 组合 | 走素材同步和脚本重载 |
| 替换底层通道的具体画法 | 已启用资源包的 assets/gdynworld/shaders/ | 保存后按 F3+T，重新加载本机资源 |
| 新顶点格式、相机、深度缓冲或生命周期 | 核心提供通用接口 | 修改 Java 核心后重建并重启 |

**第一次试**。单人开启作弊，执行 /lordera shader list。若列表有 local:blood_god_sigil，执行 /lordera shader play local:blood_god_sigil 3 10 ground，低头看脚下。改动对应 .fsh 后再次播放即可对比。多人客户端本地的 shaders 文件夹不会直接覆盖远端服务器。

**底层资源包**。pass/bloom.fsh 控制模型光晕，pass/exposure.fsh 控制测光和曝光，两者共用 pass/fullscreen.vsh。pass/terrain_view.vsh 和 pass/terrain_view.fsh 供第二相机与太阳阴影共用。保持原有输入、uniform、输出和深度约定，文件为完整 GLSL 150 源码。这三组通道首次使用时编译，当前会话已有可用版本时，编译失败会尝试复用上次成功的源码。查看 logs/latest.log 排错。其他内置着色器仍沿用 core/ 和 include/ 资源约定。F3+T 会重载整套资源，不保证无卡顿。

**验证泛光**。在单人开发实例中，若安装了 LordEra-Bloom 文件夹资源包，先打开自定义渲染和模型泛光，再到选项的资源包页面启用它。第三人称看发光的 GLB 模型，编辑该包 assets/gdynworld/shaders/pass/bloom.fsh 顶部的 BLOOM_GAIN，把 0.25 改为 1.2，保存后按 F3+T。停用资源包即可恢复内置画法。无需开启地面反射。


**写**：在服务端的 `gdynworld/packs/<包>/shaders/` 下放 `名字.fsh`（子文件夹也行），ID 就是 `local:名字`。只写片段着色器就行：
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

**分发和热编译**：玩家进服时收到全部源码；之后服务端每秒看一次文件，改了、加了、删了的只发那一个。首次使用时按实际用途在渲染线程编译，普通特效用 fx_quad，模型用 model_fx（自带顶点着色器时用自带版本）。后续改动只重编已使用过的类型。
成功马上换成新版（正在放的效果下一帧就用新版），失败继续用上一版，日志里有编译错误，OP 右上角的小窗也会提示。不用重启、不用资源包。
资源包里的核心着色器（`assets/<命名空间>/shaders/core/`）照样能用，按资源 ID 引用，资源重载时重新加载。

**放**：一行。

```java
Shaders.at(level, pos, "local:ripple", Shaders.ground(4).seconds(3).color(0x4DB8FF));            // 地上
long h = Shaders.on(npc, "gdynworld:glow", Shaders.billboard(1.2).loop().color(0x8E5BFF).y(1));   // 跟着 NPC，一直放
Shaders.stop(level, h);
Shaders.screen(player, "gdynworld:vignette", Shaders.screen().seconds(0.6).color(0xFF2020));      // 只给这个玩家的屏幕
ClientShaders.on(npc, "local:ripple", Shaders.ground(2).loop());                                 // 客户端脚本：只在本机画
```

- 形状：`ground(半径)` 地上水平铺开、`billboard(半径)` 面向镜头、`screen()` 铺满屏幕、`beam(半宽)` 光束；
  真 3D：`sphere(半径)`、`dome(半径)`（半球罩，底面在锚点）、`cylinder(半径, 高)`（`.top(顶半径)` 变圆台 / 圆锥）、`torus(大半径, 管半径)`、`ring(外半径, 内半径)`。
- 3D 形状的 uv：球 / 穹顶 = (经度, 纬度 0 顶→1 底)，圆柱 = (绕一圈, 高度 0 底→1 顶)，圆环体 = (绕大圈, 绕管子)，平圆环 = (绕一圈, 内 0→外 1)。
- `seconds` / `ticks` 时长，`loop()` 一直放（跟着实体的，实体没了也停），`color`，`y` 离地高度，`param(0~3, 值)` 自定义参数。
- 内置：`gdynworld:shockwave`（扩散的环，`Params.x` 环粗细）、`gdynworld:glow`（呼吸的光晕）、`gdynworld:vignette`（屏幕边缘泛色）。
- 只画看得见的：超过 96 格、不在视野里的不画，同时最多画 64 个（近的优先）。
- 试：`/lordera shader play <id> [半径] [秒数] [ground|billboard|screen]` 在自己脚下放，`/lordera shader list` 列出服务端的着色器（OP）。

**常见用法**：

```java
// 1. 给一个实体挂光环（技能放出来时）：一直跟着它，技能结束或者它死了就停
long aura = Shaders.on(npc, "local:holy_aura", Shaders.ground(1.5).loop().color(0xFFD60A));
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

**着色器还能拿到的**（声明了才有，自动生成的 json 会带上）：

| 名字 | 是什么 |
|---|---|
| `in vec3 fragPos` | 这个像素相对镜头的世界位置（内置顶点着色器给） |
| `uniform vec3 Center` | 锚点相对镜头的位置。球的法线 `normalize(fragPos - Center)`，视线 `normalize(fragPos)`，菲涅尔边缘光就够了 |
| `uniform vec3 CameraPos` | 镜头的世界坐标（`fragPos + CameraPos` 是绝对世界坐标，做世界空间噪声、扫描线） |
| `uniform mat4 InvProjMat`、`InvViewMat` | 投影、视图的逆矩阵：屏幕坐标 + 深度还原世界位置 |
| `uniform vec3 SunDir` | 太阳方向（单位向量，夜里朝下） |
| `uniform sampler2D DepthSampler` | 当前画面的深度（同一渲染阶段按需共享，粒子阶段后刷新）：软粒子、地形扫描雷达、体积雾、贴地描边 |
| `uniform sampler2D 任意名字` | `.texture("名字", 贴图ID)` 绑的贴图：内置 `命名空间:路径`、外置 `local:路径`（下载好才画） |
| `uniform float/vec2/vec3/vec4 任意名字` | `.uniform("名字", 值...)` 设的 |

```glsl
// 雷达扫描：用深度还原地面世界坐标，按到中心的距离画一圈扫过去的光
uniform sampler2D DepthSampler; uniform mat4 InvProjMat; uniform mat4 InvViewMat; uniform vec3 CameraPos; uniform vec2 ScreenSize;
vec2 s = gl_FragCoord.xy / ScreenSize;
vec4 view = InvProjMat * vec4(s * 2.0 - 1.0, texture(DepthSampler, s).r * 2.0 - 1.0, 1.0);
vec3 world = (InvViewMat * vec4(view.xyz / view.w, 1.0)).xyz + CameraPos;
```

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
- 示例 `local:lens`（`gdynworld/packs/<包>/shaders/lens.fsh`）：引力透镜，`/lordera shader play local:lens 2 5 billboard`。
- 公告板（`billboard`）上的扭曲最常用：给弹幕挂一个就是「空气被压扁着飞过去」，给技能落点放一个 `shock_distort` 就是冲击波。

## 编译和重载

游戏启动时在后台线程预编译（服务端的内置和外置脚本、客户端脚本），不卡启动。进世界时服务端只增量编改过的；客户端脚本编好了才在主线程 `init`，没编好就先不跑，编好的那一刻接上。

游戏里重载时只重编改过的脚本。内置脚本默认不重编，除非外置脚本要改它里面一个**还没生成过**的点（比如第一次对某个方法写 `@Before`）：这时只重编那个目标。已经生成过的点直接复用（函数池按编号重新绑定），改写方加、删、改方法体都不用重编目标。

**只换受影响的脚本**：编译在后台，编完换代码时服务器才停一下，而且只换受影响的：

- 受影响的 = 这次编译结果变了的、删掉的，再加上**用到它们的**（按字节码里引用的类一层层往外：继承、组件字段、调用静态方法、注解都算）。基类或组件改了，用它的脚本都跟着换。
- 受影响的脚本拿到新类：宿主上它的那份挂载先 `onDetach`，再按新类建对象、`onAttach`；参数、冷却、状态在挂载实例里，不丢。
- 没受影响的脚本**还是原来的类和对象**：不调 `onDetach` / `onAttach`，静态字段、普通字段都还在，进行中的任务不断。
- 规则、维度脚本换了，所有 NPC 和建筑重新绑一次回调链（很快，不重建对象）。
- 换存档（服务器重启）时全部从头建。开服时也不在主线程等编译：服务器先照常跑，后台编完、预加载完类才在主线程挂上，所以脚本会晚几秒生效（这几秒里 NPC 没有脚本，默认规则如自动调度、主动寻敌也晚几秒开始）。
- 日志里每次重载有一行 `Script reload on the server thread: … update hosts (N scripts replaced, 动了的宿主/宿主总数)`，看卡在哪。

**客户端脚本也只换受影响的**（同一套判断）：没受影响的客户端脚本还是原来的对象，不 `close`、不重新 `init`，它登记的按键、按钮、面板、监听、着色器、渲染钩子、氛围都留着；被换掉和删掉的先 `close`，再撤掉它们登记的（按登记时调用栈上的脚本类认，lambda 算它所在的类），然后 `init` 新的。日志一行 `Client scripts: kept N, replaced N, removed N`。第一次加载、开关某个客户端脚本、上次 init 出错、换服务器时照旧整套重来。脚本在别人的回调里（比如按键回调里）登记的东西也认得出是谁登记的。

## 其他

- **距离 `Distance`**：`manhattan`、`chunkManhattan` 用来粗筛；`within`、`band`、`nearest` 用欧氏距离平方，不开方。默认索敌也走这里。
- **自动用技能**：没有单独的技能评分扫描。战斗中用 `tree:lordera:combat/utility` 加候选；其余的在常驻分支或上层调度者的树里用 `Effects.task(npc, 技能键, 目标, true)` 直接放（查冷却和消耗）。
- **装备磨损**：盔甲、盾牌、近战武器、弓、挖掘工具都走原版磨损。属性 `gdynworld:wear_multiplier` 是磨损倍率，天赋、物品、药效都可以改。
- **客户端脚本参数**：`ClientScript` 里也写 `Param` 静态句柄（同一套）。值存在本机，在 Esc → 领主纪元设置里按脚本分组修改。
- **蓝图热更新**：`Blueprints.reload(server, 模板ID)`。读不出来就继续用上一份。法杖保存后马上生效；用这个蓝图的建筑会尽快复核完整度。
- **内置 / 外置蓝图**：
  - 内置：模组资源和数据包里的 `data/<命名空间>/structure/`，ID `命名空间:路径`。
  - 外置：服务端 `gdynworld/packs/<包>/blueprints/路径.nbt`，ID `local:路径`，所有存档通用。每个外置蓝图自动是一种建筑类型。
    旁边可以放 `路径.json`：`{"name": "泥土屋", "category": "constructible", "housing": 2, "storage": 0, "claim": 8, "purpose": "housing"}`。
  - 文件改了、加了、删了自动重读。建筑法杖保存的写到 `gdynworld/packs/<包>/blueprints/buildings/`（连同名字和分类的 `.json`）。
  - OP：`/lordera blueprint list | reload | delete <路径>`。
- **OP 管理外置文件**：安装创造附属后，用 `/lordera_creation sync init` 初始化本地镜像 `gdynworld/op_sync/`。用 `/lordera_creation sync pull` 拉取，在镜像的 `server_scripts/` 中编辑脚本和 `server_scripts/lang/` 下的语言文件，再用 `/lordera_creation sync push` 上传。用 `/lordera_creation sync log` 查看版本，`/lordera_creation sync rollback <rev>` 回滚。同步需要二级 OP 权限，内置脚本不参与同步。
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
| `Choices.request(player, kind, source, title, options, timeoutTicks, pick -> ...)` / `Choices.withdraw(id)` | 选择请求：按种类 `kind` 交给客户端脚本画（弹窗、NPC 头顶气泡、HUD 提示都行），`source` 是发起的实体。内置种类 `Choices.SCREEN`、`ITEMS`、`NPC`。 |
| `Tasks.ask("询问ID", npc -> 玩家, 选择树或节点...)` `.kind(种类)` `.timeout(刻)` `.then((npc, args) -> ...)` | 询问节点：请玩家按一棵**选择树**选（节点和技能完全一样），答案写进黑板 `Tasks.ANSWER`（`SelectedArgs`）并成功；取消、超时、没人可问就失败；分支被撤时撤回。不占身体部位。见下方「询问节点」。 |
| `ClientChoices.renderer(kind, r -> ...)`（客户端脚本） | 登记一种请求的画法；`ClientChoices.open()` 是还没回答的请求，`source(r)` 取发起实体，`remaining(r)` 剩余刻数，`reply(id, 下标)` 回答，`popup(r)` 用默认弹窗。没登记的种类用默认弹窗；`core:BasicViews` 给 `NPC` 种类登记了「谁问的」弹窗。 |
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

@Button(order = 3)                                  // 按钮：点了就调用这个方法；条件在方法里自己判断
void sendOut(BuildingInstance b) {
    if (b.residents().isEmpty()) return;
    ...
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

### 参数存在别的地方

默认存在挂载实例上（每个 NPC、每座建筑一份）。声明照旧，链上加一个存放位置，换一套读写：

| 写法 | 存在哪 | 读写 | 在哪改 |
|---|---|---|---|
| 默认 | 挂载实例 | `X.get(this)` / `X.set(this, v)` | 单位面板 |
| `.perPlayer()` | 玩家存档（死亡重生跟着走） | `X.get(player)` / `X.set(player, v)` | 单位面板：看的人看到、改的都是**自己的**值 |
| `.onItem()` | 物品堆的自定义数据，跟着物品走 | `X.get(stack)` / `X.set(stack, v)` | 脚本自己改 |
| `.global()` | 世界存档，全服一份 | `X.get()` / `X.set(v)` | 服务端设置页「外置脚本」（OP） |

```java
static final Param.Bool AUTO_RELOAD = Param.bool("auto_reload", true).perPlayer();   // NPC 脚本里给玩家声明的偏好
static final Param.Int AMMO = Param.integer("ammo", 30).range(0, 30).onItem();
static final Param.Dbl DAMAGE = Param.decimal("damage_scale", 1).range(0.1, 5).step(0.1).global();
```

- 范围、步长照样生效；存档键是 `声明它的类名.参数 ID`，改类名或 ID 就回到默认值。
- 用错读法（比如默认存法的参数调 `get(player)`）直接报错；别用 `get(this)` 读挂载以外的参数，它读到的是默认值。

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

### 转换：需求和供给合在一起

一条转换（`Process`）= 每次吃什么 → 每次出什么、现在想做几次（`runs`）、怎么来怎么走。只有输入就是纯需求，没有输入就是纯供给，
两头都有就看得出因果：提炼厂要原石，是因为要拿它做铁粒。

```java
// 建筑脚本：食堂。想服务 32 次：缺的面包是需求；凑得齐几次，就提供几次上门的饱食度
@Override
public void processes(BuildingInstance b, Processes out) {
    out.add("canteen:meal")
       .in(Res.item(Items.BREAD), 1).out(Res.HUNGER, 8)
       .runs(32).work("lordera:eat")
       .serve((npc, amount) -> { 让它入座、吃掉一个面包; return amount; });
}

// 自己要用的库存别让人搬走
@Override
public boolean shareStorage(BuildingInstance b) { return false; }

// NPC 脚本：累了要休息（只有输入）
@Override
public void processes(GdynNpc npc, Processes out) {
    if (累了) out.add("mymod:rest").in(Res.service("mymod:rest"), 1).urgency(Urgency.HIGH);
}
```

调度怎么读：

- **需求**：每种输入缺 `每次的量 × runs - 手上已有`（建筑按库存、NPC 按背包；状态、服务类没有库存，全算缺）。
  需求会**继承下游的急迫**：要这条转换产出的东西的人越急，缺的输入也跟着急（每层降一点，最多 4 层）。
- **供给**：库存类产出按建筑里实际有多少（还没做出来的不算）；状态、服务、劳动类产出 = 每次的量 × 现在凑得齐的次数。
- 写了 `ticks` 的是在这里做的生产（上一节），只有正在做的那条对外要原料。
- 可以接：`.urgency(...)` / `.priority(数)`、`.via(Channel...)`（输入怎么来，库存默认搬运和远程，状态 / 服务默认上门）、
  `.give(Channel...)`（产出怎么给，库存默认搬运，状态 / 服务默认上门，`CONSTRUCTION` 默认上工）、`.serve(...)`（上门服务，状态 / 服务类产出必须写）、
  `.toAnyone()`（别的阵营也能用）、`.work("任务类型")`（派活打分和经验用）。
- 内置的：建筑仓储里的物品默认都可以被拿走（`shareStorage` 返回 false 就不给）；工地缺的材料是需求；坏了的建筑要施工。

**转换图**（只读，诊断、创造附属、HTN 规划用）：`Processes.producers(level, res)` 谁能产、`Processes.consumers(level, res)` 谁要、
`Processes.all(level)` 整张图、`Processes.of(建筑)` 这座建筑的。状态没变就是缓存，不会重跑脚本。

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
    public void processes(GdynNpc npc, Processes out) {
        out.add("core:build").out(Res.CONSTRUCTION, 1).work("lordera:build");   // 纯供给：劳动
    }
}
```

建筑工闲着时调度会派它去：缺的方块变成工地，料照常走工地的需求（建筑工自己去仓库拿）。你也可以写自己的「工程队」脚本，
只要提供 `CONSTRUCTION` / `WORK` 就会被派去修。以后的「自动修复」科技可以做成一个建筑脚本，自己产出施工——但默认没有。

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

## 物理框架 `Physics`（力、场、冲量）

核心只管一件事：每刻在原版推进实体之前，把所有来源给一个物体的力、加速度、冲量合成一次，加到速度上。
之后原版照常算重力、地面摩擦、水流、碰撞和落地。风场、阻力、浮力、控速器这些具体的东西都写在脚本里，
现成的一套在脚本库 `physics/`（`VectorField`、`ScalarField`、`WindSet`、`LinearDrag`、`ConstantAccel`、`SpeedController`），
示例 `demo/PhysicsDemo.java`（挂到玩家，默认不启用）。

单位：格、秒、质量单位。速度是格/秒（原版每刻的移动量乘 20）。质量是属性 `gdynworld:mass`（所有活体都有，默认 1，
用属性修饰改，`Physics.MASS`；玩家再乘服务端设置「玩家体重」，默认 2，一格石头是 1）；非活体用 `Physics.mass(实体, 值)`，没设是 1。

```java
// 一片风：范围只决定问谁，风速和衰减由场自己算
WindSet wind = new WindSet().add(WindSet.breeze(center, new Vec3(6, 0, 0), 12, 0.3));
Region r = Physics.region(level, new AABB(center, center).inflate(12), new LinearDrag(wind, 2, true));
wind.add(另一个风源);                      // 运行中增删，风先合成，阻力只算一次

// 只作用于一个实体
Handle h = Physics.attach(npc, new SpeedController(body -> 目标速度, 0.25, 40, true));
Physics.attach(npc, (body, out) -> out.accel(0, 4, 0));   // 加速度不除质量

Physics.impulse(entity, new Vec3(0, 10, 0));   // 冲量，下一步消费一次：Δv = J / m
Physics.kick(entity, new Vec3(0, 10, 0));      // 速度增量，不看质量
r.move(新范围); r.close(); h.close();           // 挪、撤销（可以重复调）
```

- **来源 `ForceSource`**：`apply(Body, Forces)`。`Body` 是这一步开始时的只读快照（位置、速度、质量、模拟时间、`dt`、着地、在流体里），
  同一步所有来源读同一份，结果相加，和登记顺序无关。只往 `Forces` 里加 `force`（除质量）或 `accel`（不除质量），不要在里面改速度、发包、扫世界。
  非有限数或抛错的那一份被拒收，不影响别的来源，记在 `Physics.stats()`。
- **合成**：`Δv = (Σa + ΣF / m) × dt + ΣJ / m + ΣΔv`，`dt` 固定 0.05 秒（按游戏刻，服务器卡了也不放大）。
- **范围**：`region` 每刻只问范围里的实体（默认去掉旁观者和 `noPhysics` 的，可以自己传过滤），每条边最长 512 格。
  没被任何来源影响的实体完全不经过物理。
- **谁来写速度**：坐在载具上的不写（位置跟载具走）；玩家自己和玩家驾驶的载具（船、马、猪）的移动是那名玩家的客户端算的，
  增量发给他加上（创造飞行、旁观时不加），会晚一刻；其余（生物、NPC、掉落物、矿车、投射物、没人驾驶的船）服务端直接加。
  之后重力、地面摩擦、水流、碰撞、落地照旧由原版算。
- **重力和流体**：`Body.gravity()` 是原版这一刻的重力（格/秒²，含 `minecraft:gravity` 属性，无重力的是 0），
  `submerged()` 是浸没比例，`eyesInFluid()` 眼睛在不在流体里。脚本库 `physics/GravityScale(倍率)` 按它补一份加速度改重力倍率
  （默认只在不碰流体时生效，原版在流体里本来就不按完整重力算），`physics/Buoyancy(lift, damping)` 加浮力。
  单个活体、尤其是玩家，用 `Physics.gravityScale(实体, id, 倍率)`：走原版属性临时修饰，客户端同步、没有延迟，`close()` 撤掉，不存档。
- **撤销**：句柄 `close()`；实体离开世界（死亡、卸载、换维度）时它身上的来源自动撤；脚本重载时被换掉的脚本登记的全部撤掉
  （没改的脚本登记的留着），关服清空。

示例 `demo/PhysicsDemo.java` 的「低重力」：区域里的生物、掉落物、船用 `GravityScale`，你自己用属性。

还没做：替换原版重力或阻尼的「受控模拟模式」、轨迹模式与受力的交接、子步和约束、受力的客户端预测（玩家受力现在晚一刻）。见 `docs/PHYSICS-DESIGN.md`。

## 刚体 `Bodies`（会倒、会滚、会叠的东西）

箱子、木桶、车身、吊桥这类要真翻真撞的东西用刚体。它们不是实体，也不占方块，由后端来算。
默认是内置引擎，不用装别的模组；服务端设置「物理 → 用哪个引擎」可以换成 Sable，重进世界生效。
核心只给刚体、连接和受力，轴承、螺旋桨、车辆这些具体玩法写在脚本里。

```java
RigidBody crate = Bodies.create(this, level, Colliders.box(1, 1, 1))   // 全尺寸，也可以 combine / compound 拼
        .at(pos).mass(2).material(0.6, 0.1)                            // 摩擦、弹性
        .look(Blocks.BARREL.defaultBlockState())                       // 或 ScriptModel
        .keep("mypack:crate")                                          // 归世界、存档；不写就跟着脚本撤
        .spawn();
crate.push(new Vec3(4, 0, 0));              // 冲量，世界方向
crate.pushAt(hitPoint, dir.scale(5));       // 打在哪一点，会带着转
crate.onHit(this, 5, hit -> 放声音);         // 撞击冲量超过 5 时
Joints.hinge(this, door, car, 铰链点, new Vec3(0, 1, 0)).limits(0, 70).breakAt(200, 0).onBreak(() -> 掉下来);
Joints.fix(this, a, b);                     // 焊死，b 传 null 是固定在世界上
Physics.attach(crate, (body, out) -> out.accel(0, body.gravity(), 0));   // 持续受力，来源和实体用同一套
```

- **形状**：`Colliders.box / sphere / capsule / cylinder / convex(点)`，`shape.moved(位置)` 挪一下再 `combine` 拼起来；图纸里用 `plan.shape(位置, 形状, 质量)`。凸包最多 64 个点，凹的拆成几块。贴方块外观时按真实形状画。
- **碰撞分组**：`.group("mypack:ghost")`、`.ignore("mypack:ghost")`，一方不碰另一方就互相穿过去。`.ignore(Bodies.LIVING)` 让生物穿过去，`Bodies.WORLD` 是地面。运行中改用 `body.groups(属于, 不碰)`。
- **试探**：`Bodies.touching(level, 形状, 位置)` 摆在这里碰到谁；`Bodies.sweep(level, 形状, 从, 走多远, 过滤)` 推过去先碰到什么（粗的射线，方块也算）。
- **感应区**：`Bodies.sensor(this, level, 形状, 位置)` 或 `sensor(this, 刚体, 形状, 位置)`，`.onBody((b, 进来) -> …)`、`.onEntity(…)`，不挡也不推。
- **断开**：身上的方块中间被挖断、炸断，会分成两个物体，箱子里的东西、速度、转动各跟各的走；连着模型的那边留在原来的物体上，没有模型就是大的那边留下。脚本、连接、座位都留在原来的上，要搬过去的听 `Bodies.SPLIT.on(s -> … s.from(), s.to(), s.at(), s.overloaded())` 自己搬。掉下来的标签是「原标签#piece」。
- **结实程度**：伸得太长、挂得太重、甩得太快、撞得太狠，会从最吃紧的地方断。每种方块能撑多大的力按原版抗爆性算，木板横着伸二十来格会被自己压断，黑曜石能伸七十格，不用一种种配。整个物体可以调：`plan.strength(2)`、`body.strength(0)`（0 = 压不断，挖断照样分开）。`body.stress()` 是最吃紧处用掉几成（1 以上快断了），`body.weakest()` 是在哪，可以拿来做嘎吱声、报警灯。只算断了就会分成两半的截面，有两条路可走的地方当它撑得住。服务端设置「结构受力」能整个关掉。
- **压弯**：快断之前先弯，哑铃形、长梁看得最清楚。看见的、站的、点的都跟着弯；物体之间互相撞还是按直的算，最多差 0.35 格。弯多少跟着 `strength` 走，`strength(0)` 不弯。不想看弯的，客户端设置「压弯画面」能关，各人管各人的。
- **材料**：一格多重按原版硬度算（硬度的平方根，石头 1，泥土约 0.6，木板约 1.2，铁块约 1.8，黑曜石约 5.8），越软越容易弯，黏液块、蜂蜜块和模组里会粘住邻居的方块比石头容易弯 20 倍，模组方块都不用配。要改用 `Bodies.blockWeight(this, 方块, 重量)`、`Bodies.blockBend(this, 方块, 倍数)`，跟着脚本撤。
- **断裂的动静**：快断时最吃紧处有原版裂纹、掉渣、嘎吱响，断的瞬间沿断面喷碎屑和灰，都在 `core:BasicImpacts`，参数「断裂特效倍率」可调，0 关掉。
- **模型撞凹**：GLB 外观的物体撞狠了，撞到的地方会凹进去，跟着存档，零件掉下来坑也跟着。只改画面，碰撞和重量不变。默认由 `core:BasicImpacts` 做，参数「模型撞凹倍率」。自己砸一个坑用 `body.dent(位置, 往哪凹, 半径, 深度)`，`body.dents()` 数坑，`body.mend()` 全敲平。靠挪已有的顶点，所以要凹的面得多分几段；整面只有四个角的平板看不出来。例子是 `demo/machines/Barrel.java`。 客户端脚本自己画的模型用 `draw.dents(数组).glb(...)`，每个坑 8 个数：中心、半径、往里的方向、深度，最多 8 个，坐标是模型文件自己的。
- **原版的东西也待得住**：掉落物、原版船、矿车、TNT 放在移动的甲板上跟着走，重的会压歪船。船上的活塞能推人和掉落物，地上的活塞能推物体。
- **转动惯量**：`body.inertia()`，绕自己 x、y、z 三根轴。要稳住一个物体按它给力矩才不会抖，见创造附属的 `Gyro.java`。
- **每面摩擦不一样**：`形状.grip(摩擦, 弹性)` 整个改，`形状.grip(Direction.UP, 0.05)` 只改一面（零件自己的方向），图纸里 `plan.grip(...)` 改刚加的那个盒子。身上的方块自动按各自的种类算：船底一半是冰，那一半就滑。生物贴着侧面不受摩擦，和原版一样。
- **方块变了**：`body.onBlock(this, c -> … c.cell(), c.from(), c.to())`，每刻开头通知，同一格一刻里只算一次。
- **查询**：`Bodies.ray(level, 从, 到)`、`near(level, 范围)`、`kept(level, 标签)`、`blast(...)`。原版爆炸和箭会自动推动刚体。
- **玩家和生物**能站上去、被带着走、被挡住，也会把东西推开、压沉。
- **连接没了**：`onBreak` 在被拉断、或者装在上面的那个物体没了时调；自己 `close()` 不调。别的脚本也可能拆掉你的连接，用之前看一眼 `active()`。
- **存档**：`keep` 的刚体随世界保存，区块卸载时冻住，加载回来接着算。监听（`onHit`、`onBreak`、`onTouch`、受力来源）和车轮不存档，脚本重载后要重新挂。
- **自己记的数**：`body.data()` 是一份 NBT，跟着存档的刚体走。`Bodies.find(level, id)` 按编号找回来。
- **后台计算**：结果晚一刻。改速度、推、传送在主线程随时可以调。
- **地面**：冰、黏液块按原版滑度换算摩擦，黏液块会弹。`Bodies.surface(this, Blocks.SAND, 0.9, 0)` 改一种方块，跟着脚本撤。
- **点它**：`body.onTouch(this, t -> ...)`，玩家左右键点中时调，`t.player()`、`t.point()`、`t.attack()`。登记了的刚体会挡住点击。
- **后端能力**：`Bodies.supports(level, Bodies.Feature.COMPOUND)` 等。Sable 后端只有单盒、固定连接、限位和弹簧铰链，没有车轮、滑轨、绳子、齿轮，用到会抛 `UnsupportedOperationException`。
- **不会自动把建筑、蓝图或地图方块变成刚体**，只处理脚本明确创建的。
- 还不支持：和 `Colliders` 移动平台互撞、三角网格碰撞。

### 连接 `Joints`：取消几个方向的运动

一个物体能往 3 个方向平移、绕 3 根轴转动。连接就是取消其中几个，轴承、滑轨、球头、活塞都是同一个东西，核心里没有「轴承」。

```java
// 滑轨：只剩沿轴平移；加限位和弹簧就是减震器、升降台，加马达就是活塞
Joints.slider(this, a, b, 点, new Vec3(0, 1, 0)).limits(Axis.MOVE_X, 0, 5).spring(Axis.MOVE_X, 5, 600, 220, 260);
// 轴承：滑轨那根轴锁上，放开绕它转，马达每秒 240 度
Joints.slider(this, a, b, 点, 轴).lock(Axis.MOVE_X).motor(Axis.TURN_X, 240, 30);
Joints.ball(this, a, b, 点);                                      // 球头：拖车钩、关节
Joints.custom(this, a, b, 点, 朝向).free(Axis.MOVE_X, Axis.TURN_X);   // 六个方向各设各的
Joints.rope(this, a, 系在a, b, 系在b).motor(-2, 80);                 // 绳子，每秒收 2 格就是绞盘；range(5, 5) 是硬杆
Joints.gear(this, a, Motion.turn(轴), 0.5, b, Motion.turn(轴), 1.5);  // 齿轮，填半径；一头 Motion.slide 就是齿条
```

做一个「右键点两头就装上」的物品，继承创造附属的 `creation.physics.LinkItem`，选两头、取消、提示都有了，只写装什么。比如阻尼器（只吃晃动、不弹回去）：

```java
public final class DamperItem extends LinkItem {
    public DamperItem() { super("damper"); }   // 物品 ID 是 lordera_creation:physics_damper
    @Override public void configure(ScriptItem def) { def.texture("minecraft:item/iron_ingot").stackSize(1); }
    @Override protected Joints.Joint link(Spot a, Spot b, Spot from) {
        return Joints.rope(this, a.body(), a.world(), b.body(), b.world()).spring(0, 0, 20, 1e6);   // 长度、硬度、阻尼、最大力
    }
}
```

- 每个方向可以 `free`、`lock`、`limits`、`spring`（目标、刚度、阻尼、最大力）、`motor`（速度、最大力），`value` 读现在走了多少。平移用格，转动用度。
- 弹簧的力可以自己画：`spring(Axis.MOVE_X, -0.5, 0, x -> 力, 阻尼)`，铰链是 `spring(-35, 35, 角度 -> 力矩, 阻尼)`，绳子也有。正的往大的方向推。函数只在登记时取 65 个点，之后不再调。例子：越压越硬 `x -> -200 * x * x * x`；过死点就翻的拉杆 `a -> 1.2 * Math.tanh(a / 6)`。
- `breakAt(力, 力矩)` 拉断，硬掰过限位也算。断开时两个物体带着当时的速度分开。
- 两头都 `keep` 的连接归世界、一起存档。重载以后用 `Joints.between(a, b)` 找回来，别再造一个。

### 沿曲线滑 `Joints.rail` 和 `Curve`

```java
Curve c = Curve.through(List.of(new Curve.Knot(点, 朝哪走, 哪边是上), …), false);   // true 是首尾相接；直线用 Curve.line(从, 到)
Joints.Rail r = Joints.rail(this, cart, 车上的接点（世界坐标）, 车头朝哪, null, c)               // 倒数第二个是轨道装在谁身上，null 是世界
        .grip(Joints.Grip.ALIGN).motor(4, 200);
r.breakAt(900, 0).onBreak(() -> 脱轨);
r.onLeave(终点 -> 飞出去了);
```

- `Curve` 上的位置用「从起点走了几格」表示：`at(s)`、`way(s)`、`up(s)`、`nearest(点)`、`follow(点, 大概在哪)`、`length()`、`save()` / `load()`。不会变，要改就再造一条。曲线自己能拿来画东西、摆东西，不一定要当轨道。
- `Grip`：`POINT` 只管位置，随便转；`ROLL` 朝着走的方向，能绕轨道滚；`ALIGN` 上方向也跟着轨道。
- `motor` 匀速拉（速度 0 是刹车），`spring`、`limits`、`position()`、`speed()` 和别的连接一样。从没接上的一头滑出去，连接自己没掉，车带着速度飞。
- 过山车整个是用它写的脚本，见创造附属的 `lordera_scripts/physics/CoasterCart.java`。

**找连接、读连接。** `Joints.of(body)`、`Joints.all(level)`；每个连接有 `kind()`、`first()` / `second()`、`at()` / `atSecond()`、`axis()`、`force()`、`torque()`，`data()` 是自己记的 NBT，跟着存档。

### 车轮 `Joints.wheel`

自己找地面、撑着车身、在接触点上抓地。前后和左右共用一份抓地力，锁死后轮就会甩尾。车身自己的 +Y 是上，+Z 是前，轮轴沿 X。

```java
Joints.Wheel w = Joints.wheel(this, car, new Vec3(0.86, -0.38, 1.3), 0.4, 0.26)   // 垂到底时轮心在哪、半径、宽
        .suspension(0.3, 280, 40).tyre(1.05, slip -> slip < 0.12 ? 1 : 0.7).look(Blocks.BLACK_CONCRETE.defaultBlockState());
w.steer(20).drive(30, 35).brake(0);     // 每刻改：转向角、想要的速度和力、刹车力
```

`speed()`、`slip()`、`load()`、`grounded()`、`ground()`（踩着哪个方块）读回来，用来做发动机声、打滑的烟。发动机、差速、手感都在脚本里。

### 刚体脚本 `BodyScript` 和物理组件 `BodyPart`

一台机器写成一个 `BodyScript`，和 NPC 脚本平级，挂在刚体上、跟着存档，重启和重载后自动挂回来。零件写成 `BodyPart`，放进字段就装上了：

```java
public class Cart extends BodyScript {
    final HullPart floor = new HullPart(new Vec3(0, 0, 0), new Vec3(1.4, 0.2, 3), 4);
    final SeatPart seat = new SeatPart(new Vec3(0, 0.3, 0));
    final WheelPart left = new WheelPart(new Vec3(0.8, -0.38, 1), 0.4, 0.26, true, true);
    final BearingPart fan = new BearingPart(new Vec3(0, 1, -1), new Vec3(0, 0, 1), Colliders.box(2, 0.2, 0.05), 0.3, 方块);

    @Override public void plan(BodyPlan plan) { plan.look(方块); }
    @Override public void onAttach(RigidBody cart) { cart.onTouch(this, t -> seat.sit(t.player())); }
    @Update(interval = 1) public void drive(RigidBody cart) { left.wheel().drive(20 * seat.input().forward(), 30); }
}
Bodies.assemble(level, "mypack:Cart", pos, new Quaterniond());
```

- `plan(图纸)`：造的时候问一次，焊在主体上的零件在这里加盒子和质量。形状造好就定了，改 `plan` 只影响新造的。
- `attach(主体)`：每次挂上都调，在这里装车轮、连接、出力。零件自己的另一个刚体用 `child(() -> ...)`，它会记住，重载后还是原来那个；`abandon()` 是不要了（掉下来的门）。
- 先装好所有零件，再调脚本的 `onAttach`。`@Update` 的参数是 `RigidBody`，区块没加载时不跑。`Param`、组件里放组件都照常。
- 现成的零件在 `physics/parts/`：`HullPart`、`WheelPart`、`SeatPart`、`DoorPart`（锁扣、自由甩动、撞掉）、`BearingPart`、`AnchorPart`、`LeverPart`（真的能扳、能撞的拉杆，`onFlip`）、`PlatePart`（按重量压的压力板，`onPress`）。复制走随便改。

### 零件：单独点、单独打掉、装上去

`BodyScript` 里每个 `BodyPart` 就是一个零件，名字是字段名。直接造的用 `plan.part("hood")` 分。

- `body.parts()`、`partAt(世界坐标)`；`onTouch` 的 `t.part()` 说点的是哪个。组件里重写 `touched`、`damaged` 只管自己。
- `body.breakOff("hood")` 掰下来变成单独的物体，带着当时的速度，从它上面盖起来的方块跟着走。`onDamage` 收玩家近战、箭、爆炸。
- 图纸里写 `plan.breakable(Blocks.STONE.defaultBlockState(), 掉落物)`，这个零件就能像方块一样挖：有选中框和原版裂纹，硬度、工具、声音照那种方块，中键拿到掉落物。不写的挖不动。左右键点零件走的就是原版点方块那一套，组件里的 `touched`、`damaged` 是它的结果。
- `body.mount("pillar", 位置, plan -> ...)` 把一个静态的东西装上去，变成物体的一部分：重量、碰撞都算进去，不会晃。自己会动的（炮塔、门）单独造一个再用 `Joints` 连。

**静态场景物品放地上还是放船上，一套写法。** `physics/Placing.java` 的 `Placing.place(脚本, 玩家, "pillar", 图纸)`：对着地面就钉在地上，对着船或别的模型就装上去，放不下返回 null。照抄 `demo/machines/PillarItem.java`。

**零件怎么掉。** 不写就是焊死的。写了连接的，力真的从那几处过，扛不住就断，全断了零件掉下来：

```java
plan.part("hood").box(…).hold(左铰链, 260).hold(右铰链, 260);   // 几颗螺栓、几个焊点，各能扛多大
plan.part("mirror").on("door").hold(螺丝, 40);                  // 装在车门上：门掉了跟着走
plan.part("wheel").tack(轮心, 0.6).hold(轮心, 260);             // 没有碰撞盒的零件说一下多重
```

- 撞击、挂的重物、甩、风、箭都从连接过，不用另外判断。`onLoose` 一处断了就通知，组件里重写 `loosened`；`firmness("hood")` 还有多牢，`loosen` 弄松一点，`shift` 挪歪一点（撞瘪、掀起来）。
- 现成的 `PanelPart`（会瘪、会掀、会掉的板）、`WheelPart` 都是这么写的。
- 模型零件和身上的方块之间也传力，靠碰着的那几格。**没挨着方块的模型件等于没装上**，比如起落架的腿要顶到机翼底面。装在羊毛上就只有羊毛那么牢。

### 身上的方块 `BlockPiece`

模型和方块是同一种物体，一个物体可以带好几片方块，每片朝向不同（甲板一片、斜着的车门上又一片）。箱子、熔炉、漏斗、红石照常工作。

```java
BlockPiece deck = body.pieces().get(0);           // 或者 body.piece(位置) 新开一片，图纸里写 plan.blocks(位置, 格子)
deck.set(new BlockPos(2, 1, 0), Blocks.LANTERN.defaultBlockState());
Vec3 where = deck.world(cell);                    // 这一格现在真正在哪
BlockPos cell = deck.cellAt(where);               // 反过来
Vec3 up = deck.direction(Direction.UP), v = deck.velocity(cell);
```

- 方块放在一个玩家看不见的隐藏世界里，`deck.at(cell)` 是那里的坐标，`deck.level()` 是那个世界。**方块、方块实体的代码里拿到的就是这种坐标。**要用真实位置的（算距离、生成东西、对外瞄准）用 `BlockPiece.real(level, pos)`、`BlockPiece.realLevel(level)`；普通方块传进去原样返回，所以不用先判断。`BlockPiece.of(level, pos)` 找它在哪一片上。
- 玩家对着船上的方块用物品时，`onUse` 里的世界和玩家位置也是隐藏世界的。要按真实位置做事就包一层 `BlockPiece.outside(player, () -> …)`。
- 生成实体、声音、粒子、爆炸、找附近的生物，直接对 `deck.level()` 调原版方法就行，会自动换算。

**玩家怎么放。** 对着方块左键挖、右键打开；对着模型的逻辑由脚本写。模型默认每个面都能放方块，登记了 `onTouch` 的物体要潜行才放。限制能放的地方：

- 按零件：图纸里 `plan.part("glass").build(false)`。整个物体：`body.buildable(false)`。
- 按区域：`plan.buildArea(中心和朝向, 宽, 长)`，自己的 +Y 朝外。划过区域的零件只有区域里能放，格子按区域对齐，不管碰撞盒什么样。
- 在 Blender 里划：加一个四个角的长方形平面，名字以 `BUILD_` 开头（法线朝外，不会画出来），然后 `plan.buildAreas("mypack:models/ship.glb")`。
- 感应区也能在 Blender 里划：名字以 `TRG_` 开头，`Colliders.triggers("mypack:models/ship.glb").get("door")` 拿到 `TRG_door` 的形状，交给 `Bodies.sensor`。插件和全部名字约定见 `tools/blender/README.md`。
- 方块、模型、地形互相插进去超过 0.08 格就放不下。脚本自己查用 `Bodies.free(level, 形状, 位置)`；脚本和活塞放的不拦。

床和重生锚能用：睡着跟着船走，死了在船现在的地方醒；人躺的方向只有四个，船斜着时取最近的。

### 撞击：声音和伤害在脚本里

核心只报告，表现都在默认开着的内置规则脚本 `core:BasicImpacts`（撞击声、碎屑、撞人掉血和撞飞，参数可调，可以关）。自己写一套也是订阅这两个：

```java
own(Bodies.IMPACT.on(h -> { … h.impulse() / h.body().mass() … }));   // 撞地、撞方块、撞另一个物体
own(Bodies.BLOW.on(b -> { … b.victim(), b.speed(), b.hard(), b.pinned() … }));   // 活的狠狠撞了一下：被撞、自己甩出去撞墙、被夹住
```

- `speed` 是迎着接触面的速度，`hard` 是碰到的东西多硬（石头 1，羊毛小一半，黏液块几乎 0），`pinned` 是另一边也顶着东西。站在上面、坐在里面跟着走的不算，摔落归原版。
- 要硬碰硬地砸一下用 `body.knock(位置, 冲量)`：推的和 `pushAt` 一样多，但时间很短，结构吃的力大得多，够狠就断。箭、弹幕、人掉下来都自动走这里。
- 推人、推东西按重量算：玩家体重是服务端设置「玩家体重」乘属性 `gdynworld:mass`，体重 100 就真的推得动大东西。站在急刹、急转的甲板上会打滑，服务端设置「脚下抓地」可调，0 是永远不滑；下船时带着船的速度。

只关心一个物体用 `body.onHit`。

### 错开几个 1/16 格的方块

玩家按住微调键（默认 V）放方块：紧贴点中的面，沿着面按 1/16 格跟准星走，差一两个 1/16 就和旁边的吸齐；同时按住潜行不吸，滚轮调离面多远。线框画出会放在哪，红的是放不下。不按键就是原版，点在错开的方块上会接着那一层放。

- 错开得一样、离得不远的是同一层。层里还是普通格子，红石、漏斗、箱子照原版跑；两层挨上了自动并成一层。错开不一样的互相不通红石。
- 一层是一个钉住的物体：不掉、推不动、挖断了也不分家，跟着存档，标签 `lordera:layer`。`/lordera physics clear` 不清它们。
- 脚本放：`Bodies.place(level, 角的坐标, 方块状态)`，按 1/16 取整，返回所在的那一片（没错开就放进世界，返回 null）。不查挡没挡着，要查先用 `Bodies.free`。
- 自己要一个钉住的东西：`Bodies.create(...).still()`。
- 会动的船上还不能微调。

### 模组方块在船上

准星、左中右键都走原版：射线打中船时，命中位置是真世界的，方块坐标是船上的，后面全是原版和模组自己的代码。

不逐个适配，在原版查坐标的几处统一换算，所以按坐标找方块实体、开界面、发包、放声音、生成实体的模组代码一般直接能用。打一条射线再写方块的，用命中的格子或者拿落点坐标取整都会写到船上（同一刻、落点 1.5 格以内）。

救不了的：不打射线、直接按真实坐标扫一片方块的（范围挖掘、磁铁找方块），它看到的是空气；自己存着真实坐标当身份用的、自带一套渲染的（机械动力的转动部件）、自己开区块加载的。

### 拿起来、放回去

```java
List<RigidBody> got = Bodies.lift(this, level, 格子们, b -> b.keep("mypack:block"));   // 不挨着的几堆各成一个
switch (Bodies.land(body)) { case DONE -> …; case TILTED -> 先扶正; case BLOCKED -> 有东西挡着; case MODEL -> 有模型零件; }
```

箱子里的东西、熔炉的进度都带着。基岩这种挖不动的、登记成建筑的自动跳过。**只动列出来的格子，核心永远不会自己把建筑变成物体。**

变成物体的那一刻看不出来：贴图的随机朝向、明暗、墙角的暗角都接着用，画面也不会空一拍。例子是 `demo/BlackHole.java`，一块块吸走地上的方块。

### 清理

`Bodies.clear(level)` 清掉会动的物体和软体（微调放的层、钉住的不动），`Damages.clear` 清裂纹，`Heat.clear` 清热和烧焦，客户端 `ClientEffects.clear()` 清粒子、放完就没的着色器特效和装饰碎块。清掉的找不回来。例子是 `demo/ClearWand.java`。

### 坐在上面的视角

坐进刚体的座位，第一人称跟着车转、左右歪；第三人称按物体大小拉远，对准它的中心，不被自己挡，仍然躲开地形。脚本不用管，玩家在客户端设置里能关、能调远近。

### 水、气室

- 水会托、会拦：轻的浮，空心的船按排开的水浮。船破了水从洞里慢慢灌进来，灌满就沉。水有多重是服务端设置「水」。
- `body.rooms()` 是方块围出来的房间，`body.room(位置)` 找这一点在哪间。每间有 `volume()`、`sealed()`、`water()`、`pump(几格)`（负的是抽水）。
- 气体：`room.fill(Gas.HOT_AIR, 几格)`、`vent`、`amount()`、`capacity()`。口朝下的存得住热气，口朝上的不行。自己的气写 `new Gas("mypack:hydrogen", 每格提起多重, 每秒漏几成)`。越高提得越少。
- 房间破了发 `Bodies.ROOM_OPENED`。热气球在 `demo/machines/HotAirBalloon.java`，烧气的零件是 `BurnerPart`。

### 空气：阻力、升力

- 所有刚体都有阻力。**一格厚的方块平板自己就是机翼**，升力看迎角：太陡会失速，越高空气越稀，不用写代码。浓度是服务端设置「空气」，0 是关掉；单个物体用 `body.drag(倍数)`。
- 模型零件和要转的舵面用 `Wing.add(this, body, 中心, 朝上, 朝前, 左右多长, 前后多宽)`，`deflect(弧度)` 偏转，`angle()`、`stalled()`、`force()` 读回来。
- 自己算桨叶、风车用 `Wing.foil(迎角, 长宽比)` 和 `Wing.air(level, y)`，力 = 系数 × 0.5 × 空气 × 速度² × 面积。
- 风：`Physics.wind(this, level, 范围, 位置 -> 速度)`，吹得动船、飞机、气球，不直接推人。
- 现成零件：`FlapPart`（真的会转的舵面，被打掉就不听使唤）、`PropellerPart`（真的在转的桨，推力按桨叶角度和转速算，机体受反扭）。整架飞机看 `demo/machines/Biplane.java`。

### 改力、读力

核心算好的力在加上去之前都会问一遍，脚本可以改、可以取消：

```java
own(Bodies.AIR_FORCE.on(f -> { if (f.body().tag().equals("mypack:ghost")) f.scale(0); }));   // WATER_FORCE 一样；set(力, 力矩) 整份换掉
own(Bodies.BREAKING.on(b -> { if (b.body().tag().startsWith("mypack:")) b.deny(); }));      // 连接、零件、方块要断了，拦下来
Physics.attach(body, (b, out) -> { out.force(在哪, 多大); out.torque(力矩); });              // 作用在一点上的力，会在结构里传、会把弱的地方压断
```

- `body.loads()` 是上一刻每一处受的力（接触、连接、空气、水、脚本推的），`body.lifts()` 是每一片翼面的升力和失速没有。读了才开始记，不读不花时间。
- `stress()`、`weakest()` 看哪里快断了。

### 拟真规则 `PhysicsRule`

压弯折断、裂纹、撞坏方块、撞坏地图、跳弹、战损烟火、撞飞倒地、发热、燃烧、气室、进阶空气、高空吸人、抗压不抗拉、磁力、引力源，都是服务端设置「拟真」里的单独开关，**默认全关**，三档预设一次改一批（撞坏地图只能单独开）。脚本问 `PhysicsRule.HEAT.on()`，小游戏里临时改 `PhysicsRule.STRESS.force(this, true)`（返回的句柄关掉就还原）。

- **裂纹 `Damages`**：每格 0～1，挖掘、爆炸、撞击、子弹记在同一处，船上的方块也算。`get / add / repair`，`fair(level, pos)` 问这一格让不让打坏（建筑、保护区不让），`WORN` 是变了的通知。
- **弹道 `Shots.fly(level, 从, 速度, 质量, 多粗, 多远, 谁)`**：按重量、速度、粗细算打穿、弹开还是停下，返回折线、剩下的速度和打中的每一处。不管生物，自己沿 `path` 查。
- **热 `Heat`**：`get / add / set`（摄氏度）、`charred` 烧焦几成、`material(this, 方块, 导热, 膨胀)`，通知 `BURNT`、`QUENCHED`。客户端用 `ClientPhysics.heat`。
- **房间 `AirRoom`** 开了气室规则后还有 `temperature / pressure / oxygen / fuel`、`heat(度)`、`pumpAir`。压力太大发 `Bodies.ROOM_BURST`。封住的热房间会像气球一样往上浮，这是真的物理。
- **蹭着** `Bodies.RUB` 每刻给哪里、多大功率，刮擦声和火星用它。
- **倒地** `Actions.knockdown(谁, 躺几刻, 往哪推)`，玩家、NPC、原版生物都行，起来接着做原来的事。画面挂 `Actions.DOWNED`。
- **爆炸** `Explosions` 加 `.power(4)` 就按原版那样被墙挡、按抗爆性打坏，任何爆炸（包括 TNT）都发 `Explosions.BLAST`。
- **风** `Physics.wind(this, level, () -> 范围, 位置 -> 速度)` 范围可以跟着东西动，`Physics.wind(level, 位置)` 读这里的风。
- **磁铁 `Magnets`**：`add(this, 世界或刚体, 位置, 磁矩, 多远)`，磁矩指着 N 极，长度是多强；返回的句柄能 `moment(…)` 通断电、反接。方块里用 `hold(level, pos, 磁矩, 多远, 几刻)`，在 `onTick` 里反复调，船上也管用。什么算铁看方块、物品、实体标签 `gdynworld:magnetic`，模型做的物体写 `Magnets.iron(body, 几块铁)`。推拉是相互的；力随距离掉得很快，超过四五格就很弱。
- **引力源 `Gravity`**：`add(this, 世界或刚体, 位置, 形状)`。`new Gravity.Well(几倍, 星球半径, 多远)` 往一点拉，负数往外推；`new Gravity.Zone(盒子, 方向)` 把盒子里的重力整个换掉，`(0, -1, 0)` 是平时，`Vec3.ZERO` 是失重，装在船上就跟着船转。方块用 `Gravity.hold(…)`，`Gravity.at(level, 位置)` 读这里的重力。只改力，人还是头朝上站着，不能绕着小行星走。

想看实物：`/lordera give @s lab:ruler`（还有别的 `lab:` 方块，见 `demo/lab/LabBlocks.java`；磁铁、电磁铁、引力核心、重力板见 `FieldBlocks.java`），发电机在机械箱里。

**客户端画在物体上**：服务端把 `body.syncId()` 发过去，客户端脚本用 `ClientPhysics.pose(编号, draw.partialTick())` 拿画面上的位置，`ClientPhysics.ray(从, 朝哪, 多远)` 看指着谁。`WorldDraw.tube(点们, 半径, 几边, 上, 方块贴图)` 画绳子、弹簧、铁轨，`xrayQuad` 隔着东西也看得见。`ClientInputs.onClick(c -> …)` 在原版处理之前拦鼠标键，返回 true 吃掉这一下，只该在拿着自己的物品时用。

**调试工具在创造附属里**（创造栏「领主纪元-物理调试」）：物理化工具、抓取手柄、调节器、轴承、弹簧、扭簧、绳子、滑轨、阻尼器、焊点、气球、推进器、陀螺仪、过山车轨道和车。全是脚本，在 `lordera_scripts/physics/`，照抄就行。拿着调节器，附近每一处受力都画成箭头，翅膀失速了是红的。

### 座位 `Seats`

`Seats.sit(谁, 刚体, 位置)` 让玩家、NPC、原版生物坐上去，走原版骑乘，潜行下来。`Seats.input(谁)` 读玩家的移动键：前后、左右、空格。

### 软的东西 `Softs`

布、旗子、蹦床、果冻都是它：一格格的点用弹性连线串起来，会盖在方块和刚体上，也会互相推、互相拉。

```java
SoftBody flag = Softs.cloth(this, level, 3, 2).at(pos).rotation(new Quaterniond().rotateX(Math.PI / 2))
        .look(Blocks.RED_WOOL.defaultBlockState()).spawn();
flag.pin(flag.edge(Direction.WEST), pole);   // 钉在刚体上；null 是钉在世界上
flag.wind(new Vec3(20, 0, 3));

SoftBody jelly = Softs.jelly(this, level, new Vec3(2, 2, 2)).at(pos).look(Blocks.SLIME_BLOCK.defaultBlockState()).spawn();
```

- **设置**：`gap` 点隔多远（越小越细越费，最多 1024 个点）、`mass` 整个多重、`softness` 多有弹性（布默认 0.0001，蹦床用 0.01）、`tear` 拉力多大会破、`friction`、`damping`、`gravityScale`、`keep(标签)` 跟着存档。
- **外观**：`look(方块)` 一格一张贴图，`look("包:路径")` 一张图铺满一面。
- **生物**：能托住、会弹起来、不摔伤，托着的时候跳得起来。弹起的速度最多是落下时的八成，轻轻落上去不弹。
- **推它**：`push`（这一刻的力）、`kick`（速度）、`wind`（一直刮，不存档）；`point(i)`、`nearest(位置)`、`stretch()`、`torn()` 用来读。
- **不做的**：软的和软的之间、自己和自己不碰；不能像方块一样挖。Sable 后端没有，先问 `Bodies.supports(level, Bodies.Feature.SOFT)`。
- **性能**：停下来就不算、不发。一直刮风的旗子不会停，别铺几十面。

### 装饰碎块 `Decor` 和布娃娃

只给人看的东西：碎片、弹壳、断肢。不挡路、不推人、不存档，服务端只发一句「这里冒出来一块」，物理在每个人自己的电脑上算，所以两个人看到的落点会有一点不同。要碰得到、推得动的用 `Bodies`。

```java
Decor.block(Blocks.BRICKS.defaultBlockState()).size(0.3).velocity(new Vec3(2, 6, 0), new Vec3(5, 0, 3)).spawn(level, pos);
Decor.item(new ItemStack(Items.BONE)).life(400).pile().spawn(level, pos);   // pile 的互相会碰，能堆起来
```

- **设置**：`size` / `shaped(形状)`、`mass`（比水轻的会浮）、`material(摩擦, 弹性)`、`gravity`、`life`（默认 200 刻）、`pile()`、`through()`（连方块也穿过去）。`Decor.model(模型, 形状)` 用 GLB。
- 会落在方块和船上，跟着船走，掉水里会漂。96 格以外的人收不到。
- **客户端脚本**用 `ClientDecor`：`spawn(Decor, 位姿, 画法)` 返回 `Piece`（位姿、推、去掉，`place` 是不再自己动、听你摆），`join` 用关节连两块，`blast` 炸开附近的，`limbs(生物)` 把任何原版画法的生物按模型拆成一节一节，盔甲和手里的东西跟着走。
- 每人在设置里定最多留多少块（「装饰物理数量」，默认 400，0 是关掉）。

**布娃娃**是默认开着的内置脚本 `core:BasicRagdolls`，全用上面这些写成：生物死后顺着最后那一下飞出去、瘫在地上。参数有击飞力度（世界脚本），留多久、关节多紧、最多几个、对谁生效（客户端脚本）。关掉它就是原版的倒下。用 GLB 模型的 NPC、末影龙拆不开，照原版倒。
谁死了、被谁打的，用 `Damage.KILLED.on(k -> ...)` 收（`victim`、`source`、`way` 推的方向）。

OP 命令 `/lordera physics` 看物体数和耗时（`worst` 是上次看过以后最慢的一刻，括号里是各阶段），`/lordera physics clear` 清掉刚体。
示例：`/lordera give @s demo:pillar`（石柱，放地上或放船上）；`/lordera give @s demo:machine_kit`（小轿车、转盘、齿轮组、升降台、秋千、投石机、飞行甲板、操作台、各种形状、蹦床、旗子、果冻、压弯的天平、热气球、飞机，在 `demo/machines/`）；`demo/PhysicsWand.java`：`/lordera give @s demo:physics_wand`，创造模式右键用，潜行右键换功能。

## 10. 工具类 `Gdyn` 和常用的东西

`Gdyn` 是专门给写脚本的人用的工具，常用操作一行搞定：

| 分组 | 方法 |
|---|---|
| `Gdyn.Buildings` | `all(level)`、`near(level, pos, 半径)`、`ofType(level, "gdynworld:warehouse")`、`ownedBy(npc)`、`nearestStorage(npc, 半径)`、`at(level, pos)`、`center(b)` |
| `Gdyn.Npcs` | `inArea(level, 中心, 半径)`、`sameSide(npc, 半径)`、`enemies(npc, 半径)`、`residentsOf(b)`（返回 `NpcData`，可以直接改住户） |
| `Gdyn.Items` | `count(物品栏, 物品)`、`put(物品栏, stack)`、`take(物品栏, 物品, 数量)`、`give(npc, stack)` |
| `Gdyn.Stocks` | `amount(建筑, Res)`、`put(建筑, Res, 数量)`、`take(建筑, Res, 数量)`：建筑的库存（物品、液体、电、自定义） |
| `Gdyn.World` | `faction(npc)`、`faction(level, b)`、`owners(level, 区块)`、`isMine(npc, 区块)`、`hostile(a, b)` |
| 其他 | `Gdyn.later(level, tick 数, () -> ...)` 延迟执行（返回 `Job`，可取消；跟着挂载走写 `own(Gdyn.later(...))`）；`Gdyn.say(npc, "hurt")` 让 NPC 说话；`Gdyn.fail(npc, "语言键")` 失败并说原因；`Gdyn.log("...")` 写日志 |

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
// 定义一个（比如在 onAttach 里；定义一次就会同步给所有玩家；重载时只清掉被换掉的脚本定义的，它会再定义）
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
- 行为树：节点以 `FAILURE` 结束、`failReason()` 返回语言键，分支结束时自动报。
- 技能、交互：判断返回 `Usable.disabled("语言键")`，那个语言键就是原因（见第 5 节「两步判断」）。

## 12. 给 LLM 的说明（让 AI 知道在干什么）

NPC 说的台词可以由 LLM 写。脚本告诉 AI「这是在干什么」，台词就会贴着这件事说：

- **技能**：在技能类里重写 `llm(owner, target)` 返回一句话。NPC 放这个技能时会喊一句，AI 照着这句说明写台词。没写就用技能的说明（`.desc`）。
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

- **自动重载**：保存任意脚本或语言文件后，大约 2 秒内自动重新编译加载。也可以手动 `/lordera scripts reload`。`/lordera scripts list` 列出脚本 ID、种类和技能数，标出未加载或有诊断信息的脚本。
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
  - 根节点的 `ownerCheck`、`Select.where`、`bars`、`residentRing` 会被经常调用（刷新按钮、菜单、界面），里面别做很重的事。比如别每次都遍历所有建筑，可以缓存一下。

## 15. 示例

原来 `examples/` 里的示例（`Regeneration`、`Medic`、`Courier`、`EnergyOutput`、`TrainingCamp`、`Empty`）、`custom/` 里的建筑脚本、
`effects/`（`PrismBeam`、`PullBeam` 等）和 `player/HeroSkills` 暂时移到了源码仓库的 `test/script-staging/`，不参与编译和加载；
按现在的接口改好后再迁回来。首次运行只生成 README 和语言文件。

## 脚本注册空位

在脚本里用 `static final` 声明。已分配的 ID 和槽位跟随世界存档，删掉脚本也不会把槽位转给另一个 ID。同一物品 ID 的原版类要在第一次声明时选定。从普通物品改为盔甲、弓或盾时，请用新 ID。`/lordera slots` 查看使用量。

| 声明 | 用法 |
|---|---|
| `ScriptAttribute.define("demo:crit_chance", 0.25).range(0, 1)` | `holder()` 交给原版属性修饰，`value(entity)` 读有效值，`base(entity, n)` 写基础值。属性名用 `attribute.name.demo.crit_chance`。 |
| `ScriptPotion.define("demo:bleed_potion").effect("BleedPotionDemo", 120, 0).brew(Potions.AWKWARD, Items.REDSTONE)` | 酿造台照常使用。`/lordera give @s demo:bleed_potion` 取一瓶。药水名用 `item.minecraft.potion.effect.demo.bleed_potion`，喷溅、滞留和药箭各用各的物品前缀。 |
| `ScriptTabs.define("demo:slot_demos").icon(Items.NETHER_STAR).items(Items.COMPASS)` | `stack(() -> ScriptItem.stackOf(id, 1))` 可加入其他静态声明的物品。默认标题键 `itemGroup.demo.slot_demos`。 |
| `ScriptStats.define("demo:slot_boss_kills")` | `award(player, n)` 增加原版统计，`stat()` 可取得对应条目。语言键 `stat.demo.slot_boss_kills`。 |
| `ScriptSounds.define("demo:slot_chime", "local:sounds/slot_demo_chime").subtitle("subtitles.demo.slot_chime")` | `holder()` 可交给原版放音。`/playsound` 补全的是注册表里的 `gdynworld:sound_slot_N`，开字幕可显示声明的字幕。外置音频为 `gdynworld/packs/<包>/assets/sounds/*.ogg`。 |

酿造表构造时注册一个读取当前绑定的配方适配器。增删脚本配方靠脚本重载，适配器不用依赖 `/reload` 重新创建酿造表。

专用物品仍用 `ScriptItem.define(...)`。`armor(material, ArmorItem.Type.HELMET)` 等用 `ScriptArmor.material(...)` 声明材质。`.layers("local:armor/ruby")` 读取 `gdynworld/packs/<包>/assets/armor/ruby_layer_1.png` 和 `ruby_layer_2.png`，也可引用 `minecraft:iron` 等内置穿戴贴图。已装备的盔甲在调整防御数值后可重新穿戴复核。

- `.bow(28, 1.15F)`、`.crossbow(32, 1.1F)` 沿用原版发射流程，可声明三张 `.useFrames(...)`，并用 `.onShoot(projectile -> ...)` 调整射出的原版投射物。
- `.shield()` 继承原版格挡逻辑，可用一张 `.useFrames(...)` 设置格挡外观。
- `.spawnEgg("minecraft:zombie", 0x305760, 0xB8FF90)` 使用原版生成流程。`.npcEgg("unsorted", "Guard", ...)` 在方块上按本世界已有的复制库记录生成 NPC。

运行目录的 `demo/slots/` 有按池划分的示例。它们的静态声明在重载后可用，暴击与首领统计示例需要先把对应脚本挂给实体。药水喝下时自动挂效果脚本。示例音频是合成的短铃声。

---

## 17. GLB 外置材质贴图与 0.3.3 新模型能力

### 17.1 `ScriptMaterial` 外置 PNG 贴图通道

`ScriptMaterial.Builder` 支持在挂载 GLB 模型时，用外置 PNG 覆盖模型的 5 张 PBR 贴图，无需把高分辨率贴图内嵌进 GLB（从而绕开 GLB 单文件体积限制，改贴图也不必重新导出 GLB）：

```java
ScriptMaterial mat = new ScriptMaterial.Builder()
        .albedo("mypack:textures/armor/atlas_base")          // 漫反射（sRGB）
        .normal("mypack:textures/armor/atlas_normal")        // 法线贴图
        .metallicRoughness("mypack:textures/armor/atlas_orm")// glTF 打包：G=粗糙度，B=金属度
        .occlusion("mypack:textures/armor/atlas_ao")         // 环境光遮蔽（AO）
        .emissionMap("mypack:textures/armor/atlas_emis")     // 自发光遮罩
        .emissive(1.2)                                       // 自发光强度（0~64）
        .build();
```

- **放置路径与资源 ID**：PNG 放在 `<游戏目录或存档>/gdynworld/packs/<包ID>/assets/<相对路径>.png`，脚本里用 `<包ID>:<相对路径>` 引用（不写 `.png` 后缀，单张 PNG ≤ 4 MiB、分辨率 ≤ 2048×2048）。
- **热重载与联机同步**：走引擎内置的 `AssetSync` 索引。单人/本机改完 PNG 会自动检测并刷新；联机时由服务端自动按需分片下发给客户端，OP 可用 `op_sync` 推送包内 `assets/`。
- **glTF 扩展说明**：当前 GLB 解析器支持 `KHR_materials_emissive_strength`，暂不解析 `KHR_materials_anisotropy`、`KHR_materials_clearcoat`、`KHR_materials_iridescence`。

### 17.2 `GlbAnimation`（客户端动画控制与观察）

在客户端脚本 `init()` 中按 `ScriptModel.id` 注册，随脚本热重载自动撤销：

```java
GlbAnimation.register("mypack:suit_body", (entity, out) -> {
    double v = out.speed(); // 水平位移速度（格/秒）
    if (v > 0.15) out.loop("run", Math.min(2.0, v / 4.3));
    else out.loop("idle", 1.0);
    out.followHead("head_bone", 0.85, 0.75);      // 节点叠加头部偏航/俯仰（权重可为负）
    out.rotateNode("cape_root", 10, 0, 0);        // 叠加局部 Z·Y·X 旋转（度，每次采样最多 32 次）
});
```

- 常用方法：`speed()`、`yaw()`、`pitch()`、`rate(mul)`、`loop(clip, rate)`、`once(clip, rate, eventId)`（同编号只播一次，播完自动回基础循环）、`hold(clip, rate, eventId)`（播到末帧保持）、`cancel()`、`followHead(node, yawW, pitchW)`、`rotateNode(node, rx, ry, rz)`、`wrist(rx, ry, rz)`（手掌挂件局部旋转）。
- 观察回调：`GlbAnimation.observe(id, (entity, sample) -> ...)` 可读取当前主视图实际采样（`clip / seconds / duration / rate / looping / sequence / time`），渲染回调里只记状态，世界修改放到 `tick()`。
- 动画标记：`GlbAnimation.events(id, (entity, clip, event) -> ...)`。在 Blender 的动作里打标记（落脚、开火），用 `tools/blender` 的插件导出，播到那一帧就回调一次。变速、暂停、跳帧、跨圈、远近换档都不会多也不会少，在客户端刻里调，可以直接放声音和粒子。只管表现，伤害在服务端算。
- 远近三档共用一份播放进度，换档时动作不会跳；三档的节点名要一样。

### 17.3 `GlbEquipment`（第三人称手持物品与披风绑定）

在客户端脚本 `init()` 中把原版第三人称左右手物品或披风绑定到 GLB 的指定骨骼/节点（`Slot.RIGHT_HAND`、`Slot.LEFT_HAND`、`Slot.CAPE`）：

```java
GlbEquipment.bind("mypack:suit_body", GlbEquipment.Slot.RIGHT_HAND, "hand_r_socket",
        0.0, 0.0, 0.0,   // 局部偏移（格）
        0.0, 0.0, 0.0,   // Z·Y·X 旋转（度）
        1.0);            // 缩放
// 当自定义替代模型已绘制时，隐藏匹配的右手原版物品：
GlbEquipment.hideItemWhenMounted("mypack:suit_sword", GlbEquipment.Slot.RIGHT_HAND,
        stack -> "lordera:my_sword".equals(ScriptItem.idOf(stack)));
```

### 17.4 `GlbArmPose`（第三人称玩家肩关节姿态）

在客户端脚本 `init()` 中按挂件 ID 注册，仅当该挂件已挂载到玩家时在原版 `PlayerModel.setupAnim` 后按权重混合肩关节角度（不影响第一人称手臂）：

```java
GlbArmPose.register("mypack:suit_body", (player, side, out) -> {
    if (side == HumanoidArm.RIGHT) {
        out.rotation(-85 + out.pitch(), out.yaw(), 0, 1.0); // 欧拉角（度），weight 0~1
    }
});
```

### 17.5 `RenderHooks.HAND_APPEARANCE`（第一人称自定义 GLB 手臂）

通过 `RenderHooks.HAND_APPEARANCE.on(armFrame -> ...)` 可替换第一人称手臂为 GLB 模型（`HandAppearance(ScriptModel model, Pose pose, boolean keepItem)`），或返回 `HandAppearance.HIDE_ARM` / `HandAppearance.HIDE_ALL` 隐藏原版手臂；返回 `Optional.empty()` 则保持原版（地图与望远镜仍由原版处理）。
