# 脚本协程与启动缓存

[文档索引](INDEX.md) · 开始开发 · 用法

先跑通挂起、返回值与取消，再看并发任务和缓存。示例依赖运行时脚本编译器。

相关文档　[协程与响应式框架的设计沿革](COROUTINE-DESIGN.md)

以下代码供运行时脚本编译器使用。它会把带注解的方法改写成状态机。普通附属 JAR 直接用 javac 编译不会得到这个改写。

```java
import com.gaodynasty.gdynworld.api.script.*;
import net.minecraft.server.level.ServerLevel;

public final class Gate {
    private final Cell<Boolean> ready = new Cell<>("demo:ready", false);
    private final Signal<String> stop = new Signal<>("demo:stop");
    private final Signal<String> start = new Signal<>("demo:start");

    @Coroutine int prepare() {
        Boolean ok = Co.waitUntil(ready, Boolean.TRUE::equals, 40);
        if (ok == null) return 0;
        Co.sleep(2);
        return 1;
    }

    @Coroutine void run() {
        Task<Integer> work = Co.async(this::prepare);
        Co.First first = Co.awaitAny(60, start, stop);
        if (!first.is(start)) return; // 超时或 stop，尚未完成的 work 随父任务取消
        int count = Co.await(work);
        if (count > 0) Co.sleep(10);
    }

    CoScope bind(ServerLevel level) {
        CoScope group = Coroutines.scope(level);
        group.once("gate", this::run);
        return group;
    }
}
```

在所属主线程调用 bind。保存返回的组，脚本实例可用 own(group) 托管，或在卸载时 close。通过 ready.set(true) 和 start.emit("go") 驱动示例。同一个组里 once 复用正在执行的任务，replace 取消旧任务再启动。新建组会创建独立的键空间。

- 顺序调用可以直接写 `int count = prepare();`，跨脚本类和基类的方法也要标 @Coroutine。支持 `base() + prepare()` 和 `view.set(prepare())`，恢复时不会重复计算前半段。构造器参数中的挂起请先赋给局部变量，再调用 new。持久任务的中间值也必须可存档。
- 子任务在同一调度线程运行到首次等待。launchChild 启动无返回值任务，awaitAll 等一组 Job。withTimeout(40, this::run) 到期取消子任务并返回 false。不能打断一个从不挂起的循环。
- 时间单位为刻。waitUntil 的条件版超时返回 false，Cell 版返回 null。awaitAny 用 timedOut() 区分实际收到 null 的情况。信号只接收订阅后的事件。
- Task.pause()/resume() 控制任务及子任务。Co.own(resource) 在任务结束时按注册逆序关闭资源。Cell.map 和 computed 在最后一个观察者离开时断开上游，changes() 仍按刻合并。
- 临时任务树、组合等待、运行时资源不做存档。服务端静态方法在 sleep 或 nextTick 挂起时可原地更换执行帧，保留原 Task、等待期限和暂停状态。失效的脚本宿主、临时资源和嵌套调用栈仍会取消。客户端仍在脚本替换时取消。
- 需要跨版本恢复时，可在静态入口写 `@Coroutine(persist=true, checkpoints={"depart","arrive"})`。名称按方法中挂起点的字节码顺序排列，每处一个，不能重名。增删挂起点时同步增删名称，保留原有语义。只有名称、挂起调用签名、方法描述符、持久化选项和存活变量槽位类型一致时才匹配。不要交换同类型变量的语义。未命名时按整个方法形状匹配。
- OP 执行 /lordera coroutines 查看等待最久的 20 个服务端任务。Coroutines.active() 和 ClientCoroutines.active() 返回各自的活跃快照。listenerCounts() 按脚本源文件统计 Signal 订阅。启动参数 -Dlordera.profileCoroutines=true 在 JVM 支持时附带线程分配字节，-1 表示不可用。耗时和分配量包含同步启动的子调用，不能累加当作整服总量。

## 1　独立任务与来源诊断

在普通服务端回调中可以用 `Task<Integer> t = Coroutines.async(level, this::prepare);`，也可绑定实体或脚本实例。客户端用 `ClientCoroutines.async(owner, this::prepare)`。完成前通过 `pause()`、`resume()` 和 `cancel()` 控制。在协程内部需要子任务随父任务一起结束时用 `Co.async`。传入的方法引用要直接指向返回目标值的协程方法。

任务组只在本组内按键去重，不进入存档。顶层带返回值的任务在实现被热替换时取消，避免旧句柄错误地读出成功结果。单独使用稳定键的持久任务继续按原有规则恢复。

`Coroutines.usage()` 与 `ClientCoroutines.usage()` 按 `包ID:源码相对路径` 分组，包含活跃任务、Signal 监听器数量、推进次数、任务累计耗时和可选分配量。只在需要诊断时取快照。已结束的任务不计入，普通回调使用下方的限时采集。

### 查找慢回调

OP 输入 `/lordera scriptprofile start`，在 15 秒内复现问题。用 `/lordera scriptprofile report` 结束采集，查看累计耗时最高的 20 组。按脚本来源、回调种类和名称分组，保留前 2048 个不同组合，其余并入星号行。

脚本可在所属线程调用 `ScriptProfile.start(15)`、`snapshot()` 和 `stop()`。同线程再次开始会替换旧样本。服务端命令看不到客户端线程的数据。采集覆盖 @Update、Signal、ClientEvents、反射组件方法及脚本改写链。环绕调用的耗时包含通过 next 运行的下游逻辑，前置和后置只计自身。未包含脚本直接注册到 NeoForge 总线的事件以及所有渲染阶段。分配量不可用时命令显示横线。

专项用例在 `examples/physics/tests/runtime/CoroutineTest.java`，包含 waits、values、lifecycle 和 profile。运行时请避免同时手动开启脚本性能采集。

## 2　服务端脚本包资源

`ScriptPacks.source(getClass())` 取当前类定义时的源文件 ID，内部类和 lambda 沿用宿主来源。资源解析在服务端注册阶段调用，资源清单发布后才能查询 indexed。包重载后重新解析。

```java
var file = ScriptPacks.asset(getClass(), "shared:tools/wrench.png");
file.ifPresent(id -> {
    boolean inManifest = ScriptPacks.indexed(getClass(), id);
    // 此处 id 带扩展名。传给自动补 .png 的材质接口前去掉扩展名。
});
```

本包引用可省略包 ID。跨外置包需要声明依赖，提供方若配置 exports，应包含 `assets/tools/wrench.png` 或相应的通配范围。assetAccess 可区分缺包、未声明依赖、未导出、仅服务端和允许访问。api 方法用于按类的二进制全名查询外置包导出规则。这些是注册时查询工具，不改变旧资源接口的读取逻辑，也不检查客户端是否已完成下载。

## 3　原版和 NeoForge 游戏事件

服务端规则脚本在 `onAttach` 登记，客户端脚本在 `init` 登记。两端的 `listen` 都跟随实例释放。以下方法放在 RuleScript 子类中。

```java
@Override public void onAttach(net.minecraft.server.MinecraftServer server) {
    listen(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent.class, event -> {
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
            // 在这里读事件，或根据脚本自己的规则同步调用 event.setCanceled(true)。
        }
    });
}
```

- 自选总线优先级时用 `own(VanillaEvents.on(type, EventPriority.HIGH, false, handler))`。第三个参数决定是否接收已取消的事件。取消事件须在同步回调中进行，并且事件本身须允许取消。
- `VanillaEvents.once(type, handler)` 只收一次。可用 `own(...)` 在实例提前卸载时撤销。手动 close 可重复调用。
- `var events = VanillaEvents.stream(type);` 可以复用，首个订阅接入总线，最后一个退出后解注册。同一流的 `events.on(10, handler)` 数字越大越早执行。不同流之间按 NeoForge 总线优先级排序。
- 协程可写 `var next = Co.await(events, 100);`。超时返回 null。异步恢复时事件已分发，适合等待和观察。跨刻保存数据时优先用 `events.map(...)` 同步提取不可变值。
- 只处理登记线程上同步分发的 NeoForge 游戏总线事件。单人游戏中客户端不会收到服务端线程的事件。模组注册总线、异步事件和客户端脚本加载前的启动界面需要单独的接入方式。
- 可参考内置 `FallingTrees` 与 `examples/physics/tests/runtime/VanillaEventsTest.java`。脚本改动后检查是否重复触发，切换世界后确认旧监听器不再收到事件。

## 4　冷启动缓存

完整编译批次按改写后源码、脚本标识、文件名、模组和编译环境取键。游戏目录 .lordera-cache 下分客户端和服务端保存。命中省掉脚本编译和协程改写，扫描、依赖检查、类加载和初始化仍会运行。局部热重载沿用增量编译。用 -Dlordera.noScriptCache=true 关闭。缓存属于本机可执行文件，不要从第三方复制。

## 5　待运行验收

1. 同一环境连续启动两次，核对 Script bytecode hit 日志，分别记录读缓存耗时和完整脚本启动耗时。修改依赖类和包导出规则，确认旧实现不会继续生效。破坏缓存副本后应回退重编。
2. 覆盖直接嵌套、继承、基本类型返回、异常与 finally。检查同刻事件与超时仅恢复一次，暂停再恢复不丢事件，取消后监听数回落。
3. 重载等待中的脚本，核对无关组继续运行，旧任务不再被 Future 或信号唤醒。检查简单持久任务存读档。
