package dev.concord.item;

import net.minecraft.world.item.ItemStack;

/** The tools that read a block (tachometer, thermometer, pressure gauge): a machine lets them through instead of opening its screen. */
public final class Instruments {
    private Instruments() {
    }

    public static boolean reads(ItemStack stack) {
        return stack.is(dev.concord.ConcordRegistry.TACHOMETER.get()) || stack.is(dev.concord.ConcordRegistry.THERMOMETER.get())
                || stack.is(dev.concord.ConcordRegistry.PRESSURE_GAUGE.get());
    }
}
