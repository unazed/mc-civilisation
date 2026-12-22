package dev.concord.structure;

import net.minecraft.world.item.ItemStack;

import java.util.Map;

/**
 * A workshop's machine as its workers and its task board see it, whatever kind it is: what it holds
 * by item id, the room it has for an item, putting in and taking out, and for a hand machine (one a
 * worker turns: a quern without a shaft) whether a batch can start and being worked.
 */
public interface Machine {
    /** The machine at a place: one of Concord's, or another mod's station that counts as one (compat/Kitchen); null if none. */
    static Machine at(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof Machine m) return m;
        return dev.concord.compat.Kitchen.machine(level, pos);
    }

    /** The recipe its workshop has it on now (told when the flow is worked out), for one that has to know: most don't. */
    default void recipe(dev.concord.sim.process.Recipe recipe) {
    }

    Map<String, Integer> holds();

    /** How many more of an item it can take (0: none, or not something it takes). */
    int room(String item);

    /** Puts up to n of an item in; how many went in. */
    int put(ItemStack stack);

    /** Takes up to n of an item out. */
    ItemStack take(String item, int n);

    /** Whether an item in it is an input its recipe has no use for (it was on another when it was brought): {@link #take} gives it back. */
    default boolean stray(String item) {
        return false;
    }

    /** The most a slot holds. */
    int size();

    /** A worker turns it (rather than a shaft, or heat). */
    /**
     * Told by its workshop whether to hold off: there's enough of what it makes (Workshops.enough).
     * Nothing more is brought to it either way; one that keeps a store of its own to draw on (another
     * mod's pot) starts nothing new from it while held.
     */
    default void hold(boolean held) {
    }

    default boolean hand() {
        return false;
    }

    /** A hand machine with a batch it can start: its inputs in, room for its outputs. */
    default boolean ready() {
        return false;
    }

    /** Its effort a second in its recipes' unit, where that isn't a worker's or a shaft's: an oven's heat (W), a firebox's burning (kg/s); NaN otherwise. */
    default double drive() {
        return Double.NaN;
    }

    /** What a shaft driving it puts into its work now (W), or NaN: no shaft drives it. */
    default double shaftPower() {
        return Double.NaN;
    }

    /** Short of a liquid its batch takes, even after filling up from its tanks: it can't start one. */
    default boolean dry() {
        return false;
    }

    /** The litres of fresh water it wants carried to it now (0: none, or it's plumbed: a pipe or a tank against it fills it). */
    default double thirst() {
        return 0;
    }

    /** Whether its water has to be carried to it: it takes some, and nothing against it fills it. */
    default boolean carried() {
        return false;
    }

    /** Pours a pail of water in by hand; the litres that went in. */
    default double pour(dev.concord.sim.flows.Parcel water) {
        return 0;
    }

    /** Worked by hand for so many ticks of effort (skill and productivity in), by who. */
    default void work(double ticks, String who) {
    }
}
