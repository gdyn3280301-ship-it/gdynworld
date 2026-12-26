package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.script.ScriptBase;

/**
 * 脚本包的测试，放在 {@code packs/<包>/tests/}。只有测试进程（{@code python test/run.py}）编译和加载，普通游戏里不存在。
 * <pre>{@code
 * public class CarTest extends ScriptTest {
 *     @Test @Coroutine
 *     public void drives(TestSite t) {
 *         RigidBody car = t.machine("lordera_creation:physics/machines/DemoCar", 0, 0.9, 0);
 *         TestPlayer p = t.player(2, 0, 0);
 *         t.track("car", car);
 *         sleep(40);
 *         p.click(car);
 *         p.press(TestPlayer.Key.FORWARD);
 *         sleep(80);
 *         t.expect("speed", car.velocity().z).above(12);
 *     }
 * }
 * }</pre>
 * 每条测试新建一个实例、一块没用过的空场地。它自己就是脚本拥有者，{@code Bodies.create(this, ...)}、{@code own(...)} 照常写，测完全部撤掉。
 */
public abstract class ScriptTest extends ScriptBase {
}
