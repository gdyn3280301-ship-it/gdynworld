# 脚本接口与验收

[文档索引](INDEX.md) · 开始开发 · 源码待验

按事件、方块、容器、维度和界面查接口。联机验证要让两端使用同一套注册内容。

相关文档　[核心通用接口的原始需求](CORE-HOOKS-ROADMAP.md)

本文记录源码实现。尚未编译、启动游戏或验证联机。内容描述包和注册表空位有变化，客户端与服务端须同时更新并重启。请使用隔离测试世界。

## 1　事件订阅

在脚本挂载时调用 `listen(事件类.class, 回调)`，也可以用 `own(VanillaEvents.on(...))` 指定原生优先级和是否接收已取消事件。仅转发 NeoForge 游戏总线上的事件。回调同步执行，跨线程事件会跳过。取消和改返回值需要在回调内完成。订阅随脚本卸载释放，提前关闭用 `close()`。

## 2　方块表面和形状

将句柄声明在脚本类的静态字段中。坐标以像素为单位，原始正面朝北。

```java
static final ScriptBlock RAMP = ScriptBlock.define("demo:ramp")
    .camouflage().facing().convex(
        new Vec3(0,0,0), new Vec3(16,0,0),
        new Vec3(0,0,16), new Vec3(16,0,16),
        new Vec3(0,16,16), new Vec3(16,16,16));
static final ScriptBlock PANEL = ScriptBlock.define("demo:panel").chiseled();
```

服务端主线程在已放好的斜坡调用 `ScriptBlock.setCamo(level, pos, state)`，传 null 清除。伪装只改外观，不运行材料的方块逻辑。按面取首个渲染层的代表纹理和染色，复杂多层、动态材质和特殊方块实体渲染不能完整复刻。建议为句柄配置自己的基础贴图，供未伪装状态和物品栏使用。

凸包接入原版射线和按轴移动、内置物理地形和载具刚体。原版布尔运算和只接受盒子的调用方仍使用 16³ 掩码。凸包、手写盒组、雕刻三选一。

```java
Chisel.edit(level, pos, e -> {
    e.fill(0,0,0,16,16,16, Blocks.STONE.defaultBlockState());
    e.fill(3,3,0,13,13,16, null);
});
```

首次编辑从空白开始。格子坐标 0 到 15，范围上限不包含在内，顺序为 X、Y、Z。每块最多 256 种非空气材料。用 `bit` 读取，`setBit` 单改，`edit` 批量一次提交。清空后仍有选取框，碰撞为空。`reset` 恢复未雕刻状态。载具质量以宿主方块重量乘实心体积比例计算，沿用求解器的最小质量限制。

## 3　容器和管道

```java
static final ScriptBlock MACHINE = ScriptBlock.define("demo:machine")
    .inventory(3).tank(8000).energy(16000)
    .sides(ScriptBlock.Port.ITEMS, Direction.UP, Direction.DOWN)
    .onUse((state, level, pos, player, hit) ->
        player instanceof ServerPlayer sp && ScriptMenu.open(sp, level, pos, state.getBlock().getName())
            ? InteractionResult.SUCCESS : InteractionResult.PASS);
```

物品 1 到 6 行，每行 9 格。流体用 mB，能量用 FE。默认六面开放，`sides` 指定所在空间的固定方向，内部无方向访问保留。首次创建存储时确定容量和面配置，已有存储随档保留。权限由脚本在打开前判断。`ScriptMenu.open` 也接受原版 Container。菜单复用原版箱子布局和操作，客户端用 `own(ClientScreens.slots(菜单过滤器, 绘制回调))` 取得槽位及屏幕坐标，可画角标，不能重排服务端槽位。

## 4　世界和界面

在 RuleScript.onAttach 中注册生成规则。生成回调运行在区块工作线程，不能访问玩家、修改全局脚本状态或跨回调保存 Region。

```java
WorldGeneration.decorate(this, "demo:ore", Level.OVERWORLD,
    WorldGeneration.Stage.AFTER_FEATURES, region -> {
        if (region.inBiomeTag(8, 32, 8, "minecraft:is_overworld"))
            region.configured("minecraft:ore_coal", 8, 32, 8);
    });
```

X/Z 是区块内坐标，Y 为绝对高度。可通过 `get/set/top/random` 操作区域。`configured` 直接放置配置地物，`place` 运行放置修饰器和原版群系检查。地物本身可能延伸到邻区块。生成回调受服务端 `scriptDecoration` 开关控制。只影响新生成区域。`WorldGeneration.spawns(owner, dimension, biomeTag, type, weight, min, max)` 追加自然刷怪候选，仍遵守分类上限和原版刷怪检查。

`ScriptDimension.define(id).type("minecraft:overworld").generator((server, template) -> ...)` 可选择已注册维度类型和生成器。高度、天空、光照等来自维度类型，海平面取决于生成器。不能热改已加载世界的类型或生成器。`unload()` 只接受本系统创建且没有玩家的维度，刻末复核、保存并卸载，保留磁盘数据。

主菜单脚本继承 `MenuScript`，放在本地游戏目录 `gdynworld/menu_scripts/` 或模组资源根 `lordera_menu_scripts/`。首次标题界面调用 init 和 opening，之后有 tick、render、close。登录后释放，远端脚本不参与启动菜单。首次标题页替换用 opening 返回 Screen。进入世界后在 ClientScript 中按需 own 下列订阅。

- `ClientScreens.replace` 替换指定类型的界面，`view` 将 View 包装为 Screen。
- `init` 添加控件，窗口调整后会再次调用。
- `render` 在原版绘制前执行，返回 true 取消本次原版绘制。`overlay` 在绘制后叠加。

## 5　体态、第一人称和独立生物

- 服务端主线程用 `BodySizes.pose(this, entity, 0.6f, 0.8f, 0.65f)` 临时指定宽、高、眼高，单位为格。返回句柄随脚本释放，最后写入者生效。长期手动控制用 `set/reset`。尺寸覆盖对各姿势均生效，原版直接预测其他 Pose 的尺寸查询仍可能返回默认值。
- `BodySizes.scale(entity, factor)` 使用原版缩放属性，传 1 移除脚本倍率。指定绝对碰撞尺寸后模型仍可缩放。状态不跨存档保留。
- `own(ClientHands.draw(InteractionHand.MAIN_HAND, event -> ...))` 接入第一人称，返回 true 替换该手和物品，false 保留原版。副手单独注册。
- 静态字段 `ScriptEntity.define("demo:walker").category(MobCategory.CREATURE).size(0.8f,1.4f).script("demo:walker_ai")`。可加 `.name(翻译键)` 和 `.model(ScriptModel实例)`。双语键由脚本包提供。绑定后调用 `type()`、`spawn(serverLevel, feet)` 或 `egg()`。刷怪蛋复用原版物品和实体数据组件。模型未挂上时使用原版僵尸外观。
- CREATURE、MONSTER、MISC 各默认 8 个独立空位。类别属于存档契约，不要修改已用 ID 的类别。分类不会自动添加攻击或寻路目标，行为由 MobScript 实现。

## 6　验收顺序

1. 编译核心和游戏脚本。先用独立服务端检查类加载、注册时序、登录同步和重载订阅次数。
2. 四朝向斜坡测试选取、上下坡和刚体接触。固定世界和移动载具各雕一个贯通孔，核对穿孔、质量、清空与重登。
3. 测漏斗和管道方向、Shift 快移、拆机掉落、载具移动时保持菜单和离开后关闭。
4. 用隔离世界核对固定种子生成、开关、刷怪、有人拒绝卸载与空维度重开。检查首次标题、登录退出、窗口缩放、叠绘及订阅清理。
5. 两客户端互看体态、恢复、双手接管。核对刷怪蛋、旧实体读档、追踪范围重入、模型和挂载热替换。
