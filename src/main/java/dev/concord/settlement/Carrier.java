package dev.concord.settlement;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

/**
 * A worker's hands: a body in the world (ConcordVillager), or a villager without one (Unseen),
 * whose load is kept in the settlement's data. Work plans go through this, so a villager works
 * the same with a body or without.
 */
public interface Carrier {
    /** The villager (their record's id). */
    UUID who();

    /** What they're carrying (copies). */
    List<ItemStack> carried();

    default int carriedCount() {
        int n = 0;
        for (ItemStack s : carried()) n += s.getCount();
        return n;
    }

    /** Picks up items to carry (copies). */
    void carry(List<ItemStack> items);

    /** Takes up to n of an item out of what they carry. */
    List<ItemStack> uncarry(Item item, int n);

    /** Their load as a sower's hand: seed is planted out of what they carry. */
    default Planting.Hand asHand() {
        Carrier self = this;
        return new Planting.Hand() {
            @Override
            public List<ItemStack> holding() {
                return self.carried();
            }

            @Override
            public boolean useUp(Item seed) {
                return !self.uncarry(seed, 1).isEmpty();
            }
        };
    }

    /** A swing of the arm, for a body to be seen working; nothing without one. */
    default void gesture() {
    }
}
