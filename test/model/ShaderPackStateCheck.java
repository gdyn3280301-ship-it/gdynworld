import com.gaodynasty.gdynworld.internal.client.ShaderPackState;
import com.gaodynasty.gdynworld.internal.client.ShaderPackState.State;

/** 光影包开关的状态机，不用装 Iris：javac 连同 ShaderPackState.java 一起编，直接跑。 */
public class ShaderPackStateCheck {
    static void is(String what, Object got, Object want) {
        if (!want.equals(got)) throw new AssertionError(what + ": " + got + ", want " + want);
        System.out.println("PASS " + what);
    }

    public static void main(String[] a) {
        is("nothing installed", new ShaderPackState(null).frame(), State.NONE);

        boolean[] on = {false};
        var s = new ShaderPackState(() -> () -> on[0]);
        is("off", s.frame(), State.OFF);
        on[0] = true;
        is("switched on", s.frame(), State.ON);
        on[0] = false;
        is("switched off again", s.frame(), State.OFF);

        // 开头找不到，后来才就绪
        int[] asked = {0};
        s = new ShaderPackState(() -> ++asked[0] < 5 ? null : () -> true);
        for (int i = 0; i < 4; i++) is("not ready yet " + i, s.frame(), State.UNKNOWN);
        is("found on the fifth frame", s.frame(), State.ON);

        // 一直找不到：头 20 次每帧找，之后 600 帧一次，不刷屏也不放弃
        asked[0] = 0;
        s = new ShaderPackState(() -> {
            asked[0]++;
            throw new ClassNotFoundException();
        });
        for (int i = 0; i < 20; i++) s.frame();
        is("tries every frame at first", asked[0], 20);
        for (int i = 0; i < 599; i++) s.frame();
        is("then rests", asked[0], 20);
        s.frame();
        is("and tries again", asked[0], 21);

        // 问到一半坏了：让出，过一阵重新找
        boolean[] broken = {false};
        s = new ShaderPackState(() -> () -> {
            if (broken[0]) throw new IllegalStateException();
            return false;
        });
        s.frame();
        broken[0] = true;
        is("broken means unknown", s.frame(), State.UNKNOWN);
        broken[0] = false;
        is("no retry right away", s.frame(), State.UNKNOWN);
        for (int i = 0; i < 598; i++) s.frame();
        is("recovers", s.frame(), State.OFF);
    }
}
