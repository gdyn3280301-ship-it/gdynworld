package com.gaodynasty.gdynworld.internal.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** 拼音搜索的离线检查，顺带量耗时。参数是一份中文语言文件，拿里面的字当物品名。 */
public final class PinyinCheck {
    private static int bad, count;

    private static void is(boolean want, String text, String query) {
        count++;
        if (Pinyin.matches(text, query) == want) return;
        bad++;
        System.out.println("  ✗ " + text + " / " + query + (want ? " 应该找到" : " 不该找到"));
    }

    private static void yes(String text, String... queries) { for (String q : queries) is(true, text, q); }
    private static void no(String text, String... queries) { for (String q : queries) is(false, text, q); }

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        Pinyin.warm();
        System.out.printf("读音数据 %.0f 毫秒%n", (System.nanoTime() - t0) / 1e6);

        yes("红石火把", "hongshihuoba", "hshb", "hongshihb", "红shi", "红石", "hongs", "hongshih", "hshihb", "hong shi huo ba", "HSHB", "shihuo", "火ba", "h", "");
        no("红石火把", "hbhs", "honshi", "hongshihuobaa", "hsb", "lan", "redstone");
        yes("红石中继器", "hongshizhongjiqi", "hszjq", "hongshizji", "zhjq");
        yes("石头", "shitou", "st", "sht");
        yes("重生锚", "chongshengmao", "csm");
        yes("重力", "zhongli", "zl");
        yes("音乐唱片", "yinyuechangpian", "yycp");
        yes("快乐恶魂", "kuaileehun");
        yes("长矛", "changmao", "cm");
        yes("箭袋：弹射", "tanshe", "danshe", "jiandaitanshe");
        yes("绿色染料", "lvserl", "luse", "lsrl");
        yes("女巫", "nvwu", "nuwu");
        yes("西瓜", "xigua", "xg", "xi gua");
        yes("平安", "pingan");
        yes("Redstone 红石 Torch", "redstone", "hongshi", "hongshitorch");
        yes("紅石火把", "hongshihuoba");
        yes("Redstone Torch", "redstone torch", "stone");
        no("Redstone Torch", "rst", "redstonetorch");
        no("山", "san");
        no("星星", "xinxin");
        Pinyin.fuzzy = () -> true;
        yes("山", "san", "shan", "sang");
        yes("星星", "xinxin", "xingxin", "xingxing");
        yes("石头", "sitou");
        Pinyin.fuzzy = () -> false;
        Pinyin.enabled = () -> false;
        no("红石火把", "hshb");
        yes("红石火把", "红石");
        Pinyin.enabled = () -> true;

        var names = new ArrayList<String>();
        var m = Pattern.compile("\": \"([^\"]{2,24})\"").matcher(Files.readString(Path.of(args[0])));
        while (m.find()) if (Pinyin.hasHan(m.group(1))) names.add(m.group(1).toLowerCase());
        for (int n : new int[]{2000, 8000, 30000}) {
            var index = new PinyinIndex();
            for (int i = 0; i < n; i++) index.add(i, names.get(i % names.size()) + (i < names.size() ? "" : " " + i / names.size()));
            long a = System.nanoTime();
            index.build();
            double build = (System.nanoTime() - a) / 1e6;
            var queries = List.of("h", "hs", "hongshi", "zhongshengmao", "s", "sheng", "jiemian", "zzzz");
            double worst = 0, sum = 0;
            int rounds = 200;
            for (int r = 0; r < rounds + 200; r++) for (String q : queries) {
                a = System.nanoTime();
                index.search(q);
                double ms = (System.nanoTime() - a) / 1e6;
                if (r >= 200) {
                    sum += ms;
                    worst = Math.max(worst, ms);
                }
            }
            System.out.printf("%d 个名字：建表 %.1f 毫秒，搜一次平均 %.3f、最慢 %.3f 毫秒%n", index.size(), build, sum / rounds / queries.size(), worst);
        }
        System.out.println(count - bad + "/" + count + " 通过");
        if (bad > 0) System.exit(1);
    }
}
