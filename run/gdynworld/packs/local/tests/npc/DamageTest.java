package npc;

import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.Damage;
import com.gaodynasty.gdynworld.api.script.PartSet;
import com.gaodynasty.gdynworld.api.script.Parts;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 受伤记录：没走到扣血那一步的不留下；一次受伤里又打一下时两下都通知到。 */
public class DamageTest extends ScriptTest {
    private static final int N = 12;

    /** 最后一下落在原版免伤帧里，然后消失。 */
    private static void shielded(TestSite t, List<WeakReference<Pig>> out) {
        for (int i = 0; i < N; i++) {
            Pig p = t.spawn(EntityType.PIG, i - 6, 1, 0);
            p.hurt(t.level().damageSources().generic(), 2);
            p.hurt(t.level().damageSources().generic(), 1);
            p.discard();
            out.add(new WeakReference<>(p));
        }
    }

    /** 被排在后面的监听者取消，然后消失。 */
    private static void cancelled(TestSite t, List<WeakReference<Pig>> out) {
        Consumer<LivingIncomingDamageEvent> no = e -> e.setCanceled(true);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, false, LivingIncomingDamageEvent.class, no);
        try {
            for (int i = 0; i < N; i++) {
                Pig p = t.spawn(EntityType.PIG, i - 6, 1, 3);
                p.hurt(t.level().damageSources().generic(), 1);
                p.discard();
                out.add(new WeakReference<>(p));
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(no);
        }
    }

    private static int alive(List<WeakReference<Pig>> list) {
        int n = 0;
        for (var r : list) if (r.get() != null) n++;
        return n;
    }

    @Test
    @Coroutine
    public void forgets(TestSite t) {
        t.floor(net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        List<WeakReference<Pig>> hurt = new ArrayList<>(), stopped = new ArrayList<>();
        shielded(t, hurt);
        cancelled(t, stopped);
        for (int i = 0; i < 20 && alive(hurt) + alive(stopped) > 0; i++) {
            sleep(10);
            System.gc();
        }
        t.expect("still held after invulnerable frames", alive(hurt)).is(0);
        t.expect("still held after a cancel", alive(stopped)).is(0);
    }

    /** 连击每一下都算；普通伤害的无敌时间照旧，连击不占它，也不替它续。 */
    @Test
    public void rapid(TestSite t) {
        var src = t.level().damageSources();
        PartSet rapid = PartSet.of(Parts.RAPID);
        Pig a = t.spawn(EntityType.PIG, -2, 1, 0);
        for (int i = 0; i < 5; i++) Damage.hurt(a, src.generic(), 1, rapid);
        t.expect("five rapid hits", a.getMaxHealth() - a.getHealth()).is(5);
        a.hurt(src.generic(), 2);
        t.expect("a plain hit still lands", a.getMaxHealth() - a.getHealth()).is(7);
        Pig b = t.spawn(EntityType.PIG, 2, 1, 0);
        b.hurt(src.generic(), 3);
        int left = b.invulnerableTime;
        Damage.hurt(b, src.generic(), 1, rapid);
        t.expect("rapid ignores the plain one", b.getMaxHealth() - b.getHealth()).is(4);
        t.expect("time untouched", b.invulnerableTime).is(left);
        b.hurt(src.generic(), 3);
        t.expect("plain hits still blocked", b.getMaxHealth() - b.getHealth()).is(4);
    }

    /** 结算途中又挨了一下（落在免伤帧里）：外面那一下照样算数。 */
    @Test
    public void nested(TestSite t) {
        Pig p = t.spawn(EntityType.PIG, 0, 1, 0);
        var outer = t.level().damageSources().generic();
        var inner = t.level().damageSources().magic();
        List<Float> dealt = new ArrayList<>();
        var sub = Damage.DEALT.on(d -> {
            if (d.hit().victim == p && d.hit().source == outer) dealt.add(d.dealt());
        });
        boolean[] once = {false};
        Consumer<LivingDamageEvent.Pre> again = e -> {
            if (e.getEntity() == p && !once[0]) {
                once[0] = true;
                p.hurt(inner, 1);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingDamageEvent.Pre.class, again);
        try {
            p.hurt(outer, 3);
        } finally {
            NeoForge.EVENT_BUS.unregister(again);
            sub.close();
        }
        t.expect("nested hit happened", once[0]);
        t.expect("outer hit reported", dealt.size()).is(1);
        t.expect("its damage", dealt.isEmpty() ? 0 : dealt.get(0)).is(3);
    }
}
