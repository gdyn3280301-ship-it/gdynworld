package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.Button;
import com.gaodynasty.gdynworld.api.script.Param;
import com.gaodynasty.gdynworld.api.script.ScriptBase;

import java.lang.reflect.Method;
import java.util.List;

/** 脚本继承：参数共用一张表、注解跟着签名走、子类覆写生效。 */
public final class InheritCheck {
    static abstract class Gun extends ScriptBase {
        static final Param.Int MAG = Param.integer("mag", 30);
        int fired;
        @Button void reload(Object o) {}
        @Button void fire(Object o) { fired += 1; }
    }
    static final class Rifle extends Gun {
        static final Param.Dbl SPREAD = Param.decimal("spread", 0.5);
        @Override void fire(Object o) { fired += 10; }   // 没写注解：基类的 @Button 照样算，调的是这里
    }
    static final class Pistol extends Gun {
        static final Param.Bool AUTO = Param.bool("auto", false);
    }
    static final class Broken extends Gun {
        static final Param.Int AGAIN = Param.integer("mag", 7);
    }

    static class Ammo extends com.gaodynasty.gdynworld.api.script.ScriptPart {
        static final Param.Int MAG = Param.integer("mag", 30);
        @Button void reload(Object o) {}
    }
    static class Scope extends com.gaodynasty.gdynworld.api.script.ScriptPart {
        final Ammo spare = new Ammo();   // 组件里的组件
    }
    static final class Sniper extends ScriptBase {
        final Ammo ammo = new Ammo();
        final Scope scope = new Scope();
    }

    static void parts() throws Exception {
        var parts = ScriptInherit.parts(Sniper.class);
        check(parts.stream().map(ScriptInherit.PartRef::name).toList().equals(List.of("ammo", "scope", "scope.spare")), "parts " + parts);
        Sniper s = new Sniper();
        check(parts.get(0).of(s) == s.ammo && parts.get(2).of(s) == s.scope.spare, "part paths");
        check(ScriptInherit.target(s, null) == s && ScriptInherit.target(s, parts.get(2).path()) == s.scope.spare, "target");
        var defs = ScriptParams.parse(Ammo.class, Object.class).stream().map(d -> d.in(parts.get(2))).toList();
        check(names(defs).equals(List.of("scope.spare.mag", "scope.spare.reload")), "part param names " + names(defs));
        check(label(defs, "scope.spare.mag").equals("param.Ammo.mag"), "part label");
        var table = Ammo.MAG.slotTable();
        var save = new net.minecraft.nbt.CompoundTag();
        save.putDouble("mag", 12);
        table.attach(s.ammo, null, null);
        table.attach(s.scope.spare, save, null);
        check(Ammo.MAG.get(s.ammo) == 30 && Ammo.MAG.get(s.scope.spare) == 12, "two copies of one part keep their own values");
    }

    static final class Glow extends com.gaodynasty.gdynworld.api.script.client.ClientPart {
        int ticks;
        @Override public void tick() { ticks++; }
    }

    static final class Hud extends com.gaodynasty.gdynworld.api.script.client.ClientScript {
        final Glow glow = new Glow();
        int ticks;
        @Override public void tick() { ticks++; }
    }

    /** 客户端组件：找得到、接上脚本、回调在脚本之后跟着调；参数存放位置的数值换算。 */
    static void clientParts() {
        Hud h = new Hud();
        h.engineBindParts();
        check(h.parts().size() == 1 && h.parts().get(0) == h.glow && h.glow.name().equals("glow") && h.glow.script() == h, "client part bound");
        h.engineTick();
        check(h.ticks == 1 && h.glow.ticks == 1, "client part ticks after the script");
        var perPlayer = com.gaodynasty.gdynworld.api.script.Param.integer("ammo_pref", 3).range(0, 5).perPlayer();
        check(perPlayer.scope() == com.gaodynasty.gdynworld.api.script.Param.Scope.PLAYER, "perPlayer keeps the Int type and scope");
        perPlayer.bindStoreKey("Gun");
        check(perPlayer.storeKey().equals("Gun.ammo_pref"), "store key " + perPlayer.storeKey());
        try {
            perPlayer.get();
            check(false, "reading a per-player param as global must fail");
        } catch (IllegalStateException expected) {
            // 存放位置不对
        }
    }

    static final class Cook extends com.gaodynasty.gdynworld.api.script.ScriptPart {
        @Override public void processes(Object owner, com.gaodynasty.gdynworld.api.script.Processes out) { out.add("meal"); }
    }

    static final class Canteen extends ScriptBase {
        final Cook kitchen = new Cook();
        final Cook oven = new Cook();
        final Ammo spare = new Ammo();   // 没写 processes：调度不问它
    }

    /** 组件声明供需：只收写了 processes 的组件，转换 ID 带组件名。 */
    static void processParts() throws Exception {
        Canteen c = new Canteen();
        var parts = ScriptInherit.parts(Canteen.class);
        var withProcesses = parts.stream().filter(p -> {
            try {
                return p.type().getMethod("processes", Object.class, com.gaodynasty.gdynworld.api.script.Processes.class).getDeclaringClass()
                        != com.gaodynasty.gdynworld.api.script.ScriptPart.class;
            } catch (NoSuchMethodException e) {
                return false;
            }
        }).toList();
        check(withProcesses.size() == 2, "only parts that declare processes");
        var out = new com.gaodynasty.gdynworld.api.script.Processes();
        out.add("own");
        for (var ref : withProcesses) {
            out.engineScope(ref.name());
            ((com.gaodynasty.gdynworld.api.script.ScriptPart) ref.of(c)).processes(null, out);
            out.engineScope("");
        }
        var ids = out.list().stream().map(com.gaodynasty.gdynworld.api.script.Process::id).toList();
        check(ids.equals(List.of("own", "kitchen.meal", "oven.meal")), "process ids " + ids);
    }

    /** 不继承任何东西的组件。 */
    static final class Oven {
        static final Param.Int RUNS = Param.integer("runs", 2).range(0, 16);
        int attached;
        public void onAttach(Object owner) { attached++; }
        public void processes(Object owner, com.gaodynasty.gdynworld.api.script.Processes out) { out.add("bake"); }
    }

    /** 只有数据的类：不是组件。 */
    static final class Note {
        String text = "";
        Note next;
    }

    static final class Bakehouse extends ScriptBase {
        final Oven oven = com.gaodynasty.gdynworld.api.script.Parts.with(new Oven(), Oven.RUNS, 9);
        final Note note = new Note();
    }

    /** 组件不用声明自己是组件：有脚本的东西就算，只有数据的不算；参数旁表和初始值。 */
    static void plainParts() throws Exception {
        var before = Components.fromScripts;
        Components.fromScripts = c -> c.getEnclosingClass() == InheritCheck.class;
        try {
            check(Components.is(Oven.class) && !Components.is(Note.class), "plain component detection");
            var parts = ScriptInherit.parts(Bakehouse.class);
            check(parts.size() == 1 && parts.get(0).name().equals("oven"), "plain parts " + parts);
            Bakehouse b = new Bakehouse();
            Components.bind(b.oven, b, "oven");
            check(Components.scriptOf(b.oven) == b && Components.nameOf(b.oven).equals("oven"), "plain binding");
            new Param.Slots(new Param<?>[] {Oven.RUNS}).attach(b.oven, null, null);
            check(Oven.RUNS.get(b.oven) == 9, "preset on a plain component: " + Oven.RUNS.get(b.oven));
            Components.onAttach(b.oven, null);
            check(b.oven.attached == 1 && Components.declaresProcesses(Oven.class) && !Components.declaresProcesses(Note.class), "duck lifecycle");
            var out = new com.gaodynasty.gdynworld.api.script.Processes();
            Components.processes(b.oven, null, out);
            check(out.list().size() == 1, "plain processes");
            Oven.RUNS.slotTable().release(b.oven);
            Components.unbind(b.oven);
        } finally {
            Components.fromScripts = before;
        }
    }

    static class Shot extends com.gaodynasty.gdynworld.api.script.ScriptPart {
        int n;
        @Button void fire(Object o) { n += 1; }
    }
    static class BigShot extends Shot {
        @Button void boom(Object o) {}
    }
    static final class Rack extends ScriptBase {
        final Shot a = new BigShot();                                   // 声明是 Shot，实际放 BigShot
        final Shot b = new Shot() { @Override void fire(Object o) { n += 10; } @Button void extra(Object o) {} };
        final Shot c = a;                                               // 同一个对象：共享，不是第二份
    }
    static final class Flip extends ScriptBase {
        static boolean big;
        final Shot s = big ? new BigShot() : new Shot();
    }
    static final class Share extends ScriptBase {
        static boolean split;
        final Shot a = new Shot();
        final Shot b = split ? new Shot() : a;
    }

    /** 组件按实际放的对象定类型；同一个对象只算一份；每个对象的布局要和原型一样。 */
    static void actualTypes() throws Exception {
        var parts = ScriptInherit.parts(Rack.class);
        check(parts.stream().map(ScriptInherit.PartRef::name).toList().equals(List.of("a", "b")), "shared field is not a second part " + parts);
        check(parts.get(0).type() == BigShot.class && parts.get(1).type().isAnonymousClass(), "actual types " + parts);
        check(names(ScriptParams.parse(parts.get(0).type(), Object.class)).containsAll(List.of("fire", "boom")), "subclass buttons");
        var anon = ScriptParams.parse(parts.get(1).type(), Object.class);
        check(names(anon).containsAll(List.of("fire", "extra")), "anonymous subclass buttons " + names(anon));
        Rack r = new Rack();
        var objects = ScriptInherit.attachParts(Rack.class, r);
        check(objects.equals(List.of(r.a, r.b)) && ((Shot) r.c).name().equals("a"), "attach and shared name");
        def(anon, "fire").button().invoke(r.b, (Object) null);
        check(r.b.n == 10, "anonymous override runs");

        Flip.big = false;
        ScriptInherit.parts(Flip.class);
        Flip.big = true;
        try {
            ScriptInherit.attachParts(Flip.class, new Flip());
            check(false, "changing component type per object must fail");
        } catch (IllegalStateException expected) {}

        Share.split = false;
        ScriptInherit.parts(Share.class);
        Share.split = true;
        try {
            ScriptInherit.attachParts(Share.class, new Share());
            check(false, "sharing in one object but not another must fail");
        } catch (IllegalStateException expected) {}
    }

    public static void main(String[] args) throws Exception {
        parts();
        actualTypes();
        clientParts();
        processParts();
        plainParts();
        var rifle = ScriptParams.parse(Rifle.class, Object.class);
        var pistol = ScriptParams.parse(Pistol.class, Object.class);
        check(names(rifle).containsAll(List.of("mag", "spread", "reload", "fire")) && rifle.size() == 4, "rifle defs " + names(rifle));
        check(names(pistol).containsAll(List.of("mag", "auto", "reload", "fire")) && pistol.size() == 4, "pistol defs " + names(pistol));
        check(Gun.MAG.slotTable() == Rifle.SPREAD.slotTable() && Rifle.SPREAD.slotTable() == Pistol.AUTO.slotTable(), "one table per family");
        check(label(rifle, "mag").equals("param.Gun.mag") && label(rifle, "spread").equals("param.Rifle.spread"), "labels by declaring class");

        var table = Gun.MAG.slotTable();
        var r = new Rifle();
        var p = new Pistol();
        table.attach(r, null, null);
        table.attach(p, null, null);
        Gun.MAG.set(r, 40);
        check(Gun.MAG.get(r) == 40 && Gun.MAG.get(p) == 30, "base handle per instance");
        check(Rifle.SPREAD.get(r) == 0.5, "subclass default");

        Method fire = def(rifle, "fire").button();
        fire.invoke(r, (Object) null);
        check(r.fired == 10, "override runs through inherited annotation");

        try {
            ScriptParams.parse(Broken.class, Object.class);
            check(false, "duplicate id must fail");
        } catch (IllegalArgumentException expected) {}
        System.out.println("InheritCheck OK");
    }

    private static List<String> names(List<ScriptParams.Def> defs) { return defs.stream().map(ScriptParams.Def::name).toList(); }
    private static ScriptParams.Def def(List<ScriptParams.Def> defs, String n) { return defs.stream().filter(d -> d.name().equals(n)).findFirst().orElseThrow(); }
    private static String label(List<ScriptParams.Def> defs, String n) { return def(defs, n).label(); }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
