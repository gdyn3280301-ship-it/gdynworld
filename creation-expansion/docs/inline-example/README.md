# 内联富文本交接

核心模组在 [`com.gaodynasty.gdynworld.api.render`](../../../src/main/java/com/gaodynasty/gdynworld/api/render) 提供 `InlineText`、`InlineLayout` 和 `InlineView`。仅安装核心时也可以自行注册语法、绘制和悬停行为。

创造附属随包提供[内置脚本 InlineMarkers](../../src/main/resources/lordera_scripts/InlineMarkers.java)。其中 `ItemTags`、`IconTags` 和 `Escapes` 是三个独立的客户端脚本，各自持有注册作用域。无需复制脚本。进入世界后使用 `/lordera_creation richtext`，也可以在命令后面输入一行内容。

```text
/lordera_creation richtext [item:wheat] + [item:minecraft:apple*12] [icon:minecraft:textures/item/diamond.png] [[item:bread]]
```

省略命名空间时使用 `minecraft`。物品数量接受正整数，超过 32 位有符号整数范围、空物品、缺失资源、非法 ID 和未知标记保留原文。图标使用资源包内独立 PNG 的完整资源 ID，包含文件扩展名。转义 `[[` 和 `]]` 分别表示一个左右方括号。未注册的标记保留原文。

## 另写一种标记

在客户端脚本中声明一个实例字段。引擎会将 `Scope` 作为 `ClientPart` 绑定，并在卸载时关闭。附属自行创建的作用域由附属在停用时调用 `close()`。所有操作在客户端主线程执行。

```java
private final InlineText.Scope tags = new InlineText.Scope();
private record Swatch(int color) {}

@Override public void init() {
    tags.parser("[swatch:", "]", body -> body.matches("[0-9a-fA-F]{6}")
            ? new Swatch(0xff000000 | Integer.parseInt(body, 16)) : null);
    tags.renderer(Swatch.class, (value, gui, font, x, y, w, h) ->
            gui.fill(x, y, x + w, y + h, value.color()));
}
```

- 解析器收到去掉前后缀的正文。返回 `InlineText.Text` 插入纯文本，返回自定义值产生占位节点，返回 null 或抛出运行时异常则保留原文。优先匹配最长前缀，不递归解析正文。
- 绘制器按值的实际类分发，默认占一个行高。实现 `Renderer.width` 可改宽度，返回非正数或缺少绘制器时按原文排版。实现 `hover` 可自定义悬停行为。节点值由注册者维护，缓存期间请视为只读。
- 每次注册返回可单独关闭的句柄。同前缀或同类型由仍有效的第一份注册处理，撤销后下一份接手。不同脚本建议使用各自的前缀和节点类。
- `InlineText.parse` 返回不可修改的片段列表。注册变化和资源重载会清空解析与布局缓存。外部数据改变且影响尺寸时调用 `InlineText.invalidate()`。不要把旧布局跨重载保存在脚本字段里。

在屏幕的绘制方法里使用同一次测量结果。单位为 GUI 像素，鼠标坐标与绘制原点在同一坐标系。物品和图标整块换行，单个节点比可用宽度还大时保留其实际宽度。

```java
var layout = InlineView.layout(message.getString(), font, availableWidth, 16);
// layout.width() 和 layout.height() 可用于父容器排版
InlineView.draw(layout, gui, font, x, y, 0xffffffff);
// 其他控件绘制完毕后，且鼠标在可见裁剪区内时调用
InlineView.hover(layout, gui, font, x, y, mouseX, mouseY);
```

## 验收

从仓库根目录先运行 `./gradlew.bat jar` 更新附属的本体依赖，再运行 `./gradlew.bat -p creation-expansion -I checks/inline.gradle runClient`。测试单独使用 `creation-expansion/build/inline-smoke`，启动后自动退出。检查内置脚本编译、解析缓存、混排换行、转义与错误回退、热区边界、物品 Tooltip 事件、冲突注册和脚本关闭。

本轮已通过本体编译、创造附属 `check` 和独立客户端测试。客户端只加载内置脚本，日志显示 12 个客户端脚本、0 个错误、0 份远端源码。测试捕获到数量为 12 的苹果原版 Tooltip，单独关闭物品脚本后图标仍生效，再次启用可恢复物品节点。

### 待游戏内人工验证

- 切换中英文、GUI 缩放和窄窗口，观察两行交界、数量角标、图标清晰度和文字基线。
- 在背包界面之外用预览命令测试物品高级提示，确认鼠标离开立即消失，单纯图标无物品提示。
- 预览保持开启时热改或停用示例，确认旧热区消失，其他自定义标记仍生效。重新启用后确认没有重复 Tooltip。
- 用资源包替换或移除自定义 PNG，按 F3+T 确认尺寸重新测量及缺失资源回退。
