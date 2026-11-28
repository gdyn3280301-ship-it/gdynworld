# GdynWorld 脚本

这个文件夹（`<游戏目录>/gdynworld/scripts/`）里的 `.java` 文件就是脚本。服务端启动时会编译它们；之后只要你保存修改，大约 2 秒内会自动重新加载（也可以用 `/gdyn scripts reload`）。编译出错会写进日志，并发给在线的管理员，游戏不会崩溃。

## 用 IntelliJ 写（有自动补全）

用 IntelliJ IDEA 直接「打开」这个文件夹即可。游戏每次启动都会在这里重新生成 `scripts.iml` 和 `.idea/`，依赖就是当前运行的游戏的所有 jar。第一次打开时，如果提示选择 SDK，选 Java 21。

## 最简单的脚本

```java
package mine;                                  // 包名随意，和文件夹对应即可

import com.gaodynasty.gdynworld.api.script.Effect;
import com.gaodynasty.gdynworld.api.script.NpcScript;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;

public class Hello extends NpcScript {        // 脚本名 = 类名 "Hello"
    @Effect(interval = 200)                    // 被动技能 "wave"：每 10 秒一次
    public void wave(GdynNpc npc) {
        npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
    }
}
```

保存后，拿 **脚本法杖**（创造物品栏，管理员可用）右键一个 NPC，在左边点 `Hello` 加到右边，点「保存」。

## 规则

- **继承决定挂到哪**：`NpcScript` 挂 NPC，`BuildingScript` 挂建筑类型（这种建筑都会运行它）。
- **脚本名就是类名**，不能重名。
- **事件就是重写方法**：`onAttach` `onDetach` `onTick` `onHurt` `onDeath` `onKill`（NPC）；`onAttach` `onDetach` `onTick` `onWorking` `onBroken` `onResidentEnter` `onResidentLeave`（建筑）。没重写的方法永远不会被调用，所以空脚本挂多少个都没有开销。
- **`onTick` 每 tick 都调用**，定时的事尽量用带 `interval` 的被动技能。
- **同一个脚本可以给一个 NPC 挂多次**，每次都是独立的一份（字段各算各的）。

## 技能 `@Effect`

- **写在方法上**：技能 id 是方法名。方法只有一个参数（NPC 脚本是 `GdynNpc`，建筑脚本是 `BuildingInstance`）。
- **写在内部类上**：类继承 `Skill<GdynNpc>`（或 `Skill<BuildingInstance>`），技能 id 是类名。重写 `cast`（做什么）、`canCast`（硬性条件，比如血量低于 10）、`reason`（不能放时显示的语言键）。在脚本里用 `skill(类名.class)` 拿到它，比如击杀后调用 `resetCooldown()`。
- 参数：`interval`（>0 是被动技能，每隔多少 tick 触发一次；0 是主动技能，显示成按钮）、`cooldown`（冷却 tick）、`mana`（法力消耗）、`when`（方法形式的条件方法名）、`reason`（方法形式不满足条件时的语言键）。
- **多选单位施法**（同星际争霸 2）：按钮角上显示「能放的/选中的」；按一下，所有能放的单位都放，不能放的跳过。

## 文字（不要写死在代码里）

所有显示的文字写在 `lang/zh_cn.json`、`lang/en_us.json` 等文件里，服务端会同步给玩家：

- `script.<脚本名>`：脚本名称
- `effect.<脚本名>.<技能id>`：技能名称
- `effect.<脚本名>.<技能id>.desc`：技能说明
- 其他自定义键（比如 `reason` 用的）随意命名

## 示例

`examples/` 里有三个示例：`Regeneration`（NPC：被动自愈 + 主动技能「背水一战」+ 击杀重置冷却）、`EnergyOutput`（建筑：运作时定时往仓库放红石）、`Empty`（空脚本）。这些文件只在缺失时才会重新生成，你可以随便改。
