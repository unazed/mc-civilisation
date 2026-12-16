package dev.concord.settlement;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Putting produce into a settlement's stockpiles. A haul goes in whole or not at all: if the
 * stockpiles wouldn't take every item, nothing is harvested.
 */
public final class Haul {
    private Haul() {
    }

    /**
     * Whether the stockpiles could take all of these, put in as storing them would (each into the
     * containers kept for it, then the free ones): tried against a stand-in of every container, so
     * two goods after the same free slots aren't both counted in.
     */
    public static boolean fits(List<Stockpile> stockpiles, List<ItemStack> items) {
        List<List<Stockpile.Trial>> trials = new ArrayList<>();
        for (Stockpile sp : stockpiles) trials.add(sp.trials());
        for (ItemStack it : items) {
            if (it.isEmpty()) continue;
            int left = it.getCount();
            for (List<Stockpile.Trial> one : trials) { // a stockpile at a time, as store() goes
                for (int pass = 0; pass < 2 && left > 0; pass++) {
                    for (Stockpile.Trial t : one) {
                        if (left <= 0) break;
                        if (pass == 0 ? t.kept(it) : t.free()) left = t.put(it, left);
                    }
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
}
