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
    /** The above with another mod's stations' recipes (compat/Kitchen); null until first asked for on the server's thread after a reload. */
    private static volatile List<Recipe> withOthers;
    private static Baking.Rules baking = Baking.STANDARD;

    private Processes() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(AddReloadListenerEvent.class, e -> e.addListener((ResourceManagerReloadListener) Processes::reload));
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            Workshops.clear();
            Workshops.clearCaches();
            withOthers = null;
        });
        bus.addListener(net.neoforged.neoforge.event.TagsUpdatedEvent.class, e -> {
            withOthers = null;
            Paddies.reset();
            Standing.reset();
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
        withOthers = null;
        baking = Recipe.baking(recipes, "concord:quern", dev.concord.block.KneadingTroughBlockEntity.ID, "concord:flour");
        LOGGER.info("Concord: {} machine recipes", recipes.size());
    }

    /**
     * Every machine recipe: Concord's own, and another mod's stations' read from the server's recipes
     * (their ingredients are tags, so they can only be read once the server has them: on its thread,
     * the first time after a reload; before that, and with no server, Concord's own alone).
     */
    public static List<Recipe> all() {
        List<Recipe> all = withOthers;
        if (all != null) return all;
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !server.isSameThread() || !dev.concord.compat.Kitchen.present()) return recipes;
        List<Recipe> out = new ArrayList<>(recipes);
        try {
            out.addAll(dev.concord.compat.Kitchen.recipes(server));
        } catch (RuntimeException | LinkageError ex) {
            LOGGER.warn("Concord: Farmer's Delight's recipes couldn't be read ({}): its stations aren't machines", ex.toString());
        }
        withOthers = all = List.copyOf(out);
        LOGGER.info("Concord: {} machine recipes with other mods' stations", all.size());
        return all;
    }

    /** Concord's own recipes, from its files: what its JEI pages show (another mod's stations have that mod's pages). */
    public static List<Recipe> own() {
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
