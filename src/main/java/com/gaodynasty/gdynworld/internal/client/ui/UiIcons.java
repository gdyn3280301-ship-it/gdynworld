package com.gaodynasty.gdynworld.internal.client.ui;

import java.util.Map;

/** All GdynWorld pixel-art icons, in one place. One character = one pixel, '.' = transparent. */
public final class UiIcons {
    private static final Map<Character, Integer> PALETTE = Map.of(
            '#', 0xFFC7C7CC, // light gray line work
            'a', 0xFF64B5FF, // accent blue
            'r', 0xFFFF453A, // red
            'o', 0xFFFF9F0A, // orange
            'w', 0xFFF2F2F7, // white
            'g', 0xFFAEAEB2, // gray
            'b', 0xFF0A84FF, // blue
            'n', 0xFFC69C6D  // leather brown
    );

    /** Top-down view: an arrow pointing straight down onto a ground grid. */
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

    /** Unit window: two figures. */
    public static final PixelIcon UNITS = new PixelIcon(PALETTE,
            "..#.....#..",
            ".###...###.",
            "..#.....#..",
            ".###...###.",
            "#####.#####",
            "#####.#####",
            ".#.#...#.#.",
            ".#.#...#.#.");

    /** Inventory window: a chest. */
    public static final PixelIcon INVENTORY = new PixelIcon(PALETTE,
            "###########",
            "#.........#",
            "#.........#",
            "#####a#####",
            "#....a....#",
            "#.........#",
            "#.........#",
            "###########");

    /** Health. */
    public static final PixelIcon HEART = new PixelIcon(PALETTE,
            ".rr.rr.",
            "rrrrrrr",
            "rrrrrrr",
            ".rrrrr.",
            "..rrr..",
            "...r...");

    /** Hunger: a drumstick. */
    public static final PixelIcon FOOD = new PixelIcon(PALETTE,
            "....oo.",
            "...oooo",
            "..ooooo",
            ".ooooo.",
            "..ooo..",
            ".w.....",
            "w......");

    /** Morale: a banner. */
    public static final PixelIcon MORALE = new PixelIcon(PALETTE,
            "gbbbb..",
            "gbbbbb.",
            "gbbbb..",
            "g......",
            "g......",
            "g......");

    /** Attack: a sword. */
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

    /** Hold position: a shield. */
    public static final PixelIcon HOLD = new PixelIcon(PALETTE,
            "#########",
            "#aaaaaaa#",
            "#aaawaaa#",
            "#aawwwaa#",
            "#aaawaaa#",
            ".#aaaaa#.",
            "..#aaa#..",
            "...###...");

    /** Chunk view: a grid. */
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

    /** Mana: a droplet. */
    public static final PixelIcon MANA = new PixelIcon(Map.of('p', 0xFFB07CFF, 'w', 0xFFF2F2F7),
            "...p...",
            "..ppp..",
            ".ppwpp.",
            ".pwppp.",
            ".ppppp.",
            "..ppp..");

    /** Backpack. */
    public static final PixelIcon BACKPACK = new PixelIcon(PALETTE,
            "..nnn..",
            ".n...n.",
            "nnnnnnn",
            "n.....n",
            "n.nnn.n",
            "n.....n",
            "nnnnnnn");

    /** Move order: an arrow. */
    public static final PixelIcon MOVE = new PixelIcon(PALETTE,
            "....#....",
            "....##...",
            "#######..",
            "########.",
            "#######..",
            "....##...",
            "....#....");

    /** Dig order: a pickaxe. */
    public static final PixelIcon DIG = new PixelIcon(PALETTE,
            ".#######.",
            "##..#..##",
            "#...#...#",
            "....#....",
            "....#....",
            "....#....",
            "....#....");

    /** Quick build: a brick wall. */
    public static final PixelIcon BUILD = new PixelIcon(PALETTE,
            "ooo.ooo.oo",
            "..........",
            "o.ooo.ooo.",
            "..........",
            "ooo.ooo.oo",
            "..........",
            "o.ooo.ooo.");

    /** Buildings: a small house. */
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

    /** Unit detail: an "i". */
    public static final PixelIcon DETAIL = new PixelIcon(PALETTE,
            ".##.",
            ".##.",
            "....",
            "###.",
            ".##.",
            ".##.",
            ".##.",
            "####");

    /** Stop order: a rounded square. */
    public static final PixelIcon STOP = new PixelIcon(PALETTE,
            ".#####.",
            "#######",
            "#######",
            "#######",
            "#######",
            "#######",
            ".#####.");

    private UiIcons() {}
}
