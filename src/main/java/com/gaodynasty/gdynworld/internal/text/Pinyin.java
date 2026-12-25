package com.gaodynasty.gdynworld.internal.text;

import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.BooleanSupplier;

/**
 * 用拼音找中文。读音来自原版自带的 ICU（一个字只给一个音），多音字另补一张表。
 * 专用服务器没有 ICU，那里就只剩补的那张表。
 */
public final class Pinyin {
    /** 客户端启动时接上设置。 */
    public static volatile BooleanSupplier enabled = () -> true, fuzzy = () -> false;

    private static final int LOW = 0x3400, HIGH = 0x9FFF, MAX_QUERY = 62;
    private static final Sound NONE = new Sound(new String[0], new String[0], 0, 0);
    private static final AtomicReferenceArray<Sound> SOUNDS = new AtomicReferenceArray<>(HIGH - LOW + 1);

    /** 一个字的读音，去掉声调；{@code loose} 多了平翘舌、前后鼻音互换的。{@code first} 是首字母，{@code letters} 是会用到的字母。 */
    private record Sound(String[] exact, String[] loose, int first, int letters) {}

    private Pinyin() {}

    public static boolean han(char c) { return c >= LOW && c <= HIGH; }

    public static boolean hasHan(String s) {
        for (int i = 0; i < s.length(); i++) if (han(s.charAt(i))) return true;
        return false;
    }

    /** 包含这段字，或者拼音对得上。大小写不分，空的什么都算。 */
    public static boolean matches(@Nullable String text, @Nullable String query) {
        if (query == null || query.isBlank()) return true;
        if (text == null || text.isEmpty()) return false;
        String t = text.toLowerCase(Locale.ROOT), q = query.strip().toLowerCase(Locale.ROOT);
        return t.contains(q) || spelled(t, q);
    }

    /** 只看拼音对不对得上。两边都已经是小写。 */
    public static boolean spelled(String text, String query) { return usable(query) && hasHan(text) && walk(text, query, fuzzy.getAsBoolean()); }

    static boolean usable(String q) {
        if (q.isEmpty() || q.length() > MAX_QUERY || !enabled.getAsBoolean()) return false;
        for (int i = 0; i < q.length(); i++) if (letter(q.charAt(i)) != 0) return true;
        return false;
    }

    /** 从每个字起试一遍。{@code at} 的第 j 位亮着表示输入的前 j 个字母已经用掉。 */
    static boolean walk(String text, String q, boolean loose) {
        int n = q.length(), head = letter(q.charAt(0));
        long done = 1L << n;
        for (int i = 0; i < text.length(); i++) {
            char c0 = text.charAt(i);
            if (c0 != q.charAt(0) && (head == 0 || !han(c0) || (sound(c0).first & head) == 0)) continue;
            long at = 1;
            for (int k = i; k < text.length() && at != 0; k++) {
                char c = text.charAt(k);
                Sound s = han(c) ? sound(c) : NONE;
                // 名字里的空格、冒号、括号不用打
                long next = k > i && !Character.isLetterOrDigit(c) ? at : 0;
                for (int j = Long.numberOfTrailingZeros(at); j < n; j++) {
                    if ((at >> j & 1) == 0) continue;
                    char want = q.charAt(j);
                    if (want == c) next |= 1L << j + 1;
                    else if (want == ' ' && j > 0) at |= 1L << j + 1;   // 「hong shi」照样算
                    int l = letter(want);
                    if (l == 0 || (s.first & l) == 0) continue;
                    next |= 1L << j + 1;
                    for (String r : loose ? s.loose : s.exact) {
                        if (r.charAt(0) != want) continue;
                        if (q.startsWith(r, j)) next |= 1L << j + r.length();
                        else if (n - j < r.length() && r.startsWith(q.substring(j))) return true;   // 最后一个字还没打完
                        if (r.length() > 2 && r.charAt(1) == 'h' && j + 1 < n && q.charAt(j + 1) == 'h') next |= 1L << j + 2;
                    }
                }
                if ((next & done) != 0) return true;
                at = next;
            }
        }
        return false;
    }

    static int letter(char c) { return c >= 'a' && c <= 'z' ? 1 << c - 'a' : 0; }

    /** 这段字能对上哪些字母，拿来快速排除。 */
    static int letters(String text) {
        int out = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out |= han(c) ? sound(c).letters : letter(c);
        }
        return out;
    }

    /** 头一次用要读一两百毫秒的数据，先在后台读好。 */
    public static void warm() { sound('一'); }

    private static Sound sound(char c) {
        Sound s = SOUNDS.get(c - LOW);
        if (s == null) SOUNDS.set(c - LOW, s = look(c));
        return s;
    }

    private static Sound look(char c) {
        Set<String> all = new LinkedHashSet<>();
        String more = Table.MORE.get(c);
        if (more != null) all.addAll(Arrays.asList(more.split(",")));
        plain(Table.icu(c), all);
        if (all.isEmpty()) return NONE;
        Set<String> loose = new LinkedHashSet<>();
        for (String r : all) for (String a : swapHead(r)) loose.addAll(Arrays.asList(swapTail(a)));
        int first = 0, letters = 0;
        for (String r : loose) {
            first |= letter(r.charAt(0));
            for (int i = 0; i < r.length(); i++) letters |= letter(r.charAt(i));
        }
        return new Sound(all.toArray(String[]::new), loose.toArray(String[]::new), first, letters);
    }

    private static String[] swapHead(String r) {
        if (r.length() < 2 || "zcs".indexOf(r.charAt(0)) < 0) return new String[]{r};
        return new String[]{r, r.charAt(1) == 'h' ? r.charAt(0) + r.substring(2) : r.charAt(0) + "h" + r.substring(1)};
    }

    private static String[] swapTail(String r) {
        for (String t : new String[]{"an", "en", "in"}) {
            if (r.endsWith(t) && r.length() > 2) return new String[]{r, r + "g"};
            if (r.endsWith(t + "g") && r.length() > 3) return new String[]{r, r.substring(0, r.length() - 1)};
        }
        return new String[]{r};
    }

    /** 去声调。ü 打 v 打 u 都行。 */
    private static void plain(String toned, Set<String> out) {
        String d = java.text.Normalizer.normalize(toned, java.text.Normalizer.Form.NFD).toLowerCase(Locale.ROOT);
        var u = new StringBuilder();
        boolean umlaut = false;
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (letter(c) != 0) u.append(c);
            else if (c == '\u0308') umlaut = true;
            else if (c == ' ') break;
            else if (Character.getType(c) != Character.NON_SPACING_MARK) return;   // 没查到，原样还回来了
        }
        if (u.isEmpty()) return;
        if (umlaut) out.add(u.toString().replace('u', 'v'));
        out.add(u.toString());
    }

    private static final class Table {
        private static final com.ibm.icu.text.@Nullable Transliterator ICU = load();

        private static com.ibm.icu.text.@Nullable Transliterator load() {
            try {
                return com.ibm.icu.text.Transliterator.getInstance("Han-Latin");
            } catch (RuntimeException | LinkageError e) {
                LogUtils.getLogger().info("[Search] No pinyin data here, only the built-in table is used: {}", e.toString());
                return null;
            }
        }

        static String icu(char c) {
            if (ICU == null) return "";
            synchronized (ICU) {
                return ICU.transliterate(String.valueOf(c));
            }
        }

        /** 不止一个音的常用字，声调不同的不算。带 ü 的也写在这里会漏掉 u 的写法，所以两种都列。 */
        private static final String SOURCE = """
                阿a,e 艾ai,yi 拗ao,niu 扒ba,pa 耙ba,pa 柏bai,bo 伯bo,bai 蚌bang,beng 膀bang,pang 磅bang,pang 薄bao,bo 剥bao,bo 剝bao,bo 堡bao,bu,pu
                暴bao,pu 刨pao,bao 臂bi,bei 辟pi,bi 便bian,pian 扁bian,pian 屏ping,bing 泊bo,po 卜bu,bo 蔔bu,bo 埔bu,pu 秘mi,bi 泌mi,bi 骠biao,piao
                参can,shen,cen 參can,shen,cen 藏cang,zang 侧ce,zhai 差cha,chai,ci 查cha,zha 刹cha,sha 剎cha,sha 禅chan,shan 颤chan,zhan 长chang,zhang 長chang,zhang
                裳chang,shang 倘tang,chang 朝chao,zhao 嘲chao,zhao 车che,ju 車che,ju 称cheng,chen 稱cheng,chen 乘cheng,sheng 澄cheng,deng 盛sheng,cheng 匙chi,shi
                重zhong,chong 种zhong,chong 臭chou,xiu 畜chu,xu 传chuan,zhuan 傳chuan,zhuan 椎zhui,chui 绰chuo,chao 伺ci,si 兹zi,ci 攒zan,cuan 撮cuo,zuo
                大da,dai 沓ta,da 单dan,shan,chan 單dan,shan,chan 弹dan,tan 彈dan,tan 石shi,dan 叨dao,tao 得de,dei 的de,di 地di,de 底di,de 提ti,di 钿dian,tian
                调diao,tiao 調diao,tiao 丁ding,zheng 都du,dou 读du,dou 度du,duo 囤dun,tun 敦dun,dui 驮duo,tuo 恶e,wu 惡e,wu 番fan,pan 否fou,pi 佛fo,fu 脯pu,fu
                夹jia,ga 夾jia,ga 咖ka,ga 轧ya,zha,ga 扛kang,gang 镐gao,hao 鎬gao,hao 革ge,ji 合he,ge 给gei,ji 給gei,ji 颈jing,geng 枸gou,ju 谷gu,yu 鹄gu,hu
                莞guan,wan 龟gui,jun,qiu 龜gui,jun,qiu 柜gui,ju 桧gui,hui 蛤ge,ha 虾xia,ha 蝦xia,ha 咳ke,hai 还hai,huan 還hai,huan 巷xiang,hang 行xing,hang,heng
                和he,hu,huo 貉he,hao 核he,hu 吓xia,he 嚇xia,he 虹hong,jiang 滑hua,gu 会hui,kuai 會hui,kuai 豁huo,hua 奇qi,ji 缉ji,qi 稽ji,qi 系xi,ji 茄qie,jia
                贾jia,gu 价jia,jie 见jian,xian 見jian,xian 槛kan,jian 檻kan,jian 将jiang,qiang 將jiang,qiang 强qiang,jiang 強qiang,jiang 降jiang,xiang 角jiao,jue
                脚jiao,jue 腳jiao,jue 嚼jiao,jue 校xiao,jiao 觉jue,jiao 覺jue,jiao 剿jiao,chao 桔ju,jie 解jie,xie 芥jie,gai 藉ji,jie 劲jin,jing 圈quan,juan
                卷juan,quan 隽jun,juan 咀ju,zui 卡ka,qia 壳ke,qiao 殼ke,qiao 溃kui,hui 括kuo,gua 腊la,xi 落luo,la,lao 烙lao,luo 络luo,lao 乐le,yue 樂le,yue
                勒le,lei 肋lei,le 棱leng,ling 俩lia,liang 六liu,lu 陆lu,liu 陸lu,liu 碌lu,liu 露lu,lou 绿lv,lu 綠lv,lu 率lv,lu,shuai 抹mo,ma 埋mai,man 蔓man,wan
                脉mai,mo 脈mai,mo 氓mang,meng 没mei,mo 沒mei,mo 糜mi,mei 模mo,mu 牟mou,mu 那na,ne 娜na,nuo 呢ne,ni 尿niao,sui 弄nong,long 疟nue,nve,yao
                胖pang,pan 瀑pu,bao 曝bao,pu 朴pu,piao,po 栖qi,xi 蹊qi,xi 荨qian,xun 纤xian,qian 亲qin,qing 券quan,xuan 雀que,qiao 塞sai,se 色se,shai 厦sha,xia
                杉shan,sha 汤tang,shang 折zhe,she 什shen,shi 识shi,zhi 食shi,si 似si,shi 熟shu,shou 属shu,zhu 屬shu,zhu 数shu,shuo 說shuo,shui 说shuo,shui
                宿su,xiu 拓tuo,ta 褪tui,tun 圩wei,xu 尾wei,yi 蔚wei,yu 涡wo,guo 洗xi,xian 铣xi,xian 削xiao,xue 血xue,xie 咽yan,ye 殷yin,yan 钥yao,yue 鑰yao,yue
                叶ye,xie 遗yi,wei 熨yun,yu 吁yu,xu 育yu,yo 择ze,zhai 擇ze,zhai 扎zha,za 粘zhan,nian 着zhe,zhao,zhuo 著zhu,zhuo,zhe 这zhe,zhei 這zhe,zhei 爪zhua,zhao
                幢chuang,zhuang 琢zhuo,zuo 仔zi,zai 柞zuo,zha 鞘qiao,shao 嗯en,ng 哦o,e 嘿hei,mo 纶lun,guan 郦li,zhi 冯feng,ping 娠shen,zhen 酵jiao,xiao 载zai 暖nuan 杆gan 蜡la 曾zeng,ceng
                打da 咯ge,lo,ka 哪na,ne,nei 谁shui,shei 誰shui,shei 熬ao 炮pao,bao 炸zha 煞sha 轴zhou 钻zuan 鑽zuan 予yu 贝bei 粥zhou,yu 秤cheng 殖zhi,shi 逮dai,di 哑ya 泷long,shuang 溺ni,niao 隗wei,kui 洞dong,tong
                """;
        static final Map<Character, String> MORE = new HashMap<>();

        static {
            for (String one : SOURCE.split("\\s+")) if (!one.isEmpty()) MORE.put(one.charAt(0), one.substring(1));
        }
    }
}
