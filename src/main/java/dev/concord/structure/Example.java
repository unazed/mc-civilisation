package dev.concord.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A structure as an example build (sim/forecast has a Blueprint of its own) (the owner's ask, 2026-12-11): what JEI shows for it, turned and
 * peeled by the layer, and what a game test sets down and asks the game about, so a preview the game
 * wouldn't take fails the build. Its blocks are counted from its low corner (0, 0, 0).
 *
 * @param id     the structure ("concord.example.<id>" names it); one id's examples are its sizes
 * @param size   which size this is, as it's written ("3 × 3 × 2"; "" for the only one)
 * @param icon   the block a player thinks of as it (its controller)
 * @param blocks each block and its state, in the order they're set down
 * @param check  the game's own word on it, once it stands in a world
 */
public record Example(String id, String size, Item icon, Map<BlockPos, BlockState> blocks, Check check) {
    /** What's wrong with an example set down at a corner (its 0, 0, 0), as the game sees it, or null if it takes it. */
    public interface Check {
        String problem(ServerLevel level, BlockPos corner);
    }

    /** How far it reaches each way (blocks): x, y, z. */
    public int[] reach() {
        int x = 0, y = 0, z = 0;
        for (BlockPos p : blocks.keySet()) {
            x = Math.max(x, p.getX() + 1);
            y = Math.max(y, p.getY() + 1);
            z = Math.max(z, p.getZ() + 1);
        }
        return new int[]{x, y, z};
    }

    /** What it's built of: each block's item and how many, most first as they were set down. */
    public Map<Item, Integer> needs() {
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (BlockState s : blocks.values()) {
            Item item = Examples.item(s);
            if (item != Items.AIR) out.merge(item, Examples.count(s), Integer::sum);
        }
        return out;
    }
}
