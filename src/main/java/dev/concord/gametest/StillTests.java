package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.StillReceiverBlock;
import dev.concord.block.StillReceiverBlockEntity;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * A tar still in the world, run by itself: its pot over a firebox of planks, tar from a source against
 * its west side, its worm east of it with water from a source under it, a receiver for each cut round
 * the worm, a pitch bay south of the pot. The tar stops after 80 s (40 kg): the pot shuts its cock with
 * what it has, heats, and its first cut comes over through the worm into the light oil's receiver.
 * Logs what it measured ("still test ...").
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class StillTests {
    private StillTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final BlockPos POT = new BlockPos(2, 2, 2), FIRE = POT.below(), TAR = POT.west(), WORM = POT.east(), BAY = POT.south();

    private static void build(GameTestHelper helper) {
        Build.firebox(helper, FIRE, Items.OAK_PLANKS, 64);
        helper.setBlock(POT, ConcordRegistry.TAR_STILL.get().defaultBlockState());
        helper.setBlock(TAR, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity tar = helper.getBlockEntity(TAR);
        tar.set("tar", 0.5, 100e3, 15);
        helper.setBlock(WORM, ConcordRegistry.STILL_WORM.get().defaultBlockState());
        helper.setBlock(WORM.below(), ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity water = helper.getBlockEntity(WORM.below());
        water.set("water", 1.0, 100e3, 15);
        BlockPos[] receivers = {WORM.east(), WORM.north(), WORM.south(), WORM.above()};
        for (int i = 0; i < receivers.length; i++) {
            helper.setBlock(receivers[i], ConcordRegistry.STILL_RECEIVER.get().defaultBlockState().setValue(StillReceiverBlock.CUT, i));
        }
        helper.setBlock(BAY, ConcordRegistry.PITCH_BAY.get().defaultBlockState());
    }

    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * 15)
    public static void aStillRunByItselfTakesItsFirstCutIntoItsReceiver(GameTestHelper helper) {
        build(helper);
        var level = helper.getLevel();
        BlockPos pot = helper.absolutePos(POT);
        ConcordData data = ConcordData.get(level.getServer());
        data.setAutomatic(SettlementService.dimensionId(level), pot, true);
        double[] seen = new double[4]; // most charged (kg), hottest pot (°C), most cooling water (kg/s), most light oil held (kg)
        helper.runAfterDelay(20 * 80, () -> helper.setBlock(TAR, Blocks.AIR.defaultBlockState()));
        helper.succeedWhen(() -> {
            TarStillBlockEntity t = helper.getBlockEntity(POT);
            StillReceiverBlockEntity light = helper.getBlockEntity(WORM.east());
            seen[0] = Math.max(seen[0], t.batch().charge);
            seen[1] = Math.max(seen[1], t.batch().kelvin - 273.15);
            seen[2] = Math.max(seen[2], t.water());
            seen[3] = Math.max(seen[3], light.held());
            if (seen[0] < dev.concord.block.TarStillBlockEntity.LEAST || t.charging() || seen[3] < 0.05) {
                helper.fail(String.format("not yet: charged %.1f kg (charging %s), pot %.0f °C, head %.0f °C, %.1f kW, water %.0f g/s, light oil %.2f kg, spilt %.1f g/s, lost %.1f g/s",
                        seen[0], t.charging(), seen[1], t.batch().head(), t.heat() / 1000, seen[2] * 1000, seen[3], t.spilt() * 1000, t.vapourLost() * 1000));
            }
            LOG.info("still test: charged {} kg, pot {} °C, {} kW, cooling water {} g/s, light oil {} kg",
                    String.format("%.1f", seen[0]), Math.round(seen[1]), Math.round(t.heat() / 1000), Math.round(seen[2] * 1000), String.format("%.2f", seen[3]));
            // It condensed what came over: none lost for want of water, none spilt.
            Build.between(helper, "vapour lost (g/s)", t.vapourLost() * 1000, 0, 1);
            Build.between(helper, "spilt (g/s)", t.spilt() * 1000, 0, 1);
        });
    }

    /**
     * A still worked by hand (nobody comes) on a gas burner: coal gas from a source west of the burner,
     * its flue east and up, tar for 40 s from a source north of the pot. The cock shuts once the tar
     * stops, and the burner, lit by the gas, heats the pot by contact.
     */
    @GameTest(template = Build.ROOM, timeoutTicks = 20 * 60 * 4)
    public static void aGasBurnerHeatsAStillOnIt(GameTestHelper helper) {
        BlockPos burner = new BlockPos(2, 1, 2), pot = burner.above(), tar = pot.north();
        helper.setBlock(burner, ConcordRegistry.GAS_BURNER.get().defaultBlockState());
        helper.setBlock(burner.west(), ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity gas = helper.getBlockEntity(burner.west());
        gas.set("coal_gas", 0.01, 3000, 15);
        Build.flue(helper, burner.east(), net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.UP);
        for (int y = 2; y <= 5; y++) Build.flue(helper, new BlockPos(3, y, 2), net.minecraft.core.Direction.DOWN, net.minecraft.core.Direction.UP);
        helper.setBlock(pot, ConcordRegistry.TAR_STILL.get().defaultBlockState());
        helper.setBlock(tar, ConcordRegistry.LIQUID_SOURCE.get().defaultBlockState());
        dev.concord.block.FeedBlockEntity t = helper.getBlockEntity(tar);
        t.set("tar", 0.5, 100e3, 15);
        helper.<TarStillBlockEntity>getBlockEntity(pot).charge(true);
        helper.runAfterDelay(20 * 40, () -> helper.setBlock(tar, Blocks.AIR.defaultBlockState()));
        double[] burnt = new double[1];
        helper.succeedWhen(() -> {
            TarStillBlockEntity still = helper.getBlockEntity(pot);
            dev.concord.block.GasBurnerBlockEntity b = helper.getBlockEntity(burner);
            burnt[0] = Math.max(burnt[0], b.burnt());
            double c = still.batch().kelvin - 273.15;
            if (still.charging() || still.batch().charge < 5 || burnt[0] < 1e-3 || c < 60) {
                helper.fail(String.format("not yet: charged %.1f kg (charging %s), burnt %.1f g/s, burner %.0f °C, pot %.0f °C",
                        still.batch().charge, still.charging(), burnt[0] * 1000, b.temperature() - 273.15, c));
            }
            LOG.info("still test, gas burner: charged {} kg, burnt {} g/s, burner {} °C, pot {} °C",
                    String.format("%.1f", still.batch().charge), Math.round(burnt[0] * 1000), Math.round(b.temperature() - 273.15), Math.round(c));
        });
    }
}
