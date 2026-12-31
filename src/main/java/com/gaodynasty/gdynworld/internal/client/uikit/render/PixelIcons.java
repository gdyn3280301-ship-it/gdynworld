package com.gaodynasty.gdynworld.internal.client.uikit.render;


import java.util.Map;

/** 全部 GdynWorld像素艺术图标，在一个地方。一个字符 =一个像素，'.' = 透明。 */
public final class PixelIcons {
    private static final Map<Character, Integer> PALETTE = Map.of(
            '#', 0xFFC7C7CC, // 光灰线工作
            'a', 0xFF64B5FF, // 重音蓝色
            'r', 0xFFFF453A, // 红色
            'o', 0xFFFF9F0A, // 橙色( 橙色)
            'w', 0xFFF2F2F7, // 白色
            'g', 0xFFAEAEB2, // 灰色
            'b', 0xFF0A84FF, // 蓝色
            'n', 0xFFC69C6D  // 皮革褐色
    );

    /** 上下面的视图：一个向地网直向下的箭头。 */
    public static final PixelIcon TOP_DOWN = new PixelIcon(PALETTE,
            ".....a.....",
            ".....a.....",
            "...aaaaa...",
            "....aaa....",
            ".....a.....",
            "...........",
            "###########",
            "#....#....#",
            "#....#....#",
            "###########");

    /** 单位窗口图标由两个人形组成。 */
    public static final PixelIcon UNITS = new PixelIcon(PALETTE,
            "..#.....#..",
            ".###...###.",
            "..#.....#..",
            ".###...###.",
            "#####.#####",
            "#####.#####",
            ".#.#...#.#.",
            ".#.#...#.#.");

    /** 物品栏窗口：一个箱子。 */
    public static final PixelIcon INVENTORY = new PixelIcon(PALETTE,
            "###########",
            "#.........#",
            "#.........#",
            "#####a#####",
            "#....a....#",
            "#.........#",
            "#.........#",
            "###########");

    /** 医疗保健。 */
    public static final PixelIcon HEART = new PixelIcon(PALETTE,
            ".rr.rr.",
            "rrrrrrr",
            "rrrrrrr",
            ".rrrrr.",
            "..rrr..",
            "...r...");

    /** 金心（吸收，金苹果这类）。 */
    public static final PixelIcon GOLD_HEART = new PixelIcon(java.util.Map.of('y', 0xFFFFD23F),
            ".yy.yy.",
            "yyyyyyy",
            "yyyyyyy",
            ".yyyyy.",
            "..yyy..",
            "...y...");

    /** 饥饿：一个鼓棒。 */
    public static final PixelIcon FOOD = new PixelIcon(PALETTE,
            "....oo.",
            "...oooo",
            "..ooooo",
            ".ooooo.",
            "..ooo..",
            ".w.....",
            "w......");

    /** 道德：一个标志。 */
    public static final PixelIcon MORALE = new PixelIcon(PALETTE,
            "gbbbb..",
            "gbbbbb.",
            "gbbbb..",
            "g......",
            "g......",
            "g......");

    /** 一个剑。 */
    public static final PixelIcon ATTACK = new PixelIcon(PALETTE,
            "........##",
            ".......#w#",
            "......#w#.",
            ".....#w#..",
            "r...#w#...",
            ".r.#w#....",
            "..rr#.....",
            "..rr......",
            ".n..r.....",
            "n.........");

    /** 保持位置：一个盾牌。 */
    public static final PixelIcon HOLD = new PixelIcon(PALETTE,
            "#########",
            "#aaaaaaa#",
            "#aaawaaa#",
            "#aawwwaa#",
            "#aaawaaa#",
            ".#aaaaa#.",
            "..#aaa#..",
            "...###...");

    /** 吃：一个苹果。 */
    public static final PixelIcon EAT = new PixelIcon(PALETTE,
            ".....n...",
            "....n.oo.",
            "..rr.rr..",
            ".rrrrrrr.",
            "rrwrrrrrr",
            "rwrrrrrrr",
            "rrrrrrrrr",
            ".rrrrrrr.",
            "..rr.rr..");

    /** 区块视图图标使用网格。 */
    public static final PixelIcon CHUNKS = new PixelIcon(PALETTE,
            "#####.#####",
            "#...#.#aaa#",
            "#...#.#aaa#",
            "#####.#####",
            "...........",
            "#####.#####",
            "#ooo#.#...#",
            "#ooo#.#...#",
            "#####.#####");

    /** 一个滴滴。 */
    public static final PixelIcon MANA = new PixelIcon(Map.of('p', 0xFFB07CFF, 'w', 0xFFF2F2F7),
            "...p...",
            "..ppp..",
            ".ppwpp.",
            ".pwppp.",
            ".ppppp.",
            "..ppp..");

    /** 背包。 */
    public static final PixelIcon BACKPACK = new PixelIcon(PALETTE,
            "..nnn..",
            ".n...n.",
            "nnnnnnn",
            "n.....n",
            "n.nnn.n",
            "n.....n",
            "nnnnnnn");

    /** 一个箭头。 */
    public static final PixelIcon MOVE = new PixelIcon(PALETTE,
            "....#....",
            "....##...",
            "#######..",
            "########.",
            "#######..",
            "....##...",
            "....#....");

    /** 掘地令：一种。 */
    public static final PixelIcon DIG = new PixelIcon(PALETTE,
            ".#######.",
            "##..#..##",
            "#...#...#",
            "....#....",
            "....#....",
            "....#....",
            "....#....");

    /** 快速建筑：砖墙。 */
    public static final PixelIcon BUILD = new PixelIcon(PALETTE,
            "ooo.ooo.oo",
            "..........",
            "o.ooo.ooo.",
            "..........",
            "ooo.ooo.oo",
            "..........",
            "o.ooo.ooo.");

    /** 建筑图标是一座小屋。 */
    public static final PixelIcon BUILDINGS = new PixelIcon(PALETTE,
            ".....#.....",
            "...##a##...",
            ".##aaaaa##.",
            "##.......##",
            ".#.......#.",
            ".#.##.##.#.",
            ".#.##.##.#.",
            ".#.......#.",
            ".#########.");

    /** 单位细节：一个"i". */
    public static final PixelIcon DETAIL = new PixelIcon(PALETTE,
            ".##.",
            ".##.",
            "....",
            "###.",
            ".##.",
            ".##.",
            ".##.",
            "####");

    /** 停止指令：圆方形。 */
    public static final PixelIcon STOP = new PixelIcon(PALETTE,
            ".#####.",
            "#######",
            "#######",
            "#######",
            "#######",
            "#######",
            ".#####.");

    /** 说明书：问号。 */
    public static final PixelIcon HELP = new PixelIcon(PALETTE,
            ".####.",
            "##..##",
            "....##",
            "...##.",
            "..##..",
            "..##..",
            "......",
            "..##..");

    /** 引擎和脚本用：内置像素图标的 ID（{@code lordera:units} 这种）→ 图标。 */
    public static final Map<String, PixelIcon> BY_ID = Map.ofEntries(
            Map.entry("lordera:top_down", TOP_DOWN), Map.entry("lordera:units", UNITS), Map.entry("lordera:inventory", INVENTORY),
            Map.entry("lordera:buildings", BUILDINGS), Map.entry("lordera:chunks", CHUNKS), Map.entry("lordera:help", HELP),
            Map.entry("lordera:detail", DETAIL), Map.entry("lordera:stop", STOP), Map.entry("lordera:move", MOVE),
            Map.entry("lordera:dig", DIG), Map.entry("lordera:build", BUILD), Map.entry("lordera:attack", ATTACK),
            Map.entry("lordera:hold", HOLD), Map.entry("lordera:eat", EAT), Map.entry("lordera:backpack", BACKPACK),
            Map.entry("lordera:heart", HEART), Map.entry("lordera:gold_heart", GOLD_HEART), Map.entry("lordera:food", FOOD), Map.entry("lordera:morale", MORALE),
            Map.entry("lordera:mana", MANA));

    private PixelIcons() {}
}
