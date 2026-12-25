package ui;

import com.gaodynasty.gdynworld.api.physics.Bodies;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.Ui;
import com.gaodynasty.gdynworld.api.ui.UiState;
import com.gaodynasty.gdynworld.api.ui.View;
import com.gaodynasty.gdynworld.internal.client.uikit.world.WorldUiPanel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import static com.gaodynasty.gdynworld.api.script.Co.sleep;

/** 世界里的面板：看得见、准星点得到、挡住点不到、装在动的刚体上跟着走。没开画面时跳过。 */
public class WorldPanelTest extends ScriptTest {
    static final class Dash extends View {
        final UiState<Integer> clicks = state(0);
        final UiState<Double> power = state(0.3);

        @Override
        protected void build(Build ui) {
            ui.column().widthPercent(100).heightPercent(100).padding(12).gap(10).style(s -> s.background(0xE617181C).radius(10)).build(() -> {
                ui.text("Dashboard  " + clicks.get()).fontSize(18);
                ui.button("Engine", () -> clicks.update(v -> v + 1)).primary().widthPercent(100).height(60);
                ui.slider(power, 0, 1, 0.01).widthPercent(100);
                ui.progress(power.get()).widthPercent(100).height(10);
            });
        }
    }

    @Test(timeout = 1500)
    @Coroutine
    public void fixed(TestSite t) {
        if (t.eye() == null) return;
        t.floor(Blocks.SMOOTH_STONE.defaultBlockState());
        t.level().setDayTime(6000);
        t.eye().setGameMode(GameType.SURVIVAL);
        Dash dash = new Dash();
        com.gaodynasty.gdynworld.api.ui.WorldPanel[] panel = new com.gaodynasty.gdynworld.api.ui.WorldPanel[1];
        Vec3 at = t.at(0, 2, 0);
        t.client(() -> panel[0] = Ui.world(at.x, at.y, at.z, new Quaternionf(), 2, 1.4f, dash));
        sleep(10);
        t.shot("front", t.at(0, 2.2, 3.5), at);
        t.shot("far and to the side", t.at(8, 3, 12), at);
        // 按钮在面板上半部。眼睛至少离地 1.62，再低脚就陷进地里，镜头会乱跳
        t.press(t.at(0, 2, 3), t.at(0, 2.15, 0), false, 4);
        for (int i = 0; i < 100 && dash.clicks.peek() == 0; i++) sleep(1);   // 服务端追刻时跑得比客户端快
        sleep(16);
        t.note("clicks", dash.clicks.peek());
        t.expect("the crosshair clicks once while held", dash.clicks.peek() == 1);
        t.fill(-1, 0, 1, 1, 3, 1, Blocks.STONE.defaultBlockState());
        sleep(10);
        t.press(t.at(0, 2, 4), t.at(0, 2.15, 0), false, 4);
        sleep(40);
        t.expect("a wall blocks it", dash.clicks.peek() == 1);
        t.client(panel[0]::close);
        t.expect("closed", WorldUiPanel.activePanels().isEmpty());
    }

    @Test(timeout = 1500)
    @Coroutine
    public void onBody(TestSite t) {
        if (t.eye() == null) return;
        t.floor(Blocks.SMOOTH_STONE.defaultBlockState());
        t.level().setDayTime(6000);
        t.eye().setGameMode(GameType.SURVIVAL);
        RigidBody ship = Bodies.create(this, t.level(), Colliders.box(4, 0.5, 4)).at(t.at(0, 2, 0)).gravityScale(0).mass(200).look(Blocks.OAK_PLANKS.defaultBlockState()).spawn();
        Dash dash = new Dash();
        int id = ship.syncId();
        t.client(() -> Ui.onBody(id, new Vec3(0, 1.1, -1.5), new Quaternionf().rotateX(-0.3f), 1.6f, 1.1f, dash));
        ship.velocity(new Vec3(1, 0, 0), Vec3.ZERO);
        sleep(20);
        t.film("dashboard moves with the ship", 6, 6, t.at(3, 4.5, 6), t.at(2, 3, 0));
        sleep(45);
        t.client(WorldUiPanel::closeAll);
    }
}
