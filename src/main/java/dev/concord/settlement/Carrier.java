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

    /** The most a villager carries (items). It's kept here, by the hands taking things in, never by whoever hands them over. */
    static int limit() {
        return dev.concord.ConcordConfig.FARM_CARRY.get();
    }

    /** How many more items they can take. */
    default int room() {
        return Math.max(0, limit() - carriedCount());
    }

    /** Whether so many more go in their hands. */
    default boolean fits(int items) {
        return items <= room();
    }

    /** Picks up as much as there's room for (copies), in the order given; what there wasn't room for comes back (copies). */
    default List<ItemStack> carry(List<ItemStack> items) {
        int room = room();
        List<ItemStack> in = new java.util.ArrayList<>(), left = new java.util.ArrayList<>();
        for (ItemStack s : items) {
            if (s.isEmpty()) continue;
            int n = Math.min(room, s.getCount());
            if (n > 0) in.add(s.copyWithCount(n));
            if (n < s.getCount()) left.add(s.copyWithCount(s.getCount() - n));
            room -= n;
        }
        if (!in.isEmpty()) hold(in);
        return left;
    }

    /** As {@link #carry}, at a place: what there wasn't room for is left lying there, never in their hands. */
    default void collect(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at, List<ItemStack> items) {
        for (ItemStack s : carry(items)) if (level.isLoaded(at)) net.minecraft.world.level.block.Block.popResource(level, at, s);
    }

    /** Puts items in their hands with no limit asked (copies): only for a load that was already theirs (hands kept without a body, given to the body). */
    void hold(List<ItemStack> items);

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
