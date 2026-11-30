package dev.concord.settlement;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Putting produce into a settlement's stockpiles. A haul goes in whole or not at all: if the
 * stockpiles wouldn't take every item, nothing is harvested.
 */
public final class Haul {
    private Haul() {
    }

    /** Whether the stockpiles could take all of these (each item type into its own or a free container). */
    public static boolean fits(List<Stockpile> stockpiles, List<ItemStack> items) {
        List<ItemStack> types = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        for (ItemStack it : items) {
            if (it.isEmpty()) continue;
            int i = indexOf(types, it);
            if (i < 0) {
                types.add(it.copyWithCount(1));
                counts.add((long) it.getCount());
            } else {
                counts.set(i, counts.get(i) + it.getCount());
            }
        }
        Set<Stockpile.Slot> used = new HashSet<>();
        for (int i = 0; i < types.size(); i++) {
            ItemStack item = types.get(i);
            long left = counts.get(i);
            for (Stockpile sp : stockpiles) left -= sp.spare(item);
            for (Stockpile sp : stockpiles) {
                for (Stockpile.Slot s : sp.freeSlots()) {
                    if (left <= 0) break;
                    if (used.add(s)) left -= s.capacity(item);
                }
            }
            if (left > 0) return false;
        }
        return true;
    }

    /** Stores the items (call {@link #fits} first); returns the container that took the most, or null. */
    public static net.minecraft.core.BlockPos store(List<Stockpile> stockpiles, List<ItemStack> items) {
        net.minecraft.core.BlockPos most = null;
        int mostN = 0;
        for (ItemStack it : items) {
            ItemStack left = it;
            for (Stockpile sp : stockpiles) {
                if (left.isEmpty()) break;
                int before = left.getCount();
                left = sp.insert(left);
                int took = before - left.getCount();
                if (took > mostN && sp.lastFilled() != null) {
                    mostN = took;
                    most = sp.lastFilled();
                }
            }
        }
        return most;
    }

    private static int indexOf(List<ItemStack> types, ItemStack it) {
        for (int i = 0; i < types.size(); i++) {
            if (ItemStack.isSameItemSameComponents(types.get(i), it)) return i;
        }
        return -1;
    }
}
