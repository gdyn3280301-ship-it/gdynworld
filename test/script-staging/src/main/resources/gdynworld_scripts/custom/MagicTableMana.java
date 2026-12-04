package custom;

import com.gaodynasty.gdynworld.api.script.Bar;
import com.gaodynasty.gdynworld.api.script.BuildingScript;
import com.gaodynasty.gdynworld.api.script.Channel;
import com.gaodynasty.gdynworld.api.script.Fx;
import com.gaodynasty.gdynworld.api.script.Interaction;
import com.gaodynasty.gdynworld.api.script.Offers;
import com.gaodynasty.gdynworld.api.script.Tasks;
import com.gaodynasty.gdynworld.api.script.Usable;
import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;

import java.util.List;

public class MagicTableMana extends BuildingScript {
    private static final int RECOVERY = 30;
    private static final int COLOR = 0xFFAE87FF;

    @Override
    public void provides(BuildingInstance building, Offers out) {
        out.offer(ScriptResources.MANA, RECOVERY).via(Channel.VISIT).serve(MagicTableMana::restore);
    }

    @Override
    public List<Bar> bars(BuildingInstance building) {
        return building.functional() && !building.demolishing()
                ? List.of(Bar.of("bar.gdynworld.magic_table.mana_per_visit", 1, COLOR).withText("+" + RECOVERY))
                : List.of();
    }

    @Interaction(isDefault = true, when = "working", color = COLOR)
    public NpcTask recharge(GdynNpc npc, BuildingInstance building) {
        return Tasks.visit(building, "magic_table_recharge", (visitor, storage) -> {
            if (restore(visitor, RECOVERY) == 0) {
                visitor.fail("interaction.MagicTableMana.recharge.full");
            }
        });
    }

    Usable working(BuildingInstance building) {
        return Usable.when(building.functional() && !building.demolishing(), "message.gdynworld.housing_not_working");
    }

    private static long restore(GdynNpc npc, long requested) {
        float given = Math.min(Math.min(RECOVERY, requested), GdynNpc.MAX_MANA - npc.mana());
        if (given <= 0) {
            return 0;
        }
        npc.setMana(npc.mana() + given);
        Fx.on(npc, Fx.CAST, COLOR);
        return (long) Math.ceil(given);
    }
}
