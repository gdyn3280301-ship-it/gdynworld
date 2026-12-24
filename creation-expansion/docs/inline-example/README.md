# 内联标记

写在普通文字里的 `[名字:值 参数=值]`。核心（[`api/render`](../../../src/main/java/com/gaodynasty/gdynworld/api/render) 的 `InlineText`、`InlineView`）只管解析、转义、嵌套和排版，**每个标记是什么意思由脚本登记**。自有界面库的文字都认它，不想认写 `.plain()`。

游戏里试：

```text
/lordera_creation richtext [b]粗[/b] [item:wheat] [button:demo]按钮[/button]
```

## 语法

| 写法 | 意思 |
|---|---|
| `[item:wheat]` | 单个标记，值写在冒号后 |
| `[bar:0.6 color=#5FBF8A width=60]` | 后面可以跟参数 |
| `[b]字[/b]`、`[b]字[/]` | 成对的，可以嵌套；`[/]` 关最近的一个 |
| `[tip:"小麦 [item:wheat]"]字[/tip]` | 值里有空格或方括号就加引号，引号里的引号写 `\"` |
| `[[` | 一个左方括号 |
| `[raw]…[/raw]` | 里面全部原样 |

没登记的、写错的、没关上的，按原文显示。拼进别人写的字用 `InlineText.escape(...)`。

## 自带的标记

内置脚本 [`InlineMarkers`](../../src/main/resources/lordera_scripts/markup/InlineMarkers.java)，每一条都是普通规则，可以照抄，同名的后登记的生效。

- 样子：`b` `i` `u` `s` `color` `size` `grad` `rainbow` `wave`
- 能点能停的：`button` `link` `copy` `tip` `key` `lang`
- 图：`item`（`[item:apple*12]` 带数量）、`icon`（完整的 PNG 路径）、`bar`

## 写自己的

客户端脚本里放一个 `Scope` 字段，脚本停用时自动撤掉。

```java
private final InlineText.Scope tags = new InlineText.Scope();

@Override public void init() {
    tags.pair("danger", (tag, look) -> look.color(0xFFFF5555).bold(true));        // [danger]字[/danger]
    tags.macro("coins", tag -> "[item:gold_nugget] " + tag.value());               // [coins:20] 换成别的标记
    tags.icon("dot", tag -> at -> at.gui().fill(4, 4, 12, 12, 0xFF6C9EF8));        // [dot] 自己画，一个行高见方
    tags.action("shop.buy", tag -> buy(tag.get("id", "")));                        // [button:shop.buy id=3]买[/button]
}
```

规则返回 null 或抛异常就按原文显示。界面里的按钮也可以写在那段文字自己的 `onAction` 上，不用全局登记。

## 不用界面库，自己画

```java
var layout = InlineView.layout(text, font, 宽度, 16);
InlineView.draw(layout, gui, x, y, 0xFFFFFFFF, mouseX, mouseY);
InlineView.hover(layout, gui, font, x, y, mouseX, mouseY);          // 提示
InlineView.click(layout, 鼠标X - x, 鼠标Y - y, null);                // 点到按钮返回 true
```

## 检查

解析器：`./gradlew.bat uikitCheck`。真规则和画面：`python test/run.py CreationUiTest --view --addon --packs creation-expansion/test/packs`。
