package dev.concord.gametest;

import dev.concord.ConcordRegistry;
import dev.concord.block.PipeBlock;
import dev.concord.block.TankBlockEntity;
import dev.concord.liquid.Fluids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What game tests build with. A test sets its own blocks in the empty room (structure/empty.nbt,
 * 7 × 9 × 7; tools/gametest/empty.py), at places counted from the room's corner, so what it tests is
 * all there in its code. Blocks are set as the game would leave them (a pipe's sides, a tank's
 * water), not through a player: what a player's click does is tested apart.
 */
final class Build {
    private Build() {
    }

    /** The room every test here is built in. */
    static final String ROOM = "empty";

    /** A 50 mm pipe open on these sides. */
    static void pipe(GameTestHelper helper, BlockPos at, Direction... open) {
        BlockState s = ConcordRegistry.PIPE_MEDIUM.get().defaultBlockState();
        for (Direction d : open) s = s.setValue(PipeBlock.SIDES.get(d), true);
        helper.setBlock(at, s);
    }

    /** A tank holding so much water (kg; a tank holds a tonne). */
    static void tank(GameTestHelper helper, BlockPos at, double kg) {
        helper.setBlock(at, ConcordRegistry.TANK.get().defaultBlockState());
        TankBlockEntity tank = helper.getBlockEntity(at);
        tank.hold("water", kg, 288.15, new double[Fluids.get("water").shares()]);
        dev.concord.liquid.Liquids.changed(helper.getLevel(), helper.absolutePos(at));
    }

    /** The water in a tank (kg), as its block last had it written (once a second). */
    static double water(GameTestHelper helper, BlockPos at) {
        TankBlockEntity tank = helper.getBlockEntity(at);
        return tank.mass();
    }

    /** A 0.2 m flue open on these sides. */
    static void flue(GameTestHelper helper, BlockPos at, Direction... open) {
        BlockState s = ConcordRegistry.FLUE_MEDIUM.get().defaultBlockState();
        for (Direction d : open) s = s.setValue(dev.concord.block.FlueBlock.SIDES.get(d), true);
        helper.setBlock(at, s);
    }

    /** A firebox, its mouth north, with so many of a fuel in it: one that kindles (planks) lights by itself. */
    static dev.concord.block.FireboxBlockEntity firebox(GameTestHelper helper, BlockPos at, net.minecraft.world.item.Item fuel, int count) {
        helper.setBlock(at, ConcordRegistry.FIREBOX.get().defaultBlockState());
        dev.concord.block.FireboxBlockEntity box = helper.getBlockEntity(at);
        box.put(dev.concord.block.FireboxBlockEntity.FUEL, new net.minecraft.world.item.ItemStack(fuel, count));
        dev.concord.heat.Flues.changed(helper.getLevel(), helper.absolutePos(at));
        return box;
    }

    /** What a fire did while it was watched: its hottest (°C), and its draught (Pa) and the air through its flue then. */
    static final class Fire {
        double peak = -273, draught = Double.NaN, choke;
        int at, left;
        boolean lit;

        @Override
        public String toString() {
            return String.format(java.util.Locale.ROOT, "peak %.0f °C after %d s (grate %.0f%% choked then), draught %.1f Pa, lit %s, fuel left %d",
                    peak, at, choke * 100, draught, lit, left);
        }
    }

    /** Watches a firebox once a second for so many seconds, then hands over what it saw. */
    static void watch(GameTestHelper helper, dev.concord.block.FireboxBlockEntity box, int seconds, java.util.function.Consumer<Fire> then) {
        Fire fire = new Fire();
        for (int s = 1; s <= seconds; s++) {
            int second = s;
            helper.runAfterDelay(20L * s, () -> {
                fire.lit |= box.lit();
                double c = box.temperature() - 273.15;
                if (c > fire.peak) {
                    fire.peak = c;
                    fire.draught = box.draught();
                    fire.at = second;
                    fire.choke = box.choke();
                }
                fire.left = box.count(dev.concord.block.FireboxBlockEntity.FUEL);
            });
        }
        helper.runAfterDelay(20L * seconds + 1, () -> then.accept(fire));
    }

    /** Fails the test unless the value is within the bounds. */
    static void between(GameTestHelper helper, String what, double value, double low, double high) {
        if (!(value >= low && value <= high)) {
            helper.fail(what + " was " + String.format(java.util.Locale.ROOT, "%.1f", value) + ", expected " + low + " to " + high);
        }
    }

    /**
     * A task run every tick of a test until it's done, in place of the helper's onEachTick: that one
     * puts the task down once for every tick up to the test's timeout, and the game looks through all of
     * them every tick, so a test with an hour's timeout made every tick of the tests' server 15 ms slower
     * (found by spark, 2026-12-11: 92% of a tick). This is one listener on the server's tick.
     */
    static void eachTick(GameTestHelper helper, Runnable task) {
        var info = helper.testInfo;
        var bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS;
        Object[] me = new Object[1];
        java.util.function.Consumer<net.neoforged.neoforge.event.tick.ServerTickEvent.Post> each = e -> {
            if (info.isDone()) {
                bus.unregister(me[0]);
                return;
            }
            if (!info.hasStarted()) return;
            try {
                task.run();
            } catch (Exception ex) {
                info.fail(ex);
            }
        };
        me[0] = each;
        bus.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, each);
    }
}
