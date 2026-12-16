package dev.concord.compat;

import dev.concord.sim.process.Recipe;
import dev.concord.structure.Machine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;

import java.util.List;

/**
 * Farmer's Delight's stations as workshop machines, if that mod is in the game: its cooking pot is
 * one a workshop's workers stock and empty, its cutting board one they work at, and their recipes
 * are read as Concord's. Without the mod
 * there are none, and nothing here names its classes: that's {@link FarmersDelight}, which is never
 * loaded unless the mod is.
 */
public final class Kitchen {
    private static final boolean PRESENT = net.neoforged.fml.ModList.get().isLoaded("farmersdelight");

    private Kitchen() {
    }

    public static boolean present() {
        return PRESENT;
    }

    public static void register(IEventBus bus) {
        if (PRESENT) FarmersDelight.register(bus);
    }

    /** The mod's recipes as machine recipes, from the server's own list (so a datapack's are in). */
    public static List<Recipe> recipes(MinecraftServer server) {
        return PRESENT ? FarmersDelight.recipes(server) : List.of();
    }

    /**
     * A station's recipes as they'd be made now: an ingredient that could be any of several items
     * (any raw beef, any cabbage) is one there's enough of (have: in the machine and in stock; held:
     * in the machine), so a kitchen cooks with what it has. Others' recipes come back as they are.
     */
    public static List<Recipe> fitted(List<Recipe> recipes, java.util.function.ToLongFunction<String> have, java.util.Map<String, Integer> held) {
        if (!PRESENT) return recipes;
        List<Recipe> out = new java.util.ArrayList<>(recipes.size());
        for (Recipe r : recipes) out.add(FarmersDelight.fitted(r, have, held));
        return out;
    }

    /** One of the mod's stations as a machine, or null: not one, or the mod isn't there. */
    public static Machine machine(Level level, BlockPos pos) {
        return PRESENT && !level.isClientSide ? FarmersDelight.machine(level, pos) : null;
    }
}
