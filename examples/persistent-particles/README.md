# 跨帧 GPU 粒子 · 双向涡流

需要包含 `api.render.GpuStream.samples`、`GpuStream.mesh`、`GpuStream.texture`、`stream_depth.glsl`、`stream_history.glsl`、`stream_light.glsl` 和 `stream_scene.glsl` 的 0.3.1 本体。仅客户端运行，默认不改变原版画面。

1. 将 [PersistentParticles.java](client_scripts/PersistentParticles.java) 放入实例的 `gdynworld/client_scripts/`。
2. 将 [FxRibbon.java](client_scripts/visuals/FxRibbon.java)、[FxMaterial.java](client_scripts/visuals/FxMaterial.java)、[FxEvents.java](client_scripts/visuals/FxEvents.java)、[FxFields.java](client_scripts/visuals/FxFields.java) 和共享组件 [EffectTrack.java](../scene-sequence/client_scripts/visuals/EffectTrack.java) 放入 `gdynworld/client_scripts/visuals/`。已有最新版时只保留一份。
3. 可选。把 [render_lab_sprites.png](../render-selftest/assets/textures/fx/render_lab_sprites.png) 放入 `gdynworld/assets/textures/fx/`。消亡粒子按从左到右、从上到下的顺序播放四帧，未安装时仍显示光点。主粒子和碰撞火花沿屏幕速度方向拉长。
4. 启用自定义渲染并关闭外部光影。载入脚本后主手拿荧光墨囊，按一下潜行键。对准五格内的地面、墙壁或液面，涡流在命中面外侧 1.1 格生成。没有命中时生成在视线前方五格。走进涡流，观察身边的光点被推开并随移动方向偏转。每两秒切换风向并向外扩散一圈扰动，旧速度逐渐被抵消。再按一次结束，最长十秒。
5. 想验证持久状态，可以把 `Control.x` 对应的风力改为前两秒有力，之后为零。粒子会惯性滑行，受阻力影响逐步减速。改完脚本重新加载，旧演出会被回收。

## 改写算法

三个 GLSL 150 片段写在外部 Java 脚本的文本块中，随脚本重载。核心提供版本声明和入口，不要重复写 `#version` 或 `main`。

| 函数 | 可用输入和职责 |
|---|---|
| `void update(inout vec4 a, inout vec4 b)` | 每条记录初始全零。输入 `gl_VertexID`、`Time`、`Dt` 和 `Control`。修改后的 a、b 留给下一个模拟步。本例用 a 存局部位置和年龄，用 b 存速度和寿命。 |
| `void point(vec4 a, vec4 b)` | 根据记录写入 `gl_Position`、`gl_PointSize` 和 `Tint`。使用 `ViewProjection * vec4(Origin + a.xyz, 1)`。Origin 已经减去相机坐标。Control 是脚本每帧传入的四个值。 |
| `vec4 shade(vec4 tint, vec2 uv)` | uv 为点精灵内的坐标，返回非预乘 RGBA。深度测试开启，不写深度。 |

`GpuStream.create` 仅创建句柄。第一次可绘制时才编译着色器和分配缓冲。只在客户端渲染线程使用，调用 `clip.onStop(stream::close)` 登记释放。传入从零开始的游戏秒数，同一模拟步重复绘制不会改变状态。新一轮演出用新句柄。

## 边界

- 普通流每条记录有两个 vec4，双缓冲合计 64 字节。启用历史读取后多一个 vec4，双缓冲合计 96 字节。最多同时分配 8 组，每组 1 到 16384 条记录。画质预算缩减绘制数量，模拟仍更新全部记录以保留连续性。
- 每秒固定 60 步，每次绘制最多追赶 4 步。长卡顿会略过积压时间。适合视觉效果，不能作为服务端物理依据。
- 自定义渲染关闭、光影包接管、主目标不兼容或 Transform Feedback 第 0 号绑定被占用时跳过。示例按完整碰撞方块逐轴反弹，液体按本地方块的液面高度判断。记录之间不互相访问。
- 简单循环光点和附近完整方块顶面反弹仍可用 `FxSwarm`。历史丝带继续使用 `FxTrail`。这两种效果不依赖此示例。

## 环境采样

在更新代码中加入下面这行。该导入只对更新阶段生效，没有导入的状态流不会主动采样环境。

```glsl
#moj_import <gdynworld:stream_environment.glsl>
```

传入相对 stream.draw 原点的格坐标，如示例使用的 a.xyz。

| 表达式 | 含义 |
|---|---|
| worldCell(p).known | 位于缓存内且区块已加载、没有超出世界高度。未知格的其他值为零。 |
| worldCell(p).solid | 碰撞形状占满整格。玻璃可以为真，台阶和半砖通常为假。 |
| worldCell(p).opaque | 完整碰撞方块同时满足原版 isSolidRender。 |
| worldCell(p).medium | 格内流体分类。MEDIUM_NONE、MEDIUM_WATER、MEDIUM_LAVA 或 MEDIUM_OTHER。水和熔岩按标签归类。 |
| worldCell(p).height | 液面距格底高度，按 0 到 1 量化为 8 位。不模拟倾斜的渲染水面。 |
| mediumAt(p) | 只在采样点低于液面时返回格内流体分类，其他情况返回 MEDIUM_NONE。含水方块还需结合 solid 判断。 |

以原点所在格为基准，X 和 Z 偏移为 -4 到 +3，Y 为 -3 到 +2。缓存按原点格与点光、swarm 共享，最多保留 64 处，每 4 个游戏刻按需更新。每个环境快照的附加数据为 768 字节，原点在同一格内移动时只更新其局部偏移。不会主动加载区块。

示例在未知格回收粒子。落到实心地面或撞墙时反转对应轴的速度，保留 62%。入水后加强阻力并上浮，入熔岩后结束当前粒子的寿命。以上规则均在外部 UPDATE 中，可自行替换。逐轴检测只适合每步位移远小于一格的效果，高速运动需另做线段检测。

实机验证时分别对准平地、水池和熔岩池。也可在涡流范围内放置和拆除完整方块，检查刷新后的反弹。

## 实体与组合力场

`FxFields` 是外部脚本提供的力场库。创建时传入与 `stream.draw` 相同的世界原点。脚本先用 `FxFields.GLSL + UPDATE` 拼接更新代码，再在 GLSL 中调用 `b.xyz += Dt * fieldForce(a.xyz);`。若采用其他状态布局，请传入相对原点的位置，并把加速度作用于自己的速度变量。

下面的组合让光点围绕竖轴旋转，向中心聚拢，并响应玩家经过。可以直接替换示例中创建 fields 和注册 timeline.during 的部分。

```java
var fields = new FxFields(center);
clip.timeline.during(0, 10, t -> {
    fields.clear();
    fields.radial(center, 3, -2);
    fields.vortex(center, 3, new net.minecraft.world.phys.Vec3(0, 1, 0), 4);
    fields.wakes(mc.level, 5, 8, e -> e instanceof net.minecraft.world.entity.player.Player);
    fields.upload(stream);
});
```

| 方法 | 用法 |
|---|---|
| radial | 正强度向外推，负强度向内拉，球形范围边缘平滑衰减。 |
| vortex | 传入旋转轴和有符号强度。反转轴或强度可以反转方向。 |
| pulse | 传入外半径、壳厚和强度，作用于球壳。随时间增大半径得到扩散波。 |
| add | 自定义定向加速度、径向强度、旋转轴向量和球壳厚度。厚度为零时覆盖球体内部。 |
| wakes | 每次调用在指定范围内查询最多 48 个候选生物，按距原点的距离排序。默认示例取前 8 个，排除旁观、隐身、死亡实体，单刻移动超过两格时跳过。筛选函数可进一步限定目标。 |

所有力只影响客户端粒子，不改变实体运动。实体以包围盒中心附近的球形区域近似，静止时轻微排开光点，移动时再叠加定向扰动。示例按游戏刻更新输入，按 GPU 模拟步累计加速度。多个力场直接相加。每组占三个 vec4，每条流最多 16 组。手动添加时可通过返回值或 remaining() 检查容量。必须在 clear() 后重新 upload，即使本刻没有实体，否则上一份输入会被保留。

若要实现不同的力模型，可直接用 `stream.inputs(float数组, 向量数)`。更新着色器通过 `StreamSize` 和 `StreamData[i]` 读取最多 48 个 vec4。核心只负责向量传输，不解释字段含义。

## 可见表面碰撞和软粒子

在 UPDATE 或 SHADE 代码中按需单独加一行。两段可以独立选择，不使用深度的流无需为此复制画面深度。

```glsl
#moj_import <gdynworld:stream_depth.glsl>
```

**UPDATE** 中的 `streamSurface(position, reach, hit, normal)` 查询主相机可见的深度表面。position 是粒子完成本步移动后相对发射器原点的位置，reach 是允许的最大搜索距离，单位为格。成功时 hit 为同坐标系的表面点，normal 是面向相机的单位法线。返回 false 时不要读取输出。屏幕外、天空、贴近屏幕边缘、表面前方、超过搜索距离或无法可靠估计法线时跳过。

示例先按完整方块处理运动，再检查粒子是否由表面前方穿到后方。只有朝向表面运动的粒子会反弹。将 `1.55` 改为 `1.0` 可以消除法向速度，保留切向滑动。也可以在脚本里改成熄灭或吸附。屏幕空间只能查询当前视角最前方写入深度的表面，调转视角会改变可查询的范围。高速粒子可能跨过细小物体。不要用它判断服务端碰撞。

**SHADE** 中的 `streamGap()` 返回当前像素沿视线到表面的有符号距离。示例用 `tint.a *= smoothstep(0.0, .09, streamGap());` 让接触处变透明，间隔达到 0.09 格后恢复原始透明度。增加第二个参数可以拓宽过渡区。天空和缺少可用深度时返回较大正数，保持原有透明度。

**实机观察**。让光点扫过不透明的台阶边缘或已写入深度的模型，横向移动观察接触处，再把视角转开。透明玻璃、水面和其他没有写入深度的材质不保证参与这项检测。独立的方块与液体采样仍会生效。

## 事件和子发射器

拿荧光墨囊在地面上触发涡流。观察光点刚出现时一对青色微光向两侧散开，较强碰撞产生金色火花，寿命结束时产生紫色余辉。子粒子独立运动，不再触发下一代。

`FxEvents` 由外部脚本实现。创建流时将主粒子数乘以 3，更新代码拼入 `FxEvents.UPDATE`，顶点代码拼入 `FxEvents.POINT`。主粒子排在前面，后面每两条记录对应一个主粒子。更新一开始调用 `if (updateChild(a,b)) return;`，顶点函数一开始调用 `if (drawChild(a,b)) return;`。主粒子的 b.w 存正寿命，子粒子的 b.w 用负值区分事件，零代表空闲。

每次模拟步每条记录能发一个 vec4 信号。在更新函数中用 `signalEvent(BIRTH, vec3(0))`、`signalEvent(IMPACT, impulse)` 或 `signalEvent(EXPIRE, vec3(0))` 触发。撞击向量应非零，方向指向表面外。消亡优先于碰撞，碰撞优先于出生，多次碰撞取最强的一次。下一步子粒子从父记录读取信号、位置与速度。新事件覆盖同一父粒子的上一对子粒子。示例共 1536 个主粒子、3072 个子槽，状态缓冲合计 432 KiB，空闲槽仍参与更新。低画质下可能只画出部分子粒子。

编写自己的信号约定时，在更新 GLSL 中单独导入 `#moj_import <gdynworld:stream_history.glsl>`。用 `StreamSignal = vec4(...);` 写当前记录的信号，用 `previousSignal(i)`、`previousA(i)`、`previousB(i)` 读上一个固定模拟步的记录。信号每步自动清零。索引从 0 到 `streamCount()-1`，越界读取返回零。同一帧补算多个模拟步时信号仍逐步传递。需要历史读取的流才启用额外存储。这些信号只用于客户端 GPU 效果，不会触发服务端游戏事件。

## 调整粒子材质

在点顶点函数设好位置和尺寸后调用 `sprite(速度, 曝光秒数, 播放进度)`。曝光为零时保持直立，进度为负时使用光点，0 到 1 从第一帧过渡到末帧。片元函数调用 `spriteColor(uv, ivec2(列数,行数))`，行列均须为正整数，图集各格等大。示例用半像素内缩和第零级纹理避免相邻格串色。拉伸受设备点尺寸上限约束。

## 光照与热浪

- 白天、夜间和火把旁各触发一次。主粒子随环境变亮变暗，碰撞火花保持自发光。调整 `FxMaterial.particleLight` 的第二个参数，0 表示使用脚本的环境光配色，1 表示全亮，大于 1 可输出高亮值。效果不会改变世界亮度。
- 对准纹理清晰的墙面，观察紫色消亡粒子内背景的短暂偏移。移到墙角时，前景遮住偏移采样点会取消折射。没有场景颜色或深度时保留粒子本色。屏幕外的物体无法参与折射。
- `FxMaterial.HEAT` 已导入颜色和深度接口。如果只需要柔和交界，移除 HEAT 和调用 heatHaze 的分支，给 SHADE 补回 `#moj_import <gdynworld:stream_depth.glsl>` 即可省去颜色复制。

## 切换为立体水晶

主手拿荧光墨囊，副手拿紫水晶碎片，按一下潜行键。正在播放时先按一次结束，再按一次启动。空副手时仍使用光点。水晶模式无须 PNG。绕到侧面观察切面旋转、碰撞和消亡，尝试贴近墙面检查遮挡。

`FxMaterial.crystal()` 创建八个三角形的静态模板。192 个主粒子和 384 个子槽共享这一个模板，顶点代码 CRYSTAL 读取每个实例的位置、年龄和速度记录，按编号和时间旋转。FACET 用屏幕导数计算切面法线。可以替换模板和这两段 GLSL，保留原有力场及碰撞逻辑。此示例为实心水晶，切换为透明材质时需要关闭深度写入并自行处理混合顺序。

## 切换为 GPU 光带

主手拿荧光墨囊，副手拿羽毛，按一次潜行启动。切换副手后需重新触发。靠近墙面观察碰撞拐弯，等待风向反转，检查旧轨迹能否平滑淡出。观察粒子重生时是否出现跨越涡流的直线。

`FxRibbon.create(192 * 3, 16, simulation)` 让 576 个记录各自保留 16 个位置，覆盖最近 0.25 秒。额外历史缓冲占 432 KiB。涡流的原点固定，历史坐标相对这个原点。若原点跟着玩家移动，整条光带也会跟随。

- 在 PersistentParticles 里调整采样步数以改变长度，每相邻两个采样点使用两个三角形。
- 在 FxRibbon 中调整 width 控制屏幕半宽，调整 connected 控制断开距离。示例中相邻位置相距至少半格、年龄重置或粒子类型改变时会断开。
- 自定义模拟要相应调整年龄与寿命判断。这里主粒子用秒计龄，子粒子用归一化进度，约定与 FxEvents 一致。
