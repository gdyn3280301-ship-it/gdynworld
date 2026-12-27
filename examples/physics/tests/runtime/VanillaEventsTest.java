package runtime;

import com.gaodynasty.gdynworld.api.script.Co;
import com.gaodynasty.gdynworld.api.script.Coroutine;
import com.gaodynasty.gdynworld.api.script.VanillaEvents;
import com.gaodynasty.gdynworld.api.test.ScriptTest;
import com.gaodynasty.gdynworld.api.test.Test;
import com.gaodynasty.gdynworld.api.test.TestSite;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public class VanillaEventsTest extends ScriptTest {
    @Test(timeout = 60) @Coroutine
    public void lifetime(TestSite t) {
        var events = VanillaEvents.stream(ServerTickEvent.Post.class);
        int[] calls = new int[3];
        var regular = own(events.on(event -> calls[0]++));
        own(events.once(event -> calls[1]++));
        Co.sleep(4);
        t.expect("regular and once", calls[0] >= 3 && calls[1] == 1);
        regular.close();
        regular.close();
        t.expect("last listener removed", !events.listened());
        int count = calls[0];
        Co.sleep(3);
        t.expect("no late delivery", count == calls[0]);
        var again = own(events.on(event -> calls[2]++));
        Co.sleep(3);
        again.close();
        t.expect("single registration after reuse", calls[2] == 3);
    }

    @Test(timeout = 60) @Coroutine
    public void awaitEvent(TestSite t) {
        var ticks = VanillaEvents.stream(ServerTickEvent.Post.class);
        var event = Co.await(ticks, 10);
        t.expect("native tick wakes job", event != null && event.getServer() == t.level().getServer());
        t.expect("one-shot wait detached", !ticks.listened());
    }
}
