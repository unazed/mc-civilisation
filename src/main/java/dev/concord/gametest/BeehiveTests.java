package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.BeehiveDoorBlock;
import dev.concord.block.BeehiveOvenBlockEntity;
import dev.concord.block.CoalBedBlock;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Beehives;
import dev.concord.sim.Coking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A beehive coke oven in the world, coked through the heat model: a brick chamber 3 × 3 × 2, nine
 * full coal beds on its floor, a door, a top with three flues over it, its walls hot from a last
 * charge (as a running oven's are), lit and left until it's done. Logs what it measured ("beehive test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class BeehiveTests {
    private BeehiveTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos TOP = new BlockPos(3, 4, 3);
    private static final int MINUTES = 40;

    /** Walls of firebrick round x, z 1–5, y 1–4; full coal beds on the chamber's floor; a door west at its floor; the top and its flue. */
    private static void build(GameTestHelper helper) {
        for (int x = 1; x <= 5; x++) for (int y = 1; y <= 4; y++) for (int z = 1; z <= 5; z++) {
            boolean inside = x >= 2 && x <= 4 && z >= 2 && z <= 4 && y >= 2 && y <= 3;
            helper.setBlock(new BlockPos(x, y, z), !inside ? ConcordRegistry.FIREBRICKS.get().defaultBlockState()
                    : y == 2 ? ConcordRegistry.COAL_BED.get().defaultBlockState().setValue(CoalBedBlock.LAYERS, Coking.FULL) : Blocks.AIR.defaultBlockState());
        }
        helper.setBlock(new BlockPos(1, 3, 3), ConcordRegistry.BEEHIVE_DOOR.get().defaultBlockState().setValue(BeehiveDoorBlock.FACING, Direction.WEST));
        helper.setBlock(TOP, ConcordRegistry.BEEHIVE_OVEN.get().defaultBlockState());
        for (int i = 1; i <= 3; i++) Build.flue(helper, TOP.above(i), Direction.DOWN, Direction.UP);
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * MINUTES)
    public static void aHotOvenOfCoalCokesThroughItsFlue(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(TOP);
        ConcordData data = ConcordData.get(level.getServer());
        double[] seen = {-273, 0}; // hottest (°C), the most air (kg/s)
        int[] second = {0};
        helper.runAfterDelay(60, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            k.warm(Coking.IGNITES + 100);
            Beehives.forget(level, top);
            String why = Beehives.light(level, data, top);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        helper.succeedWhen(() -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            Coking.Burn b = k.burn();
            if (level.getGameTime() % 20 == 0 && b.phase != Coking.Phase.UNLIT) {
                second[0]++;
                seen[0] = Math.max(seen[0], k.temperature() - 273.15);
                seen[1] = Math.max(seen[1], k.air());
            }
            if (b.phase != Coking.Phase.DONE) helper.fail("not done yet: " + b.phase + " at " + Math.round(k.temperature() - 273.15) + " °C");
            int items = b.items();
            Measured.record("beehive.burn.seconds", second[0]);
            Measured.record("beehive.coal", 144);
            Measured.record("beehive.coke", items);
            LOG.info("beehive test: 144 coal, hottest {} °C, done after {} s, walls {} °C, most air {} g/s, {} coke",
                    Math.round(seen[0]), second[0], Math.round(k.walls() - 273.15), Math.round(seen[1] * 1000), items);
            // As hot as its flue draws (measured 2026-12-10, at 1/1500 a second at 1000 °C: 800 °C at most,
            // done after 2016 s, 88 coke, walls 714 °C after).
            Build.between(helper, "its hottest (°C)", seen[0], 700, 1300);
            // 144 coal, 91 kg of it fixed carbon and ash: a beehive gives some 60% of its coal (86).
            Build.between(helper, "coke from 144 coal", items, 70, 92);
        });
    }

    /**
     * A cold oven lit with its door opened, drying its charge at 100 °C: its air steady. (Its steam up
     * the flue choked the next second's air, which swung 130 to 50 g/s a second before its air was
     * eased toward its flue's draw.)
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 400)
    public static void aDryingOvenDrawsItsAirSteadily(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos top = helper.absolutePos(TOP);
        ConcordData data = ConcordData.get(level.getServer());
        java.util.List<Double> air = new java.util.ArrayList<>();
        helper.runAfterDelay(40, () -> {
            helper.setBlock(new BlockPos(1, 3, 3), helper.getBlockState(new BlockPos(1, 3, 3)).setValue(BeehiveDoorBlock.OPEN, true));
            Beehives.forget(level, top);
            String why = Beehives.light(level, data, top);
            if (why != null) helper.fail("it wouldn't light: " + why);
        });
        Build.eachTick(helper, () -> {
            BeehiveOvenBlockEntity k = helper.getBlockEntity(TOP);
            if (level.getGameTime() % 20 == 0 && k.burn().phase != Coking.Phase.UNLIT && k.burn().drying()) air.add(k.air() * 1000);
        });
        helper.runAfterDelay(20 * 380, () -> {
            if (air.size() < 60) helper.fail("it dried for only " + air.size() + " s");
            double swing = 0;
            for (int i = 1; i < air.size(); i++) swing += Math.abs(air.get(i) - air.get(i - 1));
            Build.between(helper, "its air's change a second while it dries (g/s)", swing / (air.size() - 1), 0, 5);
            helper.succeed();
        });
    }
}
