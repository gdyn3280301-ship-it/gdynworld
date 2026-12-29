# 测试执行与交接

[文档索引](INDEX.md) · 测试、性能与排查 · 参考

查测试交接、运行环境和结果汇报。旧任务列表不能替代当前验收范围。

相关文档　[核心封口与验收](CORE-CLOSURE.md)

原始记录　2026-12-25

**本页导航**

- [1　执行约束](#sec-1)
- [2　历史已测项目](#sec-2)
- [3　第一轮　自动测试](#sec-3)
- [4　第二轮　性能采样](#sec-4)
- [5　第三轮：要人点的](#sec-5)
- [6　结果怎么写](#sec-6)
- [7　出了意外](#sec-7)

你负责跑测试、看图、记结果。**不要改核心代码（`src/main/java`），不要提交，不要动用户的存档和正在开的游戏。** Claude 同时在改核心，发现问题写进结果文件，由 Claude 来修。

<a id="sec-1"></a>

## 1　执行约束

1. 所有命令在仓库根目录跑，用 PowerShell。开工先设一次：

   ```powershell
   $env:LORDERA_NO_COMPILE = "1"
   ```

   这样只用已经编好的那份代码，不会把 Claude 改了一半的编进去。
2. 工具说明在 [AI-TESTING.md](AI-TESTING.md)。测试脚本在 `run/gdynworld/packs/local/tests/`。
3. 这台笔记本 16 GB 内存、核显，**一次只跑一条命令**。带 `--view` 的会占一个客户端，按正常游戏速度走，`--view` 不写名字会被拦下，别去绕。
4. 先看插没插电，没插电就停下问用户：

   ```powershell
   (Get-CimInstance -Namespace root/wmi BatteryStatus).PowerOnline
   ```

5. 只关自己开的：命令后面加 `--close`。`--stop --force` 会关掉别人正在用的，不要用。
6. 没过的先单独加 `--times 5` 重跑一次，写清 5 次里过了几次。「偶尔不过」和「每次都不过」是两种问题。
7. 有截图的要**真的打开图看**，光写「通过」不算。
8. 不要为了让测试通过去改数值、放宽范围。觉得测试本身写错了，写明理由，不要直接改。

<a id="sec-2"></a>

## 2　历史已测项目

连击伤害、闲置物体收起来、隐藏世界、传送门全部、无感物理化、推方块、骑乘、撞击、甲板、换贴图不重载；离线检查 `inheritCheck clientSyncCheck coroutineCheck modelCheck apiCheck`。

<a id="sec-3"></a>

## 3　第一轮　自动测试

| 编号 | 命令 | 看什么 |
|---|---|---|
| A1 | `python test/run.py --close` | 服务端全套。列出每一条没过的 |
| A2 | `python test/run.py --guest --close` | 联机：另一个客户端从网络连进来 |
| A3 | `python test/run.py SettingsTest,NoticeTest,UiTest,WorldPanelTest --view --close` | 每页截图：有没有没翻译的键、字叠在一起、按钮出界 |
| A4 | `python test/run.py CreationUiTest,ProfileToolsTest,SoundEditorTest --view --addon --packs creation-expansion/test/packs --close` | 创造附属的界面，重点看文件页 |
| A5 | `python test/run.py CelestialTest,RenderTest,LightTest,GlowTest,CullTest --view --close` | 光影和灯光：黑块、闪烁、影子断开、该看见的没画出来 |
| A6 | `python test/run.py FarTest,TerrainTest,DropTest,ItemsTest,ModelsTest --view --close` | 远景、地形、掉落物、模型 |
| A7 | `python test/run.py LayerTest,LayerHandTest,WearTest,CrashTest,LabTest --view --close` | 1/16 错位、裂纹、撞碎、实验方块 |
| A8 | `python test/run.py HeatTest.smothers --times 10 --close` | 已知时好时坏，记下 10 次过几次、没过时的数值 |

<a id="sec-4"></a>

## 4　第二轮　性能采样

**跑之前让用户问一下 Claude 是不是在编译**，编译会把数字带偏。跑的时候别开别的程序。

| 编号 | 命令 | 看什么 |
|---|---|---|
| B1 | `python test/run.py BenchTest --bench --view --close` | 自动和基准 `base` 比。基准里 `bodies` 每帧中位 1.54 毫秒、每刻中位 1.60 毫秒 |
| B2 | `python test/run.py BenchTest --profile --view --close` | 火焰图。客户端、服务端各抄最费时的前 10 个方法和百分比 |
| B3 | `python test/run.py SoakTest --profile --close` | 乱撞长测的火焰图，同上。这张决定下一步优化什么 |

不要加 `--save`，会盖掉基准。

<a id="sec-5"></a>

## 5　第三轮：要人点的

这些自动测试盖不到，要开真的游戏。**先征得用户同意再开**，用新建的世界，不进用户的存档。每条做完截一张图。

1. **F3+T。** 世界里放着外置 GLB、脚本物品、船，开着远景和天穹光影，按 F3+T。应该没有全屏画面，照常能走动，换上去只停一下。船、模型、远景、光影都还在。
2. **主菜单里换资源包**，再进世界。这时走原版的全屏画面是正常的，进去以后东西要齐。
3. **切两个存档**，来回各进一次。脚本物品的贴图不能串，不该每次都重新加载。
4. **专用服务器。** 客户端连进去，改一个 `client_scripts` 里的文件再 `/lordera scripts reload`，客户端要跟着变。再试 `/lordera scripts delivery` 和 `/lordera scripts resend`。
5. **消息小窗。** 编译、上传时消息出现在右上角，不进聊天栏；按 F9 能看到全部。
6. **传送门手感。** 创造附属的传送门道具：潜行加滚轮改大小，疾跑加滚轮转，左键换轮廓。走过去不能闪一下；隔着门放、挖、开箱子。
7. **清除法杖。** `/lordera give @s demo:clear_wand`，右键全清，潜行右键只清指着的。

<a id="sec-6"></a>

## 6　结果怎么写

写到 `docs/TEST-RESULTS.md`，每条一行，没过的在下面单独写一段：

```
| 编号 | 结果 | 说明 |
| A1 | 212/214 | HeatTest.smothers 5 次过 3 次；XxxTest.yyy 5 次全不过 |

### XxxTest.yyy
- 命令：
- 哪一项没过，实际是多少，要求是多少：（原样抄）
- 5 次过几次：
- 结果目录：build/test-slots/…/results/…/…
- 图上看到什么：
- 日志里相关的报错：（只贴第一处，十行以内）
```

没跑的写「没跑」和原因。猜的原因要标明是猜的。

<a id="sec-7"></a>

## 7　出了意外

- 「没有匹配的测试」「脚本报错」：可能 Claude 正在改那个测试，过几分钟再跑。
- 测试进程起不来（退出码 2）：把 `python test/run.py --log` 的输出写进结果，跳到下一条。
- 游戏崩溃、卡住超过两分钟：记下在跑哪一条，附上崩溃报告的路径。
