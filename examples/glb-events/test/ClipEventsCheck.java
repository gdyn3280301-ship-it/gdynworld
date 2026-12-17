import java.util.ArrayList;
import java.util.List;
import visuals.ClipEvents;

public final class ClipEventsCheck {
    private static final List<String> hits = new ArrayList<>();
    private static final ClipEvents<String> events = new ClipEvents<String>(3, .5,
            (actor, clip, marker) -> hits.add(actor + marker)).track("Dash", .2, .7, 1);

    private static void frame(double seconds, double time) {
        events.sample("A", "Dash", seconds, 1, true, 1, time);
    }

    private static void expect(String... want) {
        if (!hits.equals(List.of(want))) throw new AssertionError(hits + " expected " + List.of(want));
        hits.clear();
    }

    public static void main(String[] args) {
        frame(0, 0);
        frame(.2, .1);
        frame(.2, .1); // same frame, secondary view
        frame(.2, .3); // rate zero
        expect("A0");
        frame(1.2, .6); // new rate, skip over end, exact boundary
        expect("A1", "A2", "A0");
        frame(1000000.8, .7); // bounded catch-up, keep latest three
        expect("A2", "A0", "A1");
        frame(1000002, 3); // off-screen gap
        frame(.05, 3.1); // rewind
        events.sample("B", "Dash", .1, 1, true, 1, 3.1);
        expect();
        frame(.3, 3.2);
        events.sample("B", "Dash", .9, 1, true, 1, 3.2);
        expect("A0", "B0", "B1");
        events.sample("A", "Fold", .1, 1, true, 2, 3.3);
        frame(.8, 3.4);
        events.sample("A", "Dash", 1.1, 1, true, 3, 3.5);
        expect();
        events.sample("A", "Dash", 1.3, 1, true, 3, 3.6);
        expect("A0");
        events.sample("A", "Dash", 0, 2, false, 4, 3.7);
        events.sample("A", "Dash", 4, 2, false, 4, 3.8);
        events.sample("A", "Dash", 5, 2, false, 4, 3.9);
        expect("A0", "A1", "A2");
        events.clear();
        events.sample("B", "Dash", 1.4, 1, true, 1, 3.3);
        frame(0, 4);
        events.forget("A");
        frame(.8, 4.1);
        expect();
        try { events.track("bad", .7, .2); throw new AssertionError(); }
        catch (IllegalArgumentException expected) {}
        System.out.println("PASS ClipEvents boundaries, catch-up, playback, isolation and cleanup");
    }
}
