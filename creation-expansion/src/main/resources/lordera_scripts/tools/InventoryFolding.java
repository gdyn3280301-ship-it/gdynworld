package creation;

import com.gaodynasty.gdynworld.api.inventory.GridFootprint;
import com.gaodynasty.gdynworld.api.inventory.client.InventoryPanels;
import com.gaodynasty.gdynworld.api.script.RuleScript;
import com.gaodynasty.gdynworld.api.script.Script;
import com.gaodynasty.gdynworld.api.script.ScriptEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientEvents;
import com.gaodynasty.gdynworld.api.script.client.ClientScript;
import com.gaodynasty.gdynworld.api.ui.Build;
import com.gaodynasty.gdynworld.api.ui.View;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

/** ItemScript opt-in: final GridFootprint shape = new GridFootprint(3, 2, 2, 1); */
@Script(defaultOn = true)
public final class InventoryFolding extends RuleScript {
    private static final String CHANNEL = "lordera_creation:inventory_fold";

    @Override public void onAttach(MinecraftServer server) {
        own(ScriptEvents.client(CHANNEL).on(event -> {
            var d = event.data();
            if (!d.has("menu") || !d.has("slot") || !d.has("revision") || !d.has("fold")) return;
            if (!GridFootprint.tryFold(event.player(), d.integer("menu"), d.integer("slot"),
                    d.integer("revision"), d.bool("fold")))
                event.player().displayClientMessage(Component.translatable("creation.fold.blocked"), true);
        }));
    }

    public static final class Client extends ClientScript {
        @Override public void init() {
            own(InventoryPanels.bind("lordera:foldable", org.lwjgl.glfw.GLFW.GLFW_KEY_G, target -> {
                if (target.item().getCount() != 1) return null;
                boolean fold = !GridFootprint.folded(target.item());
                return new View() {
                    @Override protected void build(Build ui) {
                        ui.window(target.item().getHoverName()).width(170).build(() -> {
                            ui.item(target.item());
                            ui.button(tr(fold ? "creation.fold.close" : "creation.fold.open"), () -> {
                                ClientEvents.toServer(ScriptEvents.of(CHANNEL).integer("menu", target.menu())
                                        .integer("slot", target.slot()).integer("revision", target.revision())
                                        .bool("fold", fold));
                                close();
                            });
                        });
                    }
                };
            }));
        }
    }
}
