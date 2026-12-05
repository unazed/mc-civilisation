package dev.concord.settlement;

import com.mojang.logging.LogUtils;
import dev.concord.sim.Baking;
import dev.concord.sim.process.Recipe;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import org.slf4j.Logger;

import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The machines' recipes ({@link Recipe}), read from `data/<ns>/concord/recipe/*.json` on every reload. */
public final class Processes {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DIR = "concord/recipe";
    private static List<Recipe> recipes = List.of();
    private static Baking.Rules baking = Baking.STANDARD;

    private Processes() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(AddReloadListenerEvent.class, e -> e.addListener((ResourceManagerReloadListener) Processes::reload));
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            Workshops.clear();
            Workshops.clearCaches();
        });
    }

    private static void reload(ResourceManager rm) {
        List<Recipe> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Resource> e : rm.listResources(DIR, p -> p.getPath().endsWith(".json")).entrySet()) {
            String path = e.getKey().getPath();
            String id = e.getKey().getNamespace() + ":" + path.substring(DIR.length() + 1, path.length() - ".json".length());
            try (Reader r = e.getValue().openAsReader()) {
                StringBuilder b = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = r.read(buf)) > 0; ) b.append(buf, 0, n);
                out.add(Recipe.parse(id, b.toString()));
            } catch (Exception ex) {
                LOGGER.warn("Concord: recipe {} can't be read: {}", id, ex.getMessage());
            }
        }
        out.sort(java.util.Comparator.comparing(Recipe::id));
        recipes = List.copyOf(out);
        baking = Recipe.baking(recipes, "concord:quern", dev.concord.block.KneadingTroughBlockEntity.ID, "concord:flour");
        LOGGER.info("Concord: {} machine recipes", recipes.size());
    }

    public static List<Recipe> all() {
        return recipes;
    }

    /** A machine's batch for an effort kind, from its recipe, or the fallback if there's none. */
    public static dev.concord.sim.process.Batches.Spec spec(String machine, Recipe.Kind kind, dev.concord.sim.process.Batches.Spec fallback) {
        for (Recipe r : recipes) if (r.machine().equals(machine) && r.effort().kind() == kind) return r.spec();
        return fallback;
    }

    /** The litres of a fluid a machine's batch takes for an effort kind (0: none, or no recipe). */
    public static double litres(String machine, Recipe.Kind kind, String fluid) {
        for (Recipe r : recipes) if (r.machine().equals(machine) && r.effort().kind() == kind) return r.litres(fluid);
        return 0;
    }

    /** The bakehouse's numbers, from its quern's and oven's recipes. */
    public static Baking.Rules baking() {
        return baking;
    }
}
