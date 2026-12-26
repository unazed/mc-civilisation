package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.PenBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Pens;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.concord.gametest.Yard.Step.until;

/**
 * A herder's work in a real world, with a body and without one, through the one plan (HerderWork):
 * a fenced pen of nine blocks of grass on the open ground, six cows and two pigs in it, wheat and
 * carrots in the stockpile. The herder fills its trough to two days of each (the cows' 48 wheat,
 * the pigs' 8 carrots); meanwhile the cows graze, and a block of its grass goes to dirt.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class HerderTests {
    private HerderTests() {
    }

    private static final BlockPos PEN = new BlockPos(4, 0, 10);
    private static final int WHEAT = 64, CARROTS = 16;

    private static String state(Yard y, VillagerRecord v) {
        ConcordData.Pen kept = y.data.penOf(y.dim, y.abs(PEN));
        return String.format(java.util.Locale.ROOT, "pen %s, %d grass, herd %s, trough %s, fed %s, stockpile %d wheat %d carrots, %s: %s",
                Pens.state(y.level, y.abs(PEN)), Pens.grass(y.level, y.abs(PEN)).size(), Pens.herd(y.level, y.abs(PEN)).keySet().stream().map(k -> k.id()).toList(),
                kept == null ? "none" : kept.fodder, kept == null ? "none" : kept.fed, y.stocked(Items.WHEAT), y.stocked(Items.CARROT),
                v.name(), Pens.status(y.level, v, y.abs(PEN)));
    }

    private static void round(GameTestHelper helper, boolean bodies, String name) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return;
        // Grass from 4 to 8 by 8 to 12, a fence on its edge with a gate in it, the pen's block in the west side facing in: nine blocks inside.
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            helper.setBlock(new BlockPos(x, -1, z), Blocks.GRASS_BLOCK);
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        helper.setBlock(new BlockPos(6, 0, 8), Blocks.OAK_FENCE_GATE);
        y.place(PEN, ConcordRegistry.PEN.get());
        helper.setBlock(PEN, ConcordRegistry.PEN.get().defaultBlockState().setValue(PenBlock.FACING, Direction.EAST));
        Pens.forget(y.level, y.abs(PEN));
        for (int i = 0; i < 6; i++) helper.spawnWithNoFreeWill(EntityType.COW, new BlockPos(5 + i % 3, 0, 9 + i / 3));
        for (int i = 0; i < 2; i++) helper.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(5 + i, 0, 11));
        helper.spawnWithNoFreeWill(EntityType.SHEEP, new BlockPos(7, 0, 11));
        y.stock(Items.BUCKET, 6);
        y.stock(Items.WHEAT, WHEAT);
        y.stock(Items.CARROT, CARROTS);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        y.run(until("the herd's in the pen", 100, () -> Pens.herd(y.level, y.abs(PEN)).size() == 3 ? null : state(y, v))
                        .then(() -> y.staff(PEN, v)),
                until("the trough filled to two days of each", 1500, () -> {
                    String e = y.embodied(v);
                    if (e != null) return e;
                    return y.stocked(Items.WHEAT) == WHEAT - 52 && y.stocked(Items.CARROT) == CARROTS - 8 ? null : state(y, v);
                }),
                until("a block of its grass grazed to dirt", 1500, () -> Pens.grass(y.level, y.abs(PEN)).size() < 9 ? null : state(y, v)),
                // They go in through the gate: each cow milked into a bucket from the stockpile, the sheep shorn, all of it carried in.
                until("six buckets of milk and the sheep's wool in the stockpile", 3000, () -> y.stocked(Items.MILK_BUCKET) == 6
                        && y.stocked(Items.BUCKET) == 0 && y.stocked(Items.WHITE_WOOL) >= 1 ? null
                        : state(y, v) + ", " + y.stocked(Items.MILK_BUCKET) + " milk, " + y.stocked(Items.WHITE_WOOL) + " wool")
                        .then(() -> y.log("round: %s", state(y, v))));
    }

    /** Two cows told to be three are paired off and calve; told to be none, both grown ones are slaughtered and the beef comes in. */
    @GameTest(template = Yard.TEMPLATE, batch = "herder_keep", timeoutTicks = 7000)
    public static void aHerderBreedsACowUpToTheNumberKeptAndSlaughtersOverIt(GameTestHelper helper) {
        Yard y = Yard.found(helper, true, "pen keep");
        if (y == null) return;
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            helper.setBlock(new BlockPos(x, -1, z), Blocks.GRASS_BLOCK);
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        helper.setBlock(new BlockPos(6, 0, 8), Blocks.OAK_FENCE_GATE);
        y.place(PEN, ConcordRegistry.PEN.get());
        helper.setBlock(PEN, ConcordRegistry.PEN.get().defaultBlockState().setValue(PenBlock.FACING, Direction.EAST));
        Pens.forget(y.level, y.abs(PEN));
        helper.spawn(EntityType.COW, new BlockPos(5, 0, 9));
        helper.spawn(EntityType.COW, new BlockPos(7, 0, 11));
        y.stock(Items.WHEAT, WHEAT);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        java.util.function.Supplier<String> cows = () -> {
            int grown = 0, young = 0;
            for (var a : Pens.herd(y.level, y.abs(PEN)).getOrDefault(dev.concord.sim.Husbandry.COW, java.util.List.of())) {
                if (a.isBaby()) young++;
                else grown++;
            }
            return grown + " grown " + young + " young";
        };
        y.run(until("the cows are in the pen", 100, () -> cows.get().equals("2 grown 0 young") ? null : state(y, v))
                        .then(() -> {
                            y.staff(PEN, v);
                            y.data.pen(y.dim, y.abs(PEN)).keep.put("cow", 3);
                        }),
                until("a calf", 3000, () -> {
                    String e = y.embodied(v);
                    if (e != null) return e;
                    return cows.get().equals("2 grown 1 young") ? null : cows.get() + ", " + state(y, v);
                }).then(() -> y.data.pen(y.dim, y.abs(PEN)).keep.put("cow", 0)),
                until("both grown cows slaughtered and their beef in the stockpile", 3000,
                        () -> cows.get().equals("0 grown 1 young") && y.stocked(Items.BEEF) >= 2 ? fed(y)
                                : cows.get() + ", " + y.stocked(Items.BEEF) + " beef, " + state(y, v)));
    }

    /** Whether the wheat its herder put in the trough is in the pen's books, for what the pen gives. */
    private static String fed(Yard y) {
        var day = dev.concord.data.EconomyData.get(y.level.getServer()).colony(y.settlement.colonyId()).farms.get(y.abs(PEN).asLong());
        return day != null && day.keeps && day.used.getOrDefault("minecraft:wheat", 0.0) > 0 && day.crops.containsKey("minecraft:beef") ? null
                : "the pen's books: " + (day == null ? "none" : day.used + ", " + day.crops.keySet());
    }

    @GameTest(template = Yard.TEMPLATE, batch = "herder_body", timeoutTicks = 7000)
    public static void aHerderFeedsMilksAndShearsWithABody(GameTestHelper helper) {
        round(helper, true, "pen, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "herder_unseen", timeoutTicks = 7000)
    public static void aHerderFeedsMilksAndShearsWithoutABody(GameTestHelper helper) {
        round(helper, false, "pen, unseen");
    }

    /** Two goats and three rabbits told to be none: the goats are milked, the rabbits slaughtered, and it all comes in. */
    @GameTest(template = Yard.TEMPLATE, batch = "herder_others", timeoutTicks = 7000)
    public static void aHerderMilksGoatsAndSlaughtersRabbits(GameTestHelper helper) {
        Yard y = Yard.found(helper, true, "pen others");
        if (y == null) return;
        for (int x = 4; x <= 8; x++) for (int z = 8; z <= 12; z++) {
            helper.setBlock(new BlockPos(x, -1, z), Blocks.GRASS_BLOCK);
            if (x == 4 || x == 8 || z == 8 || z == 12) helper.setBlock(new BlockPos(x, 0, z), Blocks.OAK_FENCE);
        }
        helper.setBlock(new BlockPos(6, 0, 8), Blocks.OAK_FENCE_GATE);
        y.place(PEN, ConcordRegistry.PEN.get());
        helper.setBlock(PEN, ConcordRegistry.PEN.get().defaultBlockState().setValue(PenBlock.FACING, Direction.EAST));
        Pens.forget(y.level, y.abs(PEN));
        for (int i = 0; i < 2; i++) helper.spawnWithNoFreeWill(EntityType.GOAT, new BlockPos(5 + 2 * i, 0, 9)).setBaby(false);
        for (int i = 0; i < 3; i++) helper.spawnWithNoFreeWill(EntityType.RABBIT, new BlockPos(5 + i, 0, 11)).setBaby(false);
        y.stock(Items.BUCKET, 2);
        y.stock(Items.WHEAT, WHEAT);
        y.stock(Items.CARROT, CARROTS);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        java.util.function.IntSupplier rabbits = () -> Pens.herd(y.level, y.abs(PEN)).entrySet().stream()
                .filter(e -> e.getKey().id().equals("minecraft:rabbit")).mapToInt(e -> e.getValue().size()).sum();
        y.run(until("the herd's in the pen", 100, () -> Pens.herd(y.level, y.abs(PEN)).size() == 2 ? null : state(y, v))
                        .then(() -> {
                            y.staff(PEN, v);
                            y.data.pen(y.dim, y.abs(PEN)).keep.put("minecraft:rabbit", 0);
                        }),
                until("both goats milked, the rabbits slaughtered", 4000, () -> y.stocked(Items.MILK_BUCKET) == 2 && rabbits.getAsInt() == 0 ? null
                        : y.stocked(Items.MILK_BUCKET) + " milk, " + rabbits.getAsInt() + " rabbits, " + state(y, v)));
    }
}
