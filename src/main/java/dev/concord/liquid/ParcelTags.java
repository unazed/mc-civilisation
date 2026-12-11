package dev.concord.liquid;

import dev.concord.sim.flows.Parcel;
import net.minecraft.nbt.CompoundTag;

/**
 * A parcel, or a list of numbers, kept in a block entity's tag: exactly, as the bits of each
 * number. One place, because each block wrote the loop out for itself (eight times) and what a
 * parcel is kept as is then one thing to change. A parcel is kept as {@link Parcel#kept}: its
 * mass, its temperature and its shares; its fluid is whoever keeps it's to know, and it comes
 * back under the outside's pressure.
 */
public final class ParcelTags {
    private ParcelTags() {
    }

    public static void doubles(CompoundTag tag, String key, double[] values) {
        long[] bits = new long[values.length];
        for (int i = 0; i < bits.length; i++) bits[i] = Double.doubleToLongBits(values[i]);
        tag.putLongArray(key, bits);
    }

    /** The numbers kept under a key (none: an empty list). */
    public static double[] doubles(CompoundTag tag, String key) {
        long[] bits = tag.getLongArray(key);
        double[] out = new double[bits.length];
        for (int i = 0; i < out.length; i++) out[i] = Double.longBitsToDouble(bits[i]);
        return out;
    }

    public static void put(CompoundTag tag, String key, Parcel parcel) {
        doubles(tag, key, parcel.kept());
    }

    /** Whether a parcel is kept under a key. */
    public static boolean has(CompoundTag tag, String key) {
        return tag.getLongArray(key).length >= 2;
    }

    /** The parcel of a fluid kept under a key (none kept: none of it). */
    public static Parcel get(CompoundTag tag, String key, String fluid) {
        return Parcel.kept(fluid, doubles(tag, key));
    }
}
