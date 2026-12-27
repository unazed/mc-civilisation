package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.block.QuernBlockEntity;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Stores;
import dev.concord.settlement.WorkshopLines;
import dev.concord.settlement.Workshops;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.concord.gametest.Yard.Step.hold;
import static dev.concord.gametest.Yard.Step.until;

/**
 * A workshop worker in a real world, with a body (WorkGoal) and without one (Unseen), through
 * the one plan (WorkshopWork); each case twice, the same setup and
 * checks. The workshop is a house of its own east of the stockpile's (controller at 12 0 1), with
 * a quern in it at 14 0 1: its recipe (wheat to flour, by hand) is worked out from what the
 * stockpiles hold. The clock is at 09:00 (workshops work any hour).
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class WorkshopTests {
    private WorkshopTests() {
    }

    private static final BlockPos SHOP = new BlockPos(12, 0, 1), QUERN = new BlockPos(14, 0, 1);

    private record Shop(Yard y, VillagerRecord v) {
        QuernBlockEntity quern() {
            return y.helper.getBlockEntity(QUERN);
        }

        int quernWheat() {
            return quern().holds().getOrDefault("minecraft:wheat", 0);
        }

        int quernFlour() {
            return quern().holds().getOrDefault("concord:flour", 0);
        }

        int flour() {
            return y.stocked(ConcordRegistry.FLOUR.get()) + y.holding(v, ConcordRegistry.FLOUR.get()) + quernFlour();
        }

        int wheat() {
            return y.stocked(Items.WHEAT) + y.holding(v, Items.WHEAT) + quernWheat();
        }

        String state() {
            return String.format(java.util.Locale.ROOT, "stockpile %d wheat %d flour, quern %d wheat %d flour, %s holds %s, status %s",
                    y.stocked(Items.WHEAT), y.stocked(ConcordRegistry.FLOUR.get()), quernWheat(), quernFlour(), v.name(),
                    y.hands(v).carried(), Workshops.status(v.id()));
        }
    }

    /** The yard with a workshop (its door walled off outside, if so), so much wheat stocked, and the first villager pinned to it. */
    private static Shop shop(GameTestHelper helper, boolean bodies, String name, int wheat, boolean walled) {
        Yard y = Yard.found(helper, bodies, name);
        if (y == null) return null;
        Yard.house(helper, 11, 0);
        if (walled) {
            for (int x = 12; x <= 14; x++) for (int h = 0; h <= 2; h++) helper.setBlock(new BlockPos(x, h, 5), Blocks.GLASS);
        }
        y.place(SHOP, ConcordRegistry.WORKSHOP.get());
        helper.setBlock(QUERN, ConcordRegistry.QUERN.get());
        if (wheat > 0) y.stock(Items.WHEAT, wheat);
        y.clock(9, 0);
        VillagerRecord v = y.worker();
        y.staff(SHOP, v);
        return new Shop(y, v);
    }

    // ---- fetch, mill, haul ----

    /** Eight wheat in the stockpile: fetched, milled at the quern by hand, and the eight flour carried back. */
    private static void mills(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 8, false);
        if (w == null) return;
        Yard y = w.y();
        y.run(until("milled and stocked", 3000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            boolean done = y.stocked(ConcordRegistry.FLOUR.get()) == 8 && w.wheat() == 0 && w.quernFlour() == 0
                    && y.hands(w.v()).carriedCount() == 0;
            return done ? null : w.state();
        }).then(() -> y.log("milled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_mill_body", timeoutTicks = 3200)
    public static void aWorkshopMillsWheatIntoFlourWithABody(GameTestHelper helper) {
        mills(helper, true, "shop mill, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_mill_unseen", timeoutTicks = 3200)
    public static void aWorkshopMillsWheatIntoFlourWithoutABody(GameTestHelper helper) {
        mills(helper, false, "shop mill, unseen");
    }

    // ---- another mod's hand machine ----

    /**
     * Farmer's Delight's cutting board in the workshop (the test server runs with that mod), six rice
     * panicles stocked: fetched, cut at the board by hand, and six rice and six straw carried back.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_board", timeoutTicks = 3200)
    public static void aWorkshopCutsPaniclesAtACuttingBoard(GameTestHelper helper) {
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var board = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "cutting_board");
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(board)) {
            helper.succeed();
            return;
        }
        net.minecraft.world.item.Item panicle = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "rice_panicle"));
        net.minecraft.world.item.Item rice = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "rice"));
        net.minecraft.world.item.Item straw = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "straw"));
        Shop w = shop(helper, true, "shop board, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        helper.setBlock(QUERN, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(board));
        Workshops.changed();
        y.stock(panicle, 6);
        y.run(until("cut and stocked", 3000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            boolean done = y.stocked(rice) == 6 && y.stocked(straw) == 6 && y.stocked(panicle) == 0 && y.hands(w.v()).carriedCount() == 0;
            return done ? null : String.format(java.util.Locale.ROOT, "stockpile %d panicles %d rice %d straw, board %s, %s holds %s, status %s",
                    y.stocked(panicle), y.stocked(rice), y.stocked(straw), dev.concord.structure.Machine.at(y.level, y.abs(QUERN)).holds(),
                    w.v().name(), y.hands(w.v()).carried(), Workshops.status(w.v().id()));
        }).then(() -> y.log("cut: %d rice, %d straw", y.stocked(rice), y.stocked(straw))));
    }

    /**
     * A cutting board's workshop set to keep two rice, with two in stock and six panicles: nothing's
     * fetched or cut while there's enough; the limit lifted, all six are cut.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_keep", timeoutTicks = 4200)
    public static void aWorkshopStopsMakingWhatThereIsEnoughOf(GameTestHelper helper) {
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var board = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "cutting_board");
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(board)) {
            helper.succeed();
            return;
        }
        net.minecraft.world.item.Item panicle = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "rice_panicle"));
        net.minecraft.world.item.Item rice = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "rice"));
        Shop w = shop(helper, true, "shop keep, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        helper.setBlock(QUERN, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(board));
        y.data.setKeep(y.dim, y.abs(SHOP), "farmersdelight:rice", 2);
        Workshops.changed();
        y.stock(rice, 2);
        y.stock(panicle, 6);
        y.run(until("there", 600, () -> y.embodied(w.v())),
                Yard.Step.hold("left alone", 600, () -> y.stocked(panicle) == 6 ? null : "panicles were fetched with enough rice in stock: " + y.stocked(panicle) + " left")
                        .then(() -> {
                            y.data.setKeep(y.dim, y.abs(SHOP), "farmersdelight:rice", null);
                            Workshops.changed();
                        }),
                until("cut once the limit's lifted", 3000, () -> y.stocked(rice) == 8 && y.stocked(panicle) == 0 ? null
                        : "stockpile " + y.stocked(panicle) + " panicles " + y.stocked(rice) + " rice, status " + Workshops.status(w.v().id())));
    }

    /**
     * Farmer's Delight's cooking pot over a burning firebox in the workshop, on bone broth (a bone and
     * any of glow berries, a mushroom, roots or lichen; written here with glow berries), with four
     * bones, four brown mushrooms and four bowls stocked: the recipe is made with the mushrooms there
     * are, all three fetched and kept beside the pot, put in as whole batches, cooked by the mod over
     * the fire, and four broths carried back.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_pot", timeoutTicks = 4200)
    public static void aWorkshopCooksBrothInAPotWithWhatThereIs(GameTestHelper helper) {
        var items = net.minecraft.core.registries.BuiltInRegistries.ITEM;
        var pot = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "cooking_pot");
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(pot)) {
            helper.succeed();
            return;
        }
        net.minecraft.world.item.Item bone = Items.BONE;
        net.minecraft.world.item.Item cooked = items.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "bone_broth"));
        Shop w = shop(helper, true, "shop pot, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        dev.concord.block.FireboxBlockEntity fire = Build.firebox(helper, QUERN, Items.OAK_PLANKS, 32);
        helper.setBlock(QUERN.above(), net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(pot));
        Workshops.changed();
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(QUERN.above()), "farmersdelight:cooking/bone_broth");
        java.util.function.IntSupplier broth = () -> y.stocked(cooked);
        y.stock(bone, 4);
        y.stock(Items.BROWN_MUSHROOM, 4);
        y.stock(Items.BOWL, 4);
        y.run(until("cooked and stocked", 4000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            boolean done = broth.getAsInt() == 4 && y.stocked(bone) == 0 && y.stocked(Items.BROWN_MUSHROOM) == 0 && y.hands(w.v()).carriedCount() == 0;
            if (done) {
                // What's in the broth is in the day's books with it, but not the bowls it's served in.
                var day = dev.concord.data.EconomyData.get(y.level.getServer()).colony(y.settlement.colonyId()).farms.get(y.abs(SHOP).asLong());
                var in = day == null ? java.util.Map.<String, Double>of() : day.inputs.getOrDefault("farmersdelight:bone_broth", java.util.Map.of());
                return in.getOrDefault("minecraft:bone", 0.0) == 4 && !in.containsKey("minecraft:bowl") ? null : "booked as made of " + in;
            }
            return String.format(java.util.Locale.ROOT, "stockpile %d bones %d bowls %d broth, pot %s, fire lit %s, %s holds %s, status %s",
                    y.stocked(bone), y.stocked(Items.BOWL), broth.getAsInt(), dev.concord.structure.Machine.at(y.level, y.abs(QUERN.above())).holds(),
                    fire.getBlockState().getValue(dev.concord.block.FireboxBlock.LIT), w.v().name(), y.hands(w.v()).carried(), Workshops.status(w.v().id()));
        }).then(() -> y.log("cooked: %d broth, %d bowls left", broth.getAsInt(), y.stocked(Items.BOWL))));
    }

    /**
     * Farmer's Delight's skillet over a burning firebox in the workshop, four raw beef stocked: fetched,
     * kept beside the skillet, fried by the mod over the fire, and four steaks carried back (none
     * thrown on the floor, as the mod throws what it's fried).
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_skillet", timeoutTicks = 4200)
    public static void aWorkshopFriesBeefInASkillet(GameTestHelper helper) {
        var skillet = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("farmersdelight", "skillet");
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(skillet)) {
            helper.succeed();
            return;
        }
        Shop w = shop(helper, true, "shop skillet, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        dev.concord.block.FireboxBlockEntity fire = Build.firebox(helper, QUERN, Items.OAK_PLANKS, 32);
        helper.setBlock(QUERN.above(), net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(skillet));
        Workshops.changed();
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(QUERN.above()), "minecraft:cooked_beef_from_campfire_cooking");
        y.stock(Items.BEEF, 4);
        y.run(until("fried and stocked", 4000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            boolean done = y.stocked(Items.COOKED_BEEF) == 4 && y.stocked(Items.BEEF) == 0 && y.hands(w.v()).carriedCount() == 0;
            if (done) {
                // What went into them is in the day's books with them: the beef, and the fire's fuel.
                var day = dev.concord.data.EconomyData.get(y.level.getServer()).colony(y.settlement.colonyId()).farms.get(y.abs(SHOP).asLong());
                var in = day == null ? java.util.Map.<String, Double>of() : day.inputs.getOrDefault("minecraft:cooked_beef", java.util.Map.of());
                return in.getOrDefault("minecraft:beef", 0.0) == 4 && in.getOrDefault(dev.concord.settlement.Economy.FUEL, 0.0) > 0 ? null : "booked as made of " + in;
            }
            return String.format(java.util.Locale.ROOT, "stockpile %d beef %d steak, skillet %s, fire lit %s, %s holds %s, status %s",
                    y.stocked(Items.BEEF), y.stocked(Items.COOKED_BEEF), dev.concord.structure.Machine.at(y.level, y.abs(QUERN.above())).holds(),
                    fire.getBlockState().getValue(dev.concord.block.FireboxBlock.LIT), w.v().name(), y.hands(w.v()).carried(), Workshops.status(w.v().id()));
        }).then(() -> y.log("fried: %d steak", y.stocked(Items.COOKED_BEEF))));
    }

    // ---- the smithy ----

    /**
     * A forge on a burning firebox and a smith's anvil in the workshop, a copper ingot and two
     * sticks stocked: the copper is fetched and heated on the forge, the billet and sticks taken to the
     * anvil, a pickaxe hammered out by hand and carried back.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_smithy", timeoutTicks = 8200)
    public static void aWorkshopForgesACopperPickaxe(GameTestHelper helper) {
        Shop w = shop(helper, true, "shop smithy, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos anvil = new BlockPos(12, 0, 3);
        dev.concord.block.FireboxBlockEntity fire = Build.firebox(helper, QUERN, Items.CHARCOAL, 48);
        helper.setBlock(QUERN.above(), ConcordRegistry.FORGE.get());
        helper.setBlock(anvil, ConcordRegistry.SMITHS_ANVIL.get());
        Workshops.changed();
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(anvil), "concord:forging_copper_pickaxe");
        net.minecraft.world.item.Item pick = ConcordRegistry.COPPER_PICK.get();
        y.stock(Items.COPPER_INGOT, 1);
        y.stock(Items.STICK, 2);
        // Only the anvil's told: the forge, by itself, leaves the bronze and heats the copper.
        y.stock(ConcordRegistry.BRONZE_INGOT.get(), 1);
        dev.concord.block.ForgeBlockEntity forge = helper.getBlockEntity(QUERN.above());
        long[] first = {-1};
        long began = y.level.getGameTime();
        y.run(until("forged and stocked", 8000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            if (first[0] < 0 && forge.holds().getOrDefault("concord:copper_billet", 0) > 0) first[0] = y.level.getGameTime() - began;
            boolean done = y.stocked(pick) == 1 && y.stocked(Items.COPPER_INGOT) == 0 && y.stocked(ConcordRegistry.BRONZE_INGOT.get()) == 1 && y.hands(w.v()).carriedCount() == 0;
            return done ? null : String.format(java.util.Locale.ROOT, "stockpile %d ingots %d sticks %d picks, forge %s at %.0f °C, fire %.0f °C, anvil %s, fire lit %s, %s holds %s, status %s",
                    y.stocked(Items.COPPER_INGOT), y.stocked(Items.STICK), y.stocked(pick), forge.holds(), forge.temperature() - 273.15, fire.temperature() - 273.15,
                    dev.concord.structure.Machine.at(y.level, y.abs(anvil)).holds(),
                    fire.getBlockState().getValue(dev.concord.block.FireboxBlock.LIT), w.v().name(), y.hands(w.v()).carried(), Workshops.status(w.v().id()));
        }).then(() -> y.log("forged: %d pickaxe after %d ticks (the first billet after %d), forge at %.0f °C, fire %.0f °C", y.stocked(pick), y.level.getGameTime() - began, first[0],
                forge.temperature() - 273.15, fire.temperature() - 273.15)));
    }

    /**
     * A coining bench in the workshop and a billet stocked, on a settlement that's designed its coin: the coins are
     * struck by hand with its name and face, hauled to the stockpile with them, and counted in its treasury.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_coins", timeoutTicks = 6200)
    public static void aWorkshopStrikesItsSettlementsCoin(GameTestHelper helper) {
        Shop w = shop(helper, true, "shop coins, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        var s = y.data.claimOwner(y.dim, net.minecraft.world.level.ChunkPos.asLong(y.abs(SHOP))).orElseThrow();
        var se = dev.concord.data.EconomyData.get(y.level.getServer()).settlement(s.id());
        se.coinName = "Test Penny";
        se.coinFace = dev.concord.sim.coin.CoinFace.set(dev.concord.sim.coin.CoinFace.BLANK, 4, 4, dev.concord.sim.coin.CoinFace.RAISED, true);
        var want = new dev.concord.item.Coin(s.id(), se.coinName, se.coinFace, s.name(), y.data.colony(s.colonyId()).orElseThrow().name());
        helper.setBlock(QUERN, ConcordRegistry.COINING_BENCH.get());
        Workshops.changed();
        y.stock(ConcordRegistry.COPPER_BILLET.get(), 1);
        y.run(until("struck and stocked", 6000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            long marked = dev.concord.settlement.Stockpile.of(y.level, y.data, s).stream().flatMap(sp -> sp.view().entries().stream())
                    .filter(c -> want.equals(c.item().get(ConcordRegistry.COIN.get()))).mapToLong(dev.concord.network.StockpileViewPayload.Entry::count).sum();
            return marked == 20 && dev.concord.settlement.Economy.treasury(y.level, y.data, s) == 20 ? null : "stocked " + marked + " of its coins, treasury "
                    + dev.concord.settlement.Economy.treasury(y.level, y.data, s) + ", bench " + dev.concord.structure.Machine.at(y.level, y.abs(QUERN)).holds()
                    + ", status " + Workshops.status(w.v().id());
        }));
    }

    /**
     * A tailor's bench in the workshop told to make tunics, a tunic's leather stocked: it's fetched, sewn by hand
     * over two hours and carried back, and the leather and the hours are in the day's books with it.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_tailor", timeoutTicks = 5200)
    public static void aWorkshopSewsATunic(GameTestHelper helper) {
        Shop w = shop(helper, true, "shop tailor, body", 0, false);
        if (w == null) return;
        Yard y = w.y();
        helper.setBlock(QUERN, ConcordRegistry.TAILORS_BENCH.get());
        Workshops.changed();
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(QUERN), "concord:sewing_leather_chestplate");
        y.stock(Items.LEATHER, 8);
        long began = y.level.getGameTime();
        y.run(until("sewn and stocked", 5000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            if (y.stocked(Items.LEATHER_CHESTPLATE) == 1 && y.stocked(Items.LEATHER) == 0 && y.hands(w.v()).carriedCount() == 0) {
                var day = dev.concord.data.EconomyData.get(y.level.getServer()).colony(y.settlement.colonyId()).farms.get(y.abs(SHOP).asLong());
                var in = day == null ? java.util.Map.<String, Double>of() : day.inputs.getOrDefault("minecraft:leather_chestplate", java.util.Map.of());
                double[] made = day == null ? null : day.crops.get("minecraft:leather_chestplate");
                return in.getOrDefault("minecraft:leather", 0.0) == 8 && made != null && made[1] == 1 && Math.abs(made[0] - 2000) < 1 ? null
                        : "booked as made of " + in + " " + java.util.Arrays.toString(made);
            }
            return "stockpile " + y.stocked(Items.LEATHER) + " leather " + y.stocked(Items.LEATHER_CHESTPLATE) + " tunics, bench "
                    + dev.concord.structure.Machine.at(y.level, y.abs(QUERN)).holds() + ", holds " + y.hands(w.v()).carried() + ", status " + Workshops.status(w.v().id());
        }).then(() -> y.log("sewn: a tunic after %d ticks", y.level.getGameTime() - began)));
    }

    /** A tailor's bench on its own: offered head to foot, boots picked and sewn from their four leather, and changing the pick starts afresh. */
    @GameTest(template = Build.ROOM)
    public static void aLoneTailorsBenchSewsWhatsPicked(GameTestHelper helper) {
        BlockPos at = new BlockPos(3, 1, 3);
        helper.setBlock(at, ConcordRegistry.TAILORS_BENCH.get());
        dev.concord.block.TailorsBenchBlockEntity bench = helper.getBlockEntity(at);
        var makes = dev.concord.block.TailorsBenchBlockEntity.listed().stream().filter(t -> t.startsWith("r>")).map(t -> t.substring(t.indexOf('|') + 1)).toList();
        helper.assertTrue(makes.equals(java.util.List.of("minecraft:leather_helmet", "minecraft:leather_chestplate", "minecraft:leather_leggings", "minecraft:leather_boots")), "offers " + makes);
        bench.put(new net.minecraft.world.item.ItemStack(Items.LEATHER, 9));
        bench.pick(1);
        bench.work(900, "");
        helper.assertTrue(bench.data().get(0) == 450 && bench.data().get(1) == 1, "a tunic " + bench.data().get(0) + " along, on " + bench.data().get(1));
        bench.pick(3);
        helper.assertTrue(bench.data().get(0) == 0, "the tunic's work went to the boots");
        bench.work(1000, "");
        helper.assertTrue(bench.holds().equals(java.util.Map.of("minecraft:leather", 5, "minecraft:leather_boots", 1)), "holds " + bench.holds());
        bench.work(1000, "");
        helper.assertTrue(bench.count(dev.concord.block.TailorsBenchBlockEntity.IN) == 5, "sewed on with a pair still on it");
        helper.succeed();
    }

    /**
     * Two anvils on one recipe, the lines the chief's: one picked another recipe leaves the first as it
     * was, in a group of its own with the line it still takes, and rejoins when it's picked back.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_split")
    public static void aWorkshopPicksOneOfTwoAnvilsApart(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop split", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos one = y.abs(QUERN), two = y.abs(new BlockPos(12, 0, 3)), shop = y.abs(SHOP);
        String axe = "concord:forging_copper_axe", pick = "concord:forging_copper_pickaxe";
        helper.setBlock(QUERN, ConcordRegistry.SMITHS_ANVIL.get());
        helper.setBlock(new BlockPos(12, 0, 3), ConcordRegistry.SMITHS_ANVIL.get());
        for (BlockPos p : java.util.List.of(one, two)) y.data.setRecipe(y.dim, shop, p, pick);
        String group = "concord:smiths_anvil|" + pick, apart = "concord:smiths_anvil|" + axe;
        y.data.setFlowLines(y.dim, shop, java.util.List.of(new dev.concord.sim.process.Flow.Line("in:minecraft:stick", group, "minecraft:stick")));
        Workshops.changed();
        Workshops.pick(y.level, shop, two, axe);
        Workshops.Plan p = Workshops.plan(y.level, shop);
        helper.assertTrue(p.flow().machineGroups().get(p.machines().indexOf(one)).equals(group), "the first changed: " + p.flow().machineGroups());
        helper.assertTrue(p.flow().machineGroups().get(p.machines().indexOf(two)).equals(apart), "the second didn't: " + p.flow().machineGroups());
        helper.assertTrue(p.flow().edges().stream().anyMatch(e -> e.to().equals(apart) && e.item().equals("minecraft:stick")), "its line didn't come: " + p.flow().edges());
        Workshops.pick(y.level, shop, two, pick);
        helper.assertTrue(Workshops.plan(y.level, shop).flow().groups().size() == 1, "they didn't rejoin");
        helper.succeed();
    }

    /**
     * Two hot blooms on a forge since set to copper, and two copper billets on an anvil since set to
     * wrought iron: the billets are cleared off to the stockpile, the blooms taken over and hammered.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_left", timeoutTicks = 3200)
    public static void aWorkshopClearsWhatAnOlderRecipeLeft(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop left", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos anvil = new BlockPos(12, 0, 3);
        helper.setBlock(QUERN, ConcordRegistry.FORGE.get());
        helper.setBlock(anvil, ConcordRegistry.SMITHS_ANVIL.get());
        dev.concord.block.ForgeBlockEntity forge = helper.getBlockEntity(QUERN);
        dev.concord.block.SmithsAnvilBlockEntity on = helper.getBlockEntity(anvil);
        forge.slots().setItem(dev.concord.block.ForgeBlockEntity.OUT, new net.minecraft.world.item.ItemStack(ConcordRegistry.HOT_IRON_BLOOM.get(), 2));
        on.slots().setItem(dev.concord.block.SmithsAnvilBlockEntity.A, new net.minecraft.world.item.ItemStack(ConcordRegistry.COPPER_BILLET.get(), 2));
        Workshops.changed();
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(QUERN), "concord:heating_copper");
        y.data.setRecipe(y.dim, y.abs(SHOP), y.abs(anvil), "concord:hammering_iron_bloom");
        y.run(until("cleared and hammered", 3000, () -> {
            boolean done = y.stocked(ConcordRegistry.WROUGHT_IRON.get()) == 2 && y.stocked(ConcordRegistry.COPPER_BILLET.get()) == 2;
            return done ? null : "forge " + forge.holds() + ", anvil " + on.holds() + ", stocked iron " + y.stocked(ConcordRegistry.WROUGHT_IRON.get())
                    + ", billets " + y.stocked(ConcordRegistry.COPPER_BILLET.get()) + ", holds " + y.hands(w.v()).carried() + ", status " + Workshops.status(w.v().id());
        }));
    }

    // ---- its own store ----

    /**
     * A barrel in the workshop is its store, eight wheat in it and none in the stockpile: they're milled
     * from there and the flour is put there, under a load. With wheat stocked and a second worker, some is kept in the
     * barrel for the quern (and stays), and the flour is carted on to the stockpile once it's a load.
     */
    private static void ownStore(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos at = new BlockPos(12, 0, 3), barrel = y.abs(at);
        helper.setBlock(at, Blocks.BARREL);
        Workshops.changed();
        net.minecraft.world.item.Item flour = ConcordRegistry.FLOUR.get();
        helper.assertTrue(Stores.within(y.level, y.abs(SHOP), barrel), "the barrel isn't in the workshop");
        Stores.put(y.level, barrel, new net.minecraft.world.item.ItemStack(Items.WHEAT, 8));
        java.util.function.Supplier<String> state = () -> w.state() + ", barrel " + Stores.contents(y.level, y.data, y.abs(SHOP));
        boolean[] kept = {false};
        y.run(until("milled out of the barrel and back into it", 2000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            return Stores.held(y.level, barrel, i -> i.is(flour)) == 8 && y.stocked(flour) == 0 ? null : state.get();
        }).then(() -> {
            y.stock(Items.WHEAT, 240);
            y.staff(SHOP, y.data.villagersOf(y.settlement).get(1)); // one at the quern leaves the other free to keep some by
        }), until("wheat kept by, flour carted on", 5000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            kept[0] |= Stores.held(y.level, barrel, i -> i.is(Items.WHEAT)) >= 8; // the quern may have emptied it again by the time the flour's a load
            return kept[0] && y.stocked(flour) >= 64 ? null : state.get();
        }).then(() -> y.log("own store: %s", state.get())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_store_body", timeoutTicks = 7200)
    public static void aWorkshopKeepsMaterialsAndGoodsInItsBarrelWithABody(GameTestHelper helper) {
        ownStore(helper, true, "shop store, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_store_unseen", timeoutTicks = 7200)
    public static void aWorkshopKeepsMaterialsAndGoodsInItsBarrelWithoutABody(GameTestHelper helper) {
        ownStore(helper, false, "shop store, unseen");
    }

    /**
     * Two barrels in the workshop, unmarked (and one left out for a moment), then linked: the wheat is kept in the
     * barrel its line brings it to and milled from there, and the flour goes in the other.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_linked", timeoutTicks = 4200)
    public static void aWorkshopUsesItsBarrelsAsTheyreLinked(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop linked", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos shop = y.abs(SHOP), wheat = y.abs(new BlockPos(12, 0, 3)), flour = y.abs(new BlockPos(14, 0, 3));
        helper.setBlock(new BlockPos(12, 0, 3), Blocks.BARREL);
        helper.setBlock(new BlockPos(14, 0, 3), Blocks.BARREL);
        Workshops.changed();
        helper.assertTrue(Stores.out(y.level, y.data, shop).size() == 2, "its stores: " + Stores.out(y.level, y.data, shop));
        y.data.setStore(y.dim, shop, wheat, "not");
        Workshops.changed();
        helper.assertTrue(Stores.out(y.level, y.data, shop).equals(java.util.List.of(flour)), "the one left out counts: " + Stores.out(y.level, y.data, shop));
        y.data.setStore(y.dim, shop, wheat, null);
        Workshops.changed();
        y.stock(Items.WHEAT, 40);
        Workshops.Plan p = Workshops.plan(y.level, shop);
        String quern = p.flow().machineGroups().get(p.machines().indexOf(y.abs(QUERN)));
        String a = "box:" + wheat.asLong(), b = "box:" + flour.asLong();
        for (var l : java.util.List.of(new dev.concord.sim.process.Flow.Line("in:minecraft:wheat", a, "minecraft:wheat"),
                new dev.concord.sim.process.Flow.Line(a, quern, "minecraft:wheat"), new dev.concord.sim.process.Flow.Line(quern, b, "concord:flour"))) {
            helper.assertTrue(Workshops.join(y.level, shop, l, true), "doesn't fit: " + l);
        }
        helper.assertTrue(!Workshops.join(y.level, shop, new dev.concord.sim.process.Flow.Line(a, quern, "concord:flour"), true), "a quern was linked flour");
        java.util.function.Supplier<String> state = () -> w.state() + ", first " + Stores.contents(y.level, wheat) + ", second " + Stores.contents(y.level, flour);
        java.util.function.Supplier<String> mixed = () -> Stores.held(y.level, wheat, i -> !i.is(Items.WHEAT)) > 0
                || Stores.held(y.level, flour, i -> !i.is(ConcordRegistry.FLOUR.get())) > 0 ? "something in the wrong one: " + state.get() : null;
        // Under a load of flour: it stays in its barrel. Then wheat enough to be kept by.
        y.run(until("the flour in its barrel", 2800, () -> {
            helper.assertTrue(mixed.get() == null, mixed.get());
            return Stores.held(y.level, flour, i -> true) == 40 && y.stocked(ConcordRegistry.FLOUR.get()) == 0 ? null : state.get();
        }).then(() -> y.stock(Items.WHEAT, 240)), until("the wheat in its barrel", 1200, () -> {
            helper.assertTrue(mixed.get() == null, mixed.get());
            return Stores.held(y.level, wheat, i -> true) >= 8 ? null : state.get();
        }).then(() -> y.log("linked: %s", state.get())));
    }

    /**
     * The quern's export taken away: its flour stays in it, then goes once the line's back. Linked to a barrel
     * whose own export is taken away: more than a load stays there, and is carted once that's back.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_exports", timeoutTicks = 5200)
    public static void aWorkshopKeepsWhatIsntExported(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop exports", 8, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos shop = y.abs(SHOP), barrel = y.abs(new BlockPos(12, 0, 3));
        net.minecraft.world.item.Item flour = ConcordRegistry.FLOUR.get();
        Workshops.Plan p = Workshops.plan(y.level, shop);
        String quern = p.flow().machineGroups().get(p.machines().indexOf(y.abs(QUERN))), box = "box:" + barrel.asLong(), item = "concord:flour";
        helper.assertTrue(Workshops.export(y.level, shop, quern, item, false), "the export couldn't be taken away");
        java.util.function.Supplier<String> state = () -> w.state() + ", barrel " + Stores.contents(y.level, barrel);
        y.run(until("milled", 2000, () -> w.quernFlour() == 8 ? null : state.get()),
                hold("kept in the quern", 300, () -> w.quernFlour() == 8 ? null : state.get()).then(() -> Workshops.export(y.level, shop, quern, item, true)),
                until("exported", 600, () -> y.stocked(flour) == 8 && y.hands(w.v()).carriedCount() == 0 ? null : state.get()).then(() -> {
                    helper.setBlock(new BlockPos(12, 0, 3), Blocks.BARREL);
                    Workshops.changed();
                    helper.assertTrue(Workshops.join(y.level, shop, new dev.concord.sim.process.Flow.Line(quern, box, item), true), "the barrel couldn't be linked");
                    helper.assertTrue(Workshops.export(y.level, shop, box, item, false), "the barrel's export couldn't be taken away");
                    Stores.put(y.level, barrel, new net.minecraft.world.item.ItemStack(flour, 64));
                    y.stock(Items.WHEAT, 4);
                }), until("put with the rest in the barrel", 900, () -> Stores.held(y.level, barrel, i -> i.is(flour)) == 68 ? null : state.get()),
                hold("kept in the barrel", 200, () -> Stores.held(y.level, barrel, i -> i.is(flour)) == 68 && y.stocked(flour) == 8 ? null : state.get())
                        .then(() -> Workshops.export(y.level, shop, box, item, true)),
                until("carted", 600, () -> y.stocked(flour) == 72 ? null : state.get()));
    }

    /**
     * Where a quern's flour goes and a trough's comes from, set by place: exported by itself until something here
     * takes it, to a barrel, kept, exported from the barrel though the trough could use it, and never to nowhere it fits.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_places")
    public static void aWorkshopSendsThingsWhereItsTold(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop places", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos shop = y.abs(SHOP), barrel = y.abs(new BlockPos(14, 0, 3));
        String flour = "concord:flour", box = "box:" + barrel.asLong(), in = "in", out = "out";
        Workshops.Plan p = Workshops.plan(y.level, shop);
        String quern = p.flow().machineGroups().get(p.machines().indexOf(y.abs(QUERN)));
        helper.setBlock(new BlockPos(14, 0, 3), Blocks.BARREL);
        Workshops.changed();
        java.util.function.BiConsumer<String, java.util.Set<String>> goes = (from, to) -> {
            var lines = Workshops.view(y.level, shop).lines();
            var goods = lines.of(from) != null ? lines.of(from).makes() : lines.box(from).gives();
            var places = goods.stream().filter(g -> g.item().equals(flour)).findFirst().map(g -> java.util.Set.copyOf(g.places())).orElse(null);
            helper.assertTrue(to.equals(places), from + " sends its flour to " + places + ", not " + to);
        };
        goes.accept(quern, java.util.Set.of(out));
        helper.assertTrue(WorkshopLines.send(y.level, shop, quern, flour, java.util.Set.of(box)), "couldn't go to the barrel");
        goes.accept(quern, java.util.Set.of(box));
        // Sent to the barrel it stays there, till the barrel's told to export it.
        goes.accept(box, java.util.Set.of());
        var loaf = new net.minecraft.world.item.ItemStack(ConcordRegistry.FLOUR.get());
        helper.assertTrue(!Stores.going(y.level, y.data, shop, barrel).test(loaf), "flour sent to the barrel is carted off");
        helper.assertTrue(!Workshops.view(y.level, shop).header().problems().contains("hanging:" + flour), "flour kept in the barrel is called piling up");
        helper.assertTrue(WorkshopLines.send(y.level, shop, box, flour, java.util.Set.of(out)), "the barrel couldn't be told to export it");
        goes.accept(box, java.util.Set.of(out));
        helper.assertTrue(Stores.going(y.level, y.data, shop, barrel).test(loaf), "the barrel keeps what it's told to export");
        helper.assertTrue(WorkshopLines.send(y.level, shop, box, flour, java.util.Set.of()), "the barrel couldn't be told to keep it");
        helper.assertTrue(WorkshopLines.send(y.level, shop, quern, flour, java.util.Set.of()), "couldn't be kept");
        goes.accept(quern, java.util.Set.of());
        helper.assertTrue(Workshops.view(y.level, shop).header().problems().contains("hanging:" + flour), "kept flour isn't called piling up");
        helper.assertTrue(!dev.concord.settlement.Freight.at(y.level, shop).sending(y.level, y.data, y.data.claimOwner(y.dim, net.minecraft.world.level.ChunkPos.asLong(shop)).orElseThrow(), shop).contains(flour), "kept flour is still shared out");
        helper.assertTrue(!WorkshopLines.send(y.level, shop, quern, flour, java.util.Set.of("nowhere")), "it went nowhere");
        helper.assertTrue(WorkshopLines.send(y.level, shop, quern, flour, java.util.Set.of(out)), "couldn't be exported again");
        helper.setBlock(new BlockPos(12, 0, 3), ConcordRegistry.KNEADING_TROUGH.get());
        Workshops.changed();
        p = Workshops.plan(y.level, shop);
        String trough = p.flow().machineGroups().get(p.machines().indexOf(y.abs(new BlockPos(12, 0, 3))));
        goes.accept(quern, java.util.Set.of(trough));
        helper.assertTrue(WorkshopLines.send(y.level, shop, quern, flour, java.util.Set.of(box)), "couldn't go to the barrel past the trough");
        helper.assertTrue(WorkshopLines.bring(y.level, shop, trough, flour, java.util.Set.of(in, box)), "couldn't come from the stockpiles and the barrel");
        goes.accept(quern, java.util.Set.of(box));
        goes.accept(box, java.util.Set.of(trough));
        helper.assertTrue(Workshops.imports(y.level, shop).contains(flour), "flour isn't imported");
        helper.assertTrue(WorkshopLines.send(y.level, shop, box, flour, java.util.Set.of(out)), "couldn't be exported from the barrel");
        goes.accept(box, java.util.Set.of(out));
        helper.assertTrue(Stores.going(y.level, y.data, shop, barrel).test(new net.minecraft.world.item.ItemStack(ConcordRegistry.FLOUR.get())), "the barrel keeps what it's to export");
        helper.succeed();
    }

    /**
     * A forge and an anvil with a barrel between them and no line from one to the other: the hot blooms are put
     * in the barrel and the anvil is filled from it, though nothing's linked out of it; none leaves by the stockpile.
     */
    @GameTest(template = Yard.TEMPLATE, batch = "shop_between", timeoutTicks = 3200)
    public static void aWorkshopFillsAnAnvilThroughItsBarrel(GameTestHelper helper) {
        Shop w = shop(helper, false, "shop between", 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos shop = y.abs(SHOP), anvil = new BlockPos(12, 0, 3), at = new BlockPos(14, 0, 3), barrel = y.abs(at);
        helper.setBlock(QUERN, ConcordRegistry.FORGE.get());
        helper.setBlock(anvil, ConcordRegistry.SMITHS_ANVIL.get());
        helper.setBlock(at, Blocks.BARREL);
        dev.concord.block.ForgeBlockEntity forge = helper.getBlockEntity(QUERN);
        forge.slots().setItem(dev.concord.block.ForgeBlockEntity.OUT, new net.minecraft.world.item.ItemStack(ConcordRegistry.HOT_IRON_BLOOM.get(), 2));
        y.data.setRecipe(y.dim, shop, y.abs(QUERN), "concord:heating_iron_bloom");
        y.data.setRecipe(y.dim, shop, y.abs(anvil), "concord:hammering_iron_bloom");
        y.data.setFlowLines(y.dim, shop, java.util.List.of());
        Workshops.changed();
        Workshops.Plan p = Workshops.plan(y.level, shop);
        String group = p.flow().machineGroups().get(p.machines().indexOf(y.abs(QUERN)));
        helper.assertTrue(Workshops.join(y.level, shop, new dev.concord.sim.process.Flow.Line(group, "box:" + barrel.asLong(), "concord:hot_iron_bloom"), true), "the barrel couldn't be linked");
        dev.concord.block.SmithsAnvilBlockEntity on = helper.getBlockEntity(anvil);
        y.run(until("hammered out of the barrel", 3000, () -> {
            helper.assertTrue(y.stocked(ConcordRegistry.HOT_IRON_BLOOM.get()) == 0, "a bloom was carted off");
            helper.assertTrue(Workshops.view(y.level, shop).header().problems().stream().noneMatch(x -> x.endsWith("concord:hot_iron_bloom")),
                    "it's called a problem: " + Workshops.view(y.level, shop).header().problems());
            int iron = y.stocked(ConcordRegistry.WROUGHT_IRON.get()) + (int) Stores.held(y.level, barrel, i -> i.is(ConcordRegistry.WROUGHT_IRON.get()));
            return iron == 2 ? null : "forge " + forge.holds() + ", barrel " + Stores.contents(y.level, barrel) + ", anvil " + on.holds()
                    + ", holds " + y.hands(w.v()).carried() + ", status " + Workshops.status(w.v().id());
        }));
    }

    // ---- water by the pail ----

    /**
     * A kneading trough in the workshop with nothing plumbing it, a tank of water across the room, six
     * flour stocked: the worker carries water from the tank to the trough, kneads, and two dough come back.
     */
    private static void carriesWater(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 0, false);
        if (w == null) return;
        Yard y = w.y();
        BlockPos tank = new BlockPos(14, 0, 3);
        helper.setBlock(QUERN, ConcordRegistry.KNEADING_TROUGH.get());
        Build.tank(helper, tank, 1000);
        Workshops.changed();
        y.stock(ConcordRegistry.FLOUR.get(), 6);
        y.run(until("kneaded with carried water", 3000, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            double left = Build.water(helper, tank);
            boolean done = y.stocked(ConcordRegistry.DOUGH.get()) == 2 && left < 999 && left > 980 && y.hands(w.v()).carriedCount() == 0;
            return done ? null : "tank " + left + ", stocked dough " + y.stocked(ConcordRegistry.DOUGH.get()) + ", flour " + y.stocked(ConcordRegistry.FLOUR.get())
                    + ", trough " + ((dev.concord.block.KneadingTroughBlockEntity) helper.getBlockEntity(QUERN)).holds() + " water "
                    + ((dev.concord.block.KneadingTroughBlockEntity) helper.getBlockEntity(QUERN)).water() + ", status " + Workshops.status(w.v().id());
        }).then(() -> y.log("kneaded: tank %s", Build.water(helper, tank))));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_water_body", timeoutTicks = 3200)
    public static void aWorkshopCarriesWaterToItsTroughWithABody(GameTestHelper helper) {
        carriesWater(helper, true, "shop water, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_water_unseen", timeoutTicks = 3200)
    public static void aWorkshopCarriesWaterToItsTroughWithoutABody(GameTestHelper helper) {
        carriesWater(helper, false, "shop water, unseen");
    }

    // ---- no input ----

    /** No wheat anywhere: the worker waits and nothing is made. Then four wheat are stocked, and four flour come back. */
    private static void waitsForWheat(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 0, false);
        if (w == null) return;
        Yard y = w.y();
        y.run(hold("nothing made without wheat", 600, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            if (!y.abs(SHOP).equals(y.now(w.v()).workplace())) return w.v().name() + " lost the job";
            return w.flour() == 0 && y.hands(w.v()).carriedCount() == 0 ? null : w.state();
        }).then(() -> {
            y.log("waiting: %s", w.state());
            y.stock(Items.WHEAT, 4);
        }), until("milled once wheat came", 2500, () -> {
            boolean done = y.stocked(ConcordRegistry.FLOUR.get()) == 4 && w.wheat() == 0 && w.quernFlour() == 0
                    && y.hands(w.v()).carriedCount() == 0;
            return done ? null : w.state();
        }).then(() -> y.log("milled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_wait_body", timeoutTicks = 3300)
    public static void aWorkshopWithoutWheatWaitsThenMillsWithABody(GameTestHelper helper) {
        waitsForWheat(helper, true, "shop wait, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_wait_unseen", timeoutTicks = 3300)
    public static void aWorkshopWithoutWheatWaitsThenMillsWithoutABody(GameTestHelper helper) {
        waitsForWheat(helper, false, "shop wait, unseen");
    }

    // ---- out of reach ----

    /** The workshop's door walled off outside with glass: nothing is milled, and none of the wheat is lost. */
    private static void walledOff(GameTestHelper helper, boolean bodies, String name) {
        Shop w = shop(helper, bodies, name, 8, true);
        if (w == null) return;
        Yard y = w.y();
        y.run(hold("nothing milled behind the wall, no wheat lost", 1500, () -> {
            String e = y.embodied(w.v());
            if (e != null) return e;
            return w.flour() == 0 && w.wheat() == 8 ? null : w.state();
        }).then(() -> y.log("walled: %s", w.state())));
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_walled_body", timeoutTicks = 1700)
    public static void aWalledOffWorkshopIsLeftAloneWithABody(GameTestHelper helper) {
        walledOff(helper, true, "shop walled, body");
    }

    @GameTest(template = Yard.TEMPLATE, batch = "shop_walled_unseen", timeoutTicks = 1700)
    public static void aWalledOffWorkshopIsLeftAloneWithoutABody(GameTestHelper helper) {
        walledOff(helper, false, "shop walled, unseen");
    }
}
