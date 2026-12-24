# AI 调试和测试

状态：**已实现（2026-12-23）。** Claude、GPT、用户都用同一套。

目标：AI 改完脚本，几秒内知道对不对；不对时拿到的信息够直接定位；能看见画面。

## 1. 一条命令

```
python test/run.py                     # 全部
python test/run.py CarTest             # 名字里带 CarTest 的，逗号隔开写几个；可以写到方法、到 [数值]
python test/run.py --changed           # 改过的脚本影响到的，加上上次没过的
python test/run.py CarTest --view      # 同时拍照，用不显示窗口的测试客户端跑
python test/run.py CreationUiTest --view --addon --packs creation-expansion/test/packs   # 带上创造附属，测它的界面
python test/run.py --guest             # 只跑联机的：再开一个客户端，从网络连进来
python test/run.py CarTest --times 10  # 每条连跑 10 遍，抓时好时坏的
python test/run.py --list / --stop     # 只列名字 / 关掉测试进程
```

`-v` 通过的也列出每一项，`--json` 原样打印结果，`--restart` 强制重启。退出码：0 全过，1 有没过的或脚本编译报错，2 测试进程没起来。

- 测试服没开就开，开着直接用，闲 20 分钟自己退出。核心 Java 或 `build.gradle` 改过会自动编译、重启；只改脚本是热重载。
- 直接读仓库里的 `run/gdynworld/packs/`，不写它。世界、配置、日志都在 `build/test-server/`、`build/test-client/`，不碰用户的存档。
- 实测（用户的笔记本）：开服约 30 秒；改完脚本到出结果，单条约 1.5 秒；现有 12 条全跑约 17 秒。拍照的测试客户端开起来约 40 秒，按正常速度走，一条约 10～20 秒。

没过时直接写出差多少：

```
没过  local/machines/MachinesTest.turntable  80 刻  degrees per second = 2.583, expected 45 ± 3
    ✗ degrees per second = 2.583  （要 45 ± 3）
    spin peak 45.47 at tick 29
    详情 build/test-server/results/…/local_machines_MachinesTest.turntable
```

详情目录：`trace.csv`（跟踪的东西每刻的数）、`log.txt`（这条测试期间的日志）、图片。上一级的 `result.json` 是全部数值。保留最近 30 次。

## 2. 写测试

放 `packs/<包>/tests/**.java`，继承 `ScriptTest`。普通游戏不编译、不加载。例子：`run/gdynworld/packs/local/tests/machines/`，接口说明见脚本手册「给脚本写测试」。

- 每条测试一块全新的场地，造的东西结束后撤掉，坐标用 `t.at(x, y, z)`。
- 随机种子、节拍、场地的浮点舍入都固定，同一条测试每次结果一样。结果会飘说明代码里有不确定的东西，值得查。
- 测试期间核心打了 ERROR 日志也算没过（`@Test(allowErrors = true)` 除外）。
- 测试玩家是服务端玩家，没有客户端：能骑乘、按键、点击、拿东西，也会被船带着走。要测准星、真的鼠标点击、客户端界面，用 `t.eye()`、`t.press(...)`、`t.pick(...)`、`t.screens()`、`t.sounds()`，只在 `--view` 时有。要打开界面、点按钮用 `t.client(() -> …)`（在客户端线程上做完才往下走），`t.screenShot("名字")` 拍当前界面。例子：`packs/local/tests/ui/` 和 `creation-expansion/test/packs/creation-ui/`。
- 测试进程不自动重载改过的脚本文件；测试里自己写了脚本文件要调 `ScriptRuntime.reload(server)`。新 NPC 要过一刻才装上脚本。
- `t.reopen()` 相当于退出重进，测存档用。

创造附属的内置脚本也能测：测试进程会把 `creation-expansion/src/main/resources/lordera_scripts/physics` 当成一个装着的模组带上（系统属性 `lordera.extraScripts=模组ID=目录`，在 `build.gradle` 里），测试里直接用它的类。附属自己的语言文件不在里面，拍出来的界面显示键名是正常的。要测附属的 Java 部分就加 `--addon`（只和 `--view` 一起用）：真的把附属的 JAR 装进测试客户端。

## 3. 看画面

测试里写 `t.shot("名字", 目标, 距离)` 拍一张，`t.film("名字", 每几刻, 几张, 从, 到)` 连拍拼成一张大图，`t.overlay(true)` 叠加碰撞箱、连接线（绿）和速度箭头（黄）。不带 `--view` 跑时自动跳过，不影响结果。

## 4. 联机

`@Test(guests = 1)` 的测试只在 `--guest` 时跑。远程客户端是另一个不显示窗口的进程，走真的网络连接，可以加延迟和抖动；它每刻把自己画面里的位置报回来，测试直接拿服务端和它看到的作比较。写法见 `packs/local/tests/multi/MultiTest.java`。

**乱撞**：`packs/local/tests/soak/SoakTest.java` 每个种子随机做 500 件事（造、炸、拆、连、瞬移、改方块、重读存档），每步检查没有非数、没有飞走、没有残留、日志没有报错。改了物理核心就多加几个种子跑一遍，带 `--view` 能同时查客户端。同一个种子每次不完全一样，它是用来找毛病的，不是用来复现的。

## 5. 用户正在玩的时候

创造附属的 MCP 多了四个工具，沿用原来的开关和令牌。截图、查看、记录只对本机单人存档有效。

| 工具 | 作用 |
|---|---|
| `lordera_screenshot` | 截当前画面，返回图片。`mark=true` 取用户最近标记的问题 |
| `lordera_inspect` | 准星指着的，或 `id`（UUID）指定的：NPC 的任务树和最近决策、刚体的速度和连接受力、脚本和参数 |
| `lordera_trace` | 从现在起逐刻记一个东西，最多 200 刻，返回 CSV。游戏暂停时不能用 |
| `lordera_test` | 跑上面的 `test/run.py`，只有从源码工程启动的游戏有 |

**标记问题**（默认 F8，可改键）：存下截图、准星指着的东西、身边 16 格内最近 10 秒的位置和速度，放在 `gdynworld/marks/<时间>/`，留最近 50 次。用户只要说「看我刚标的」。

## 6. 不做的

- 不让 AI 用鼠标键盘操作用户正在玩的窗口。
- 不替代实机手感。
- 联机双客户端测试没做。
- 带耗时门槛的性能测试仍单独跑（`test/physics/run.sh`）。
- 带 Sable、机械动力的测试仍走 `test/sable/smoke.gradle`。
