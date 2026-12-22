package dev.concord.gametest;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.block.MarketCounterBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.ShopViewPayload;
import dev.concord.settlement.Economy;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Markets;
import dev.concord.settlement.Mint;
import dev.concord.settlement.Purses;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Villagers;
import dev.concord.settlement.Wages;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestGenerator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What a healthy settlement's economy looks like, only run when asked (-Pbaseline on runGameTestServer): eight
 * people on coin wages worked out by themselves, with the Town Hall's free meals off, a market selling carrots, a
 * farm, desks for whoever's left, and a fixed number of coins that nobody adds to. Left alone for weeks of the real
 * tick, with crops growing (random ticks on) and no seasons, births or old age.
 *
 * <p>Healthy: a farm with room to spare. After it's settled everyone eats, there's food at home, the price keeps
 * within a band, a wage buys the day's food, coins go round and the stores don't run down. Small: the same people
 * on a quarter of the plots go short, without the price running away or anyone dying, and once the farm's the
 * healthy one's size they come to the same.
 *
 * <p>Not checked, as it doesn't hold yet: with nothing but food to buy, people save the rest of their wages, till all the
 * coin's in purses (day 32 or so) and wages fall short (economy.md).
 *
 * <p>Both run at once, well apart. Every day logs a line ("baseline ..."); read those before moving a number.
 */
@GameTestHolder(Concord.MODID)
@PrefixGameTestTemplate(false)
public final class BaselineTests {
    private BaselineTests() {
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("concord.gametest");
    private static final int DAY = 24000, PEOPLE = 8, AWAY = 2048;
    /** Days to settle, and days after that it has to hold for. */
    private static final int SETTLE = 8, HOLD = 8;
    /** Plots: the healthy farm's, the small one's, and the days it's left small. */
    private static final int FULL = 48, SMALL = 6, SHORT = 8;
    private static final String CARROT = "minecraft:carrot";
    /** Standard meals in a carrot. */
    private static final double MEALS = 3.0 / 5;

    /** A run: its plots, those it's grown to after so many days (0: never), the days' wages there are in coin, the days' food it starts with, and how long. */
    private record Plan(String what, int plots, int grown, int after, int coins, int food, int days, boolean checked) {
    }

    /** The two baselines; or with -PbaselineSizes=12,24 a run of each of those many plots, to see what a plot feeds (nothing's checked). */
    @GameTestGenerator
    public static List<TestFunction> baselines() {
        if (!Boolean.getBoolean("concord.baseline")) return List.of();
        List<Plan> plans = new ArrayList<>();
        int days = Integer.getInteger("concord.baselineDays", 0);
        for (String n : System.getProperty("concord.baselineSizes", "").split(",")) {
            if (!n.isBlank()) plans.add(new Plan(n.trim() + " plots", Integer.parseInt(n.trim()), 0, 0, 5, 4, days > 0 ? days : 14, false));
        }
        if (plans.isEmpty()) {
            plans.add(new Plan("healthy", FULL, 0, 0, 5, 4, days > 0 ? days : SETTLE + HOLD, days <= 0));
            plans.add(new Plan("small", SMALL, FULL, SHORT, 5, 2, days > 0 ? days : SHORT + SETTLE + HOLD, days <= 0));
        }
        List<TestFunction> out = new ArrayList<>();
        for (int i = 0; i < plans.size(); i++) {
            Plan p = plans.get(i);
            int away = AWAY + i * 256;
            out.add(new TestFunction("baseline", "baselinetests." + p.what.replace(' ', '_'), Concord.MODID + ":" + Build.ROOM, DAY * p.days + 400, 0, true, h -> run(h, p, away)));
        }
        return out;
    }

    // ---- the server's settings, for as long as either runs ----

    private static int running, cap, ticking;
    private static boolean births;
    private static double lifespan;

    private static void begin(ServerLevel level) {
        if (running++ > 0) return;
        cap = ConcordConfig.PHYSICAL_CAP.get();
        births = ConcordConfig.BIRTHS_ENABLED.get();
        lifespan = ConcordConfig.LIFESPAN_DAYS.get();
        ticking = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        ConcordConfig.PHYSICAL_CAP.set(0);
        ConcordConfig.BIRTHS_ENABLED.set(false);
        ConcordConfig.LIFESPAN_DAYS.set(0.0);
        level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(3, level.getServer());
        level.setDayTime(Math.floorDiv(level.getDayTime(), (long) DAY) * DAY);
    }

    private static void end(ServerLevel level) {
        if (--running > 0) return;
        ConcordConfig.PHYSICAL_CAP.set(cap);
        ConcordConfig.BIRTHS_ENABLED.set(births);
        ConcordConfig.LIFESPAN_DAYS.set(lifespan);
        level.getGameRules().getRule(GameRules.RULE_RANDOMTICKING).set(ticking, level.getServer());
    }

    // ---- the site ----

    /** The settlement as built, for what's looked at each day. */
    private record Site(ServerLevel level, ConcordData data, EconomyData eco, String dim, Settlement s, BlockPos hall, BlockPos farm, BlockPos market) {
    }

    /** The field: 7 × 7 round a water block, its plots nearest the water first. */
    private static List<BlockPos> field(BlockPos mid) {
        List<BlockPos> out = new ArrayList<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (x != 0 || z != 0) out.add(mid.offset(x, 0, z));
        out.sort(Comparator.comparingInt(p -> Math.max(Math.abs(p.getX() - mid.getX()), Math.abs(p.getZ() - mid.getZ()))));
        return out;
    }

    private static BlockPos middle(BlockPos hall) {
        return new BlockPos(hall.getX() - 14, hall.getY() - 1, hall.getZ());
    }

    /** Tilled and planted, at every age. */
    private static void plant(ServerLevel level, List<BlockPos> plots) {
        for (int i = 0; i < plots.size(); i++) {
            level.setBlock(plots.get(i), Blocks.FARMLAND.defaultBlockState(), 2);
            level.setBlock(plots.get(i).above(), ((CropBlock) Blocks.CARROTS).getStateForAge(i * 5 % 8), 2);
        }
    }

    private static Site build(GameTestHelper helper, Plan plan, int away) {
        String what = plan.what;
        int plots = plan.plots, desks = desks(plots);
        ServerLevel level = helper.getLevel();
        ConcordData data = ConcordData.get(level.getServer());
        EconomyData eco = EconomyData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        BlockPos hall = StressTests.chunkMiddle(helper.absolutePos(new BlockPos(3, 1, 3)).offset(away, 0, 0));
        StressTests.clear(level, data, dim, hall);
        for (BlockPos c : data.controllersIn(dim)) if (c.closerThan(hall, 40)) data.forgetStructure(dim, c);
        StressTests.flatten(level, hall);
        StressTests.house(level, hall);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        player.moveTo(hall.getX() + 0.5, hall.getY(), hall.getZ() + 1.5);
        String wrong = SettlementService.checkSite(player, level, hall).map(net.minecraft.network.chat.Component::getString).orElse(null);
        if (wrong == null) SettlementService.found(player, hall, "Baseline", what, List.of());
        Settlement s = data.settlementAtHall(dim, hall).orElse(null);
        if (s == null) {
            level.getServer().getPlayerList().remove(player);
            helper.fail("not founded: " + wrong);
            return null;
        }
        Villagers.add(level, data, s, PEOPLE - data.villagersOf(s).size());

        // East of the Town Hall the stockpile, south the market, and a library and a house of beds on the corners.
        BlockPos store = hall.offset(10, 0, 0), shop = hall.offset(0, 0, 10), library = hall.offset(10, 0, 10), home = hall.offset(10, 0, -10);
        for (BlockPos c : List.of(store, shop, library, home)) StressTests.shell(level, c);
        StressTests.place(level, player, store.offset(0, 0, 2), ConcordRegistry.STOCKPILE.get());
        for (int z = -1; z <= 2; z++) {
            level.setBlock(store.offset(-2, 0, z), Blocks.BARREL.defaultBlockState(), 3);
            level.setBlock(store.offset(2, 0, z), Blocks.BARREL.defaultBlockState(), 3);
        }
        BlockPos market = shop.offset(2, 0, -1);
        level.setBlock(shop.offset(2, 0, 0), Blocks.BARREL.defaultBlockState(), 3);
        level.setBlock(shop.offset(2, 0, 1), Blocks.BARREL.defaultBlockState(), 3);
        level.setBlock(shop, ConcordRegistry.MARKET_COUNTER.get().defaultBlockState().setValue(MarketCounterBlock.FACING, Direction.NORTH), 3);
        StressTests.place(level, player, market, ConcordRegistry.MARKET.get());
        for (int i = 0; i < desks; i++) level.setBlock(desk(library, i), ConcordRegistry.STUDY_DESK.get().defaultBlockState(), 3);
        StressTests.place(level, player, library.offset(-2, 0, -2), ConcordRegistry.LIBRARY.get());
        for (int i = 0; i < PEOPLE; i++) {
            BlockPos foot = home.offset(-2 + i % 4 + (i % 4 > 1 ? 1 : 0), 0, i < 4 ? -1 : 1);
            var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
            level.setBlock(foot, bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
            level.setBlock(foot.south(), bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
        }
        BlockPos mid = middle(hall), farm = mid.offset(5, 1, 0);
        level.setBlock(mid, Blocks.WATER.defaultBlockState(), 3);
        plant(level, field(mid).subList(0, plots));
        StressTests.place(level, player, farm, ConcordRegistry.FARM.get());
        data.setMarks(dim, farm, List.of(StressTests.box(mid.offset(-3, 0, -3), mid.offset(3, 0, 3))));
        data.setCropMix(dim, farm, java.util.Map.of(CARROT, 100));
        Farms.forget(level, farm);
        level.getServer().getPlayerList().remove(player);

        // Food and coin (a day's wages of it already in purses), and the market told to sell.
        var se = eco.settlement(s.id());
        se.hallShut = true;
        for (String job : List.of("farmer", "shopkeeper", "scholar")) se.coinWages.put(job, 0);
        ConcordData.Sale sale = new ConcordData.Sale();
        sale.keep = 96;
        data.shop(dim, market).goods.put(CARROT, sale);
        StressTests.fill(level, store.offset(2, 0, 0), Items.CARROT, (int) (plan.food * Economy.mealsPerDay(level, data, s) / MEALS) + 16);
        double each = Economy.labour(level, eco.colony(s.colonyId()), Mint.COPPER);
        int day = (int) Math.ceil(ConcordConfig.FATIGUE_BASELINE.get() / each);
        coins(level, store, (plan.coins - 1) * PEOPLE * day);
        for (VillagerRecord v : data.villagersOf(s)) for (int left = day; left > 0; left -= 64) {
            eco.villager(v.id()).purse.add(Mint.stamp(level, store, new ItemStack(ConcordRegistry.COPPER_COIN.get(), Math.min(64, left))));
        }
        LOG.info("baseline {}: {} people, {} plots, {} desks, a coin {} h of work, {} coins ({} a day's wage)", what, PEOPLE, plots, desks, f(each), plan.coins * PEOPLE * day, day);
        return new Site(level, data, eco, dim, s, hall, farm, market);
    }

    private static BlockPos desk(BlockPos library, int i) {
        return library.offset(-2 + i % 3 * 2, 0, i < 3 ? 2 : 0);
    }

    /** Desks for whoever the farm and the market don't want. */
    private static int desks(int plots) {
        return PEOPLE - 1 - Math.max(1, (int) Math.ceil(2.0 * plots / ConcordConfig.FARM_PLOTS_PER_WORKER.get()));
    }

    /** So many of the settlement's own coins into the west barrels. */
    private static void coins(ServerLevel level, BlockPos store, int count) {
        for (int z = -1; z <= 2 && count > 0; z++) {
            if (!(level.getBlockEntity(store.offset(-2, 0, z)) instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize() && count > 0; i++) {
                int n = Math.min(64, count);
                c.setItem(i, Mint.stamp(level, store, new ItemStack(ConcordRegistry.COPPER_COIN.get(), n)));
                count -= n;
            }
        }
    }

    // ---- what a day came to ----

    /**
     * A day's end: the food there is and what's eaten a day (meals), how well people ate (the worst off and the mean, of
     * what they wanted), days of food at home (the worst off and the middle one), the price of a day's food and a day's
     * wage (coins, means), the coins in purses and in the stockpile, and what a coin counts for (hours).
     */
    private record Day(double food, double perDay, double worstFed, double fed, double leastHome, double home, double foodCost, double wage,
                       int purses, long treasury, double worth, int people) {
    }

    private static Day look(Site t) {
        List<VillagerRecord> vs = t.data.villagersOf(t.s);
        double perDay = Economy.mealsPerDay(t.level, t.data, t.s), worst = 9, fed = 0, wage = 0;
        List<Double> home = new ArrayList<>();
        int purses = 0;
        double worth = t.eco.settlement(t.s.id()).coinWorth;
        for (VillagerRecord v : vs) {
            double mean = java.util.Arrays.stream(v.meals()).average().orElse(1);
            worst = Math.min(worst, mean);
            fed += mean / vs.size();
            home.add(Economy.larderDays(t.level, t.data, v));
            var ve = t.eco.villager(v.id());
            purses += Purses.count(ve);
            wage += ve.slip.basket() / Economy.coinValue(t.level, t.data, t.s) / vs.size();
        }
        home.sort(null);
        ShopViewPayload view = Markets.view(t.level, t.data, t.s, t.market);
        ShopViewPayload.Price p = view.goods().rows().get(0).price();
        double cost = p.coins() / (double) p.units() / MEALS * perDay / Math.max(1, vs.size());
        Day d = new Day(Economy.servingsHeld(t.level, t.data, t.s), perDay, worst, fed, home.get(0), home.get(home.size() / 2), cost,
                wage, purses, Economy.treasury(t.level, t.data, t.s), worth, vs.size());
        return d;
    }

    private static String jobs(Site t) {
        java.util.Map<String, Integer> n = new java.util.TreeMap<>();
        for (VillagerRecord v : t.data.villagersOf(t.s)) n.merge(String.valueOf(dev.concord.settlement.Shifts.placesOf(t.data, v).stream().findFirst()
                .map(p -> dev.concord.settlement.Jobs.kind(t.level, p)).orElse("none")), 1, Integer::sum);
        return n.toString();
    }

    /** Whoever has least at home: their work and hours, purse, last pay and when they last shopped. */
    private static String worst(Site t) {
        VillagerRecord v = t.data.villagersOf(t.s).stream().min(Comparator.comparingDouble(x -> Economy.larderDays(t.level, t.data, x))).orElse(null);
        if (v == null) return "nobody";
        var ve = t.eco.villager(v.id());
        StringBuilder on = new StringBuilder();
        for (int h = 0; h < 24; h++) if (dev.concord.settlement.Shifts.workingAt(t.level, v, h) != null) on.append(h).append(' ');
        return v.name() + " (" + dev.concord.settlement.Shifts.placesOf(t.data, v).stream().findFirst().map(p -> dev.concord.settlement.Jobs.kind(t.level, p)).orElse("none")
                + ", works " + on.toString().trim() + "), purse " + Purses.count(ve) + ", paid " + f(ve.slip.basket() / Economy.coinValue(t.level, t.data, t.s))
                + " (lowest wage " + Wages.view(t.level, t.data, t.s).lowest() + ")"
                + ", shopped " + (Math.floorDiv(t.level.getDayTime(), 24000L) - ve.shopped) + " days ago, needs " + f(Economy.mealsPerDay(t.level, t.data, v)) + " a day";
    }

    private static void run(GameTestHelper helper, Plan plan, int away) {
        String what = plan.what;
        int days = plan.days;
        ServerLevel level = helper.getLevel();
        begin(level);
        Site t = build(helper, plan, away);
        if (t == null) {
            end(level);
            return;
        }
        List<Day> log = new ArrayList<>();
        for (int day = 1; day <= days; day++) {
            int d = day;
            helper.runAfterDelay((long) DAY * day, () -> {
                Day x = look(t);
                log.add(x);
                LOG.info("baseline {}: day {}: food {} d; fed {} (worst {}); at home {} d (least {}); a day's food {} coins, wage {}; purses {}, treasury {}, coin {} h; {}; least: {}",
                        what, d, f(x.food / x.perDay), f(x.fed), f(x.worstFed), f(x.home), f(x.leastHome), f(x.foodCost), f(x.wage), x.purses, x.treasury, f(x.worth), jobs(t), worst(t));
                if (d == plan.after) {
                    List<BlockPos> all = field(middle(t.hall));
                    plant(level, all.subList(plan.plots, plan.grown));
                    for (int i = desks(plan.grown); i < desks(plan.plots); i++) level.setBlock(desk(t.hall.offset(10, 0, 10), i), Blocks.AIR.defaultBlockState(), 3);
                    Farms.forget(level, t.farm);
                }
                if (d < days) return;
                String wrong = plan.checked ? wrong(plan, log) : null;
                SettlementService.disband(level.getServer(), t.s, List.of());
                end(level);
                if (wrong == null) helper.succeed();
                else helper.fail(wrong);
            });
        }
    }

    /**
     * What's wrong with how it went, or null. Limits are set well inside what several runs gave (healthy: everyone at 1.20
     * of what they want, a day's food falling from 16 coins to 12 over the days held; small: a day's food at 220 to 320 coins
     * and most unfed at its worst, then 1.06 to 1.20 on average, the worst off 0.6 or more), so a miss is a change, not luck.
     */
    private static String wrong(Plan plan, List<Day> log) {
        List<Day> held = log.subList(log.size() - HOLD, log.size());
        Day first = held.get(0), last = held.get(held.size() - 1);
        int coins = log.get(0).purses + (int) log.get(0).treasury;
        for (int i = 0; i < log.size(); i++) {
            Day d = log.get(i);
            if (d.people != PEOPLE) return "day " + (i + 1) + ": " + d.people + " people of " + PEOPLE;
            if (d.purses + d.treasury != coins) return "day " + (i + 1) + ": " + (d.purses + d.treasury) + " coins about, not " + coins;
        }
        boolean small = plan.after > 0;
        double least = 1e9, most = 0;
        for (Day d : held) {
            if (d.fed < (small ? 0.95 : 1.1) || d.worstFed < (small ? 0.4 : 0.9)) return "once settled people were fed " + f(d.fed) + ", the worst off " + f(d.worstFed);
            if (d.home < 1) return "once settled there was " + f(d.home) + " days' food at home";
            if (d.wage < d.foodCost) return "a day's wage was " + f(d.wage) + " coins and a day's food " + f(d.foodCost);
            least = Math.min(least, d.foodCost);
            most = Math.max(most, d.foodCost);
        }
        if (most > 2 * least) return "once settled a day's food went between " + f(least) + " and " + f(most) + " coins";
        if (last.food < first.food) return "once settled the food there is went from " + f(first.food) + " to " + f(last.food) + " meals";
        if (!small) return null;
        List<Day> short_ = log.subList(0, plan.after);
        double dear = short_.stream().mapToDouble(Day::foodCost).max().orElse(0), hungry = short_.stream().skip(3).mapToDouble(Day::fed).min().orElse(1);
        if (hungry > 0.7) return "on " + plan.plots + " plots people were still fed " + f(hungry);
        if (dear < 4 * most) return "going short a day's food only got to " + f(dear) + " coins, against " + f(most) + " after";
        return null;
    }

    private static String f(double x) {
        return String.format(Locale.ROOT, "%.2f", x);
    }
}
