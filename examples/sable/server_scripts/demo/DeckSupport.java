package demo;

import com.gaodynasty.gdynworld.api.script.BlockScript;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;

/** Thin, hidden backing inside a new plot only. Supplies a sturdy UP face for vanilla survival checks. */
public final class DeckSupport extends BlockScript {
    public String id() { return "demo:deck_support"; }
    @Override public void configure(ScriptBlock block) {
        block.model("minecraft:block/block").shape(0,15.875f,0,16,16,16).hardness(-1).drops(state->java.util.List.of());
    }
}
