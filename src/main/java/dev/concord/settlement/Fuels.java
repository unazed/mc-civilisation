package dev.concord.settlement;

import dev.concord.data.ConcordData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.Set;

/** Furnace fuels as structures burn them: what an item burns for, and each structure's allow-list. */
public final class Fuels {
    private Fuels() {
    }

    /** The fuels a structure may burn (item ids, in priority order): its fuel group's allowed members. */
    public static Set<String> allowed(ServerLevel level, ConcordData data, BlockPos controller) {
        return new java.util.LinkedHashSet<>(Groups.allowed(level, data, controller, Groups.FUEL));
    }

    /** What an item burns for in a furnace (ticks), or 0: not a fuel, or one that leaves something behind (a lava bucket). */
    public static int burn(Item item) {
        ItemStack one = new ItemStack(item);
        return one.hasCraftingRemainingItem() ? 0 : Math.max(0, one.getBurnTime(RecipeType.SMELTING));
    }
}
