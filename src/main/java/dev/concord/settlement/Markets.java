package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.MarketBlock;
import dev.concord.block.MarketCounterBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.ShopPayload;
import dev.concord.network.ShopViewPayload;
import dev.concord.network.StaffView;
import dev.concord.room.RoomScanner;
import dev.concord.sim.Market;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.sim.coin.Basket;
import dev.concord.sim.coin.Prices;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Markets (economy.md, Currency): a controller in a room, the containers in it its shelves, a counter to be
 * served at. The chief says what's sold and how many of each to keep out; the shopkeeper
 * ({@link ShopkeeperWork}) keeps the shelves at that; villagers with coin buy ({@link Shopping}) while
 * there's a shopkeeper on shift. Nobody sets a price: it's the work in a good, by how scarce it is on
 * these shelves, over what a coin counts for (sim/coin/Prices).
 */
public final class Markets {
    /** Household things villagers buy that no profession asks for in its wages. */
    /** Shelves holding this many days of what's wanted are comfortable: a good's price is just the work in it. */
    private static final double SHELF_DAYS = 2;
    /** Food stays in the stockpiles while the Town Hall serves meals and has less than this many days of them. */
    private static final double MEALS_FIRST = 2;
    /** A day's trade in the average, and a pass's look at the shelf. */
    private static final double DAY_WEIGHT = 0.3, PASS_WEIGHT = 0.02;
    private static final int MOST_GOODS = 24, MOST_KEPT = 512;

    private Markets() {
    }

    // ---- the room: shelves, counters ----

    /** What's in a market's working space or lining it. */
    public record Fittings(List<BlockPos> shelves, List<BlockPos> counters) {
    }

    private record Seen(Fittings fittings, long at) {
    }

    private record Held(Map<String, Long> items, Map<String, Integer> lacking, long at) {
    }

    private record Open(List<BlockPos> markets, long at) {
    }

    private static final Map<String, Seen> SEEN = new HashMap<>();
    private static final Map<String, Held> HELD = new HashMap<>();
    private static final Map<UUID, Open> OPEN = new HashMap<>();
    private static final Map<UUID, MealPrice> MEAL = new HashMap<>();

    private record MealPrice(double coins, long at) {
    }

    public static void clear() {
        SEEN.clear();
        HELD.clear();
        OPEN.clear();
        MEAL.clear();
    }

    private static String key(Level level, BlockPos market) {
        return level.dimension().location() + "@" + market.asLong();
    }

    private static boolean fresh(long now, long at, long ticks) {
        return now >= at && now - at < ticks;
    }

    public static boolean isMarket(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof MarketBlock;
    }

    /** Its shelves and counters, looked for at most every five seconds. */
    public static Fittings fittings(ServerLevel level, BlockPos market) {
        String key = key(level, market);
        long now = level.getGameTime();
        Seen k = SEEN.get(key);
        if (k != null && fresh(now, k.at(), 100)) return k.fittings();
        TreeSet<Long> shelves = new TreeSet<>(), counters = new TreeSet<>();
        for (long c : Workshops.about(level, market)) {
            BlockPos p = new BlockPos(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            if (!level.isLoaded(p)) continue;
            var st = level.getBlockState(p);
            if (st.getBlock() instanceof MarketCounterBlock) counters.add(p.asLong());
            else if (st.hasBlockEntity()) {
                BlockPos at = WorkshopStores.whole(level, p);
                if (!shelves.contains(at.asLong()) && WorkshopStores.counts(level, Map.of(), at)) shelves.add(at.asLong());
            }
        }
        Fittings f = new Fittings(shelves.stream().map(BlockPos::of).toList(), counters.stream().map(BlockPos::of).toList());
        SEEN.put(key, new Seen(f, now));
        return f;
    }

    /** Something changed in it: looked at afresh. */
    static void changed(ServerLevel level, BlockPos market) {
        HELD.remove(key(level, market));
    }

    /** A counter or a container was placed or broken somewhere: every market's looked over again. */
    public static void refitted() {
        SEEN.clear();
        HELD.clear();
        OPEN.clear();
    }

    /** Why nothing can be sold there ("broken", "in_hall", "no_space", "no_counter", "no_shelves"), or "". */
    public static String problem(ServerLevel level, BlockPos market) {
        if (Workshops.working(level, market).isEmpty()) {
            RoomScanner.Result room = RoomCheck.around(level, market, ConcordConfig.MAX_ROOM_VOLUME.get());
            return room.ok() ? "no_space" : "broken";
        }
        Fittings f = fittings(level, market);
        return f.counters().isEmpty() ? "no_counter" : f.shelves().isEmpty() ? "no_shelves" : "";
    }

    static final Crew CREW = Crew.whileWanted((level, data, at) -> problem(level, at).isEmpty() ? 1 : 0);

    static final KindRules.Standing STANDING = (level, data, s, c, homes) -> {
        String wrong = problem(level, c);
        if (!wrong.isEmpty()) return new KindRules.Status(wrong.equals("broken") ? "broken" : "market_" + wrong, false);
        return new KindRules.Status("market|" + goods(level, data, c).size(), true);
    };

    /** A counter from the customers' side (front) or the shopkeeper's; from anywhere beside it if that side's blocked; null if nowhere. */
    static Access.Destination counter(ServerLevel level, BlockPos counter, boolean front) {
        var st = level.getBlockState(counter);
        if (!(st.getBlock() instanceof MarketCounterBlock)) return null;
        Direction to = st.getValue(MarketCounterBlock.FACING);
        BlockPos by = counter.relative(front ? to : to.getOpposite());
        return Access.standable(level, by) ? new Access.Destination(counter, List.of(counter), List.of(by)) : Stores.by(level, counter);
    }

    // ---- its goods ----

    private static Map<String, ConcordData.Sale> goods(ServerLevel level, ConcordData data, BlockPos market) {
        ConcordData.Shop shop = data.shopOf(SettlementService.dimensionId(level), market);
        return shop == null ? Map.of() : shop.goods;
    }

    private static boolean food(ServerLevel level, String item) {
        return Meals.points(level, new ItemStack(Economy.item(item))) > 0;
    }

    /** Whether villagers buy it: food, what some profession wants in its wages, household things. Never coins. */
    static boolean sells(ServerLevel level, String item) {
        ItemStack st = new ItemStack(Economy.item(item));
        if (st.isEmpty() || Mint.coin(item)) return false;
        if (Household.kind(st) != null || Meals.points(level, st) > 0) return true;
        for (String p : Professions.ids()) if (Economy.wanted(p, st)) return true;
        return false;
    }

    /** What its shelves hold, and how many of each good they're short that the stockpiles could give (food only past the Hall's own needs). */
    private static Held look(ServerLevel level, ConcordData data, Settlement s, BlockPos market) {
        String key = key(level, market);
        long now = level.getGameTime();
        Held k = HELD.get(key);
        if (k != null && fresh(now, k.at(), 20)) return k;
        Map<String, Long> items = new HashMap<>();
        for (BlockPos shelf : fittings(level, market).shelves()) Stores.contents(level, shelf).forEach((item, n) -> items.merge(item, n, Long::sum));
        Map<String, Integer> lacking = new LinkedHashMap<>();
        Map<String, Long> stock = Economy.stock(level, data, s);
        Boolean fed = null;
        for (Map.Entry<String, ConcordData.Sale> e : goods(level, data, market).entrySet()) {
            long on = items.getOrDefault(e.getKey(), 0L);
            int most = e.getValue().keep, n = (int) Math.min(most - on, stock.getOrDefault(e.getKey(), 0L));
            if (n <= 0 || on > 0 && on > most * 0.75) continue; // not a walk a loaf
            if (food(level, e.getKey())) {
                if (fed == null) fed = EconomyData.get(level.getServer()).settlement(s.id()).hallShut || Economy.servingsInStore(level, data, s) >= MEALS_FIRST * Economy.mealsPerDay(level, data, s);
                if (!fed) continue;
            }
            lacking.put(e.getKey(), n);
        }
        Held h = new Held(items, lacking, now);
        HELD.put(key, h);
        return h;
    }

    /** What's on its shelves (up to a second old). */
    static Map<String, Long> shelved(ServerLevel level, ConcordData data, Settlement s, BlockPos market) {
        return look(level, data, s, market).items();
    }

    /** The goods to fetch for its shelves, and how many of each. */
    static Map<String, Integer> lacking(ServerLevel level, ConcordData data, Settlement s, BlockPos market) {
        return look(level, data, s, market).lacking();
    }

    /** What's on every market's shelves in the settlement: still the settlement's until it's bought. */
    static void shelved(ServerLevel level, ConcordData data, Settlement s, Map<String, Long> into) {
        for (BlockPos m : of(level, data, s)) shelved(level, data, s, m).forEach((item, n) -> into.merge(item, n, Long::sum));
    }

    static List<BlockPos> of(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.MARKET);
    }

    /** The settlement's markets that can be bought at now: sound, with a shopkeeper on shift. */
    public static List<BlockPos> open(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        Open k = OPEN.get(s.id());
        if (k != null && fresh(now, k.at(), 20)) return k.markets();
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos m : of(level, data, s)) {
            if (!problem(level, m).isEmpty()) continue;
            for (VillagerRecord v : data.villagersOf(s)) {
                if (!m.equals(Shifts.workingAt(level, v))) continue;
                out.add(m);
                break;
            }
        }
        OPEN.put(s.id(), new Open(out, now));
        return out;
    }

    /** Whether coin can be spent in the settlement at all: a sound market, with goods on its list. */
    public static boolean working(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos m : of(level, data, s)) if (problem(level, m).isEmpty() && !goods(level, data, m).isEmpty()) return true;
        return false;
    }

    // ---- prices ----

    /** What it takes to make a coin (hours), and what one counts for in prices now. */
    static double made(ServerLevel level, ColonyEcon ce) {
        return Math.max(1e-4, Economy.labour(level, ce, Mint.COPPER));
    }

    static double worth(ServerLevel level, ColonyEcon ce, SettlementEcon se) {
        return se.coinWorth > 0 ? se.coinWorth : made(level, ce);
    }

    /** How scarce a good is on these shelves: 1 until anyone's bought any here. */
    private static double scarcity(ConcordData.Sale sale) {
        if (sale.wanted < 0) return 1;
        Market.Params p = ConcordConfig.market();
        return Market.scarcity(Math.max(0, sale.shelf), sale.wanted, new Market.Params(SHELF_DAYS, p.exponent(), Math.max(0.5, p.min()), p.max()));
    }

    /** Coins a standard meal costs at its cheapest here: of what's on a shelf now, else of what's on a list; -1 with none sold. */
    static double mealCoins(ServerLevel level, ConcordData data, Settlement s) {
        EconomyData eco = EconomyData.get(level.getServer());
        ColonyEcon ce = eco.colony(s.colonyId());
        double worth = worth(level, ce, eco.settlement(s.id())), there = -1, listed = -1;
        for (BlockPos m : of(level, data, s)) {
            if (!problem(level, m).isEmpty()) continue;
            Map<String, Long> on = shelved(level, data, s, m);
            for (Map.Entry<String, ConcordData.Sale> e : goods(level, data, m).entrySet()) {
                double meals = Meals.points(level, new ItemStack(Economy.item(e.getKey()))) / Economy.mealPoints();
                if (meals <= 0 || !sells(level, e.getKey())) continue;
                Prices.Tag tag = Prices.tag(Economy.labour(level, ce, e.getKey()), scarcity(e.getValue()), worth);
                double each = tag.coins() / (double) tag.units() / meals;
                if (listed < 0 || each < listed) listed = each;
                if (on.getOrDefault(e.getKey(), 0L) > 0 && (there < 0 || each < there)) there = each;
            }
        }
        return there >= 0 ? there : listed;
    }

    /** The same, up to ten seconds old: asked for every villager. */
    static double mealPrice(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        MealPrice k = MEAL.get(s.id());
        if (k == null || !fresh(now, k.at(), 200)) MEAL.put(s.id(), k = new MealPrice(mealCoins(level, data, s), now));
        return k.coins();
    }

    /** Whether some food can be bought in the settlement. */
    static boolean sellsFood(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos m : of(level, data, s)) {
            if (problem(level, m).isEmpty() && goods(level, data, m).keySet().stream().anyMatch(item -> food(level, item))) return true;
        }
        return false;
    }

    /**
     * Its goods as a customer sees them: food while they're short of it (need, in meals), what their profession wants, and
     * a household thing they haven't one of. What they don't want they've no liking for (0).
     */
    static List<Basket.Good> stall(ServerLevel level, ConcordData data, Settlement s, BlockPos market, VillagerRecord v, double need) {
        String profession = Economy.profession(level, data, v);
        Map<String, Long> owns = EconomyData.get(level.getServer()).villager(v.id()).owns;
        long now = level.getGameTime();
        java.util.Set<String> kinds = new java.util.HashSet<>();
        EconomyData eco = EconomyData.get(level.getServer());
        ColonyEcon ce = eco.colony(s.colonyId());
        double worth = worth(level, ce, eco.settlement(s.id()));
        java.util.Set<String> had = eco.villager(v.id()).had();
        Map<String, Long> on = shelved(level, data, s, market);
        List<Basket.Good> out = new ArrayList<>();
        goods(level, data, market).forEach((item, sale) -> {
            if (!sells(level, item)) return;
            ItemStack st = new ItemStack(Economy.item(item));
            double hours = Economy.labour(level, ce, item), meals = Meals.points(level, st) / Economy.mealPoints();
            Prices.Tag price = Prices.tag(hours, scarcity(sale), worth);
            int there = (int) Math.min(Integer.MAX_VALUE, on.getOrDefault(item, 0L)), most = Basket.MOST;
            double like = Economy.wanted(profession, st) ? 1 : 0;
            if (meals > 0) {
                like = need > 0 ? 1 + like : 0;
            } else if (like == 0) {
                String kind = Household.kind(st);
                // One of a kind at a time, the first that's there.
                if (kind != null && owns.getOrDefault(kind, 0L) <= now && there >= price.units() && kinds.add(kind)) like = 0.4;
                most = 1;
            }
            out.add(new Basket.Good(item, like, hours, price, there, meals, most,
                    meals > 0 ? dev.concord.sim.Fare.pull(Meals.quality(level, st), !had.contains(item)) : 0));
        });
        return out;
    }

    // ---- trade ----

    /** What a customer came away with, by item, and the coins it cost. */
    record Served(int coins, Map<String, Integer> got) {
    }

    /** A customer's served: what they got leaves the shelves, and what they went without is remembered. */
    static Served serve(ServerLevel level, ConcordData data, Settlement s, BlockPos market, List<Basket.Line> lines) {
        ConcordData.Shop shop = data.shop(SettlementService.dimensionId(level), market);
        ColonyEcon ce = EconomyData.get(level.getServer()).colony(s.colonyId());
        int coins = 0;
        Map<String, Integer> bought = new LinkedHashMap<>();
        boolean went = false;
        for (Basket.Line l : lines) {
            ConcordData.Sale sale = shop.goods.get(l.id());
            if (sale == null) continue;
            Item item = Economy.item(l.id());
            int left = l.got();
            for (BlockPos shelf : fittings(level, market).shelves()) {
                if (left <= 0) break;
                for (ItemStack got : Stores.take(level, shelf, left, x -> x.is(item))) left -= got.getCount();
            }
            int got = l.got() - left, missed = l.wanted() - got;
            if (got > 0) {
                coins += Math.round(l.coins() * (got / (float) l.got()));
                Economy.sold(level.getServer(), s, new ItemStack(item), got);
                bought.merge(l.id(), got, Integer::sum);
            }
            sale.sold += got;
            sale.missed += missed;
            went |= missed > 0;
            double hours = Economy.labour(level, ce, l.id());
            shop.got += got * hours;
            shop.missed += missed * hours;
        }
        shop.coins += coins;
        shop.customers++;
        if (went) shop.without++;
        data.shopChanged();
        changed(level, market);
        return new Served(coins, bought);
    }

    /** Each pass: the shelves' averages move on, and coins still in the till are put away. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos m : of(level, data, s)) {
            ConcordData.Shop shop = data.shopOf(SettlementService.dimensionId(level), m);
            if (shop == null) continue;
            Map<String, Long> on = shelved(level, data, s, m);
            shop.goods.forEach((item, sale) -> sale.shelf = Market.blend(sale.shelf, on.getOrDefault(item, 0L), PASS_WEIGHT, sale.shelf < 0));
            shop.goods.keySet().removeIf(item -> {
                if (sells(level, item)) return false;
                shop.dropped.add(item); // it was once something people bought
                return true;
            });
            shop.dropped.removeIf(item -> on.getOrDefault(item, 0L) <= 0);
            data.shopChanged();
        }
        Purses.bank(level, s, EconomyData.get(level.getServer()).settlement(s.id()));
    }

    /**
     * The settlement's day closes: each market's takings go down in its history and what was wanted
     * into its averages, and what a coin counts for moves by how the day's trade went. paid: the part
     * of the coin owed at this payday that there was.
     */
    static void closeDay(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se, double paid) {
        double got = 0, missed = 0;
        for (BlockPos m : of(level, data, s)) {
            ConcordData.Shop shop = data.shopOf(SettlementService.dimensionId(level), m);
            if (shop == null) continue;
            got += shop.got;
            missed += shop.missed;
            shop.goods.values().forEach(sale -> {
                if (shop.customers > 0) sale.wanted = Market.blend(sale.wanted, sale.sold + sale.missed, DAY_WEIGHT, sale.wanted < 0);
                sale.sold = 0;
                sale.missed = 0;
            });
            shop.days.add(shop.coins);
            while (shop.days.size() > ConcordData.Shop.DAYS) shop.days.remove(0);
            shop.day = se.day;
            shop.coins = shop.customers = shop.without = 0;
            shop.got = shop.missed = 0;
            data.shopChanged();
        }
        if (got + missed <= 0) return;
        double without = missed / (got + missed);
        se.coinGot = Market.blend(se.coinGot, 1 - without, DAY_WEIGHT, false);
        ColonyEcon ce = eco.colony(s.colonyId());
        se.coinWorth = Prices.worth(worth(level, ce, se), made(level, ce), without, paid);
        eco.setDirty();
    }

    // ---- its shopkeeper ----

    /** The market a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isMarket(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isMarket(level, p)) return p;
        return null;
    }

    public static StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos market) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new FarmViewPayload.Held(item, n)));
        String doing = WorkPlan.status(v.id());
        return new StaffView.Worker(v.name(), Techs.skill(v.worked(Professions.SHOPKEEPER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                "concord.shopkeeper." + (!market.equals(Shifts.workingAt(level, v)) ? "off_duty" : doing == null ? "waiting" : doing),
                new FarmViewPayload.Hands(ConcordConfig.FARM_CARRY.get(), held));
    }

    /** It takes in what's on its list, short by what its shelves lack; it gives nothing (what comes off the list goes back by the stockpiles' own rules). */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public List<String> imports(ServerLevel level, ConcordData data, BlockPos at) {
            return new ArrayList<>(Markets.goods(level, data, at).keySet());
        }

        @Override
        public Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
            Map<String, Double> out = new HashMap<>();
            Map<String, Long> on = shelved(level, data, s, at);
            Markets.goods(level, data, at).forEach((item, sale) -> {
                double n = sale.keep - on.getOrDefault(item, 0L);
                if (n > 0) out.put(item, n);
            });
            return out;
        }
    };

    // ---- its screen ----

    public static void sendView(ServerPlayer player, ServerLevel level, BlockPos market, boolean quiet) {
        if (!isMarket(level, market)) return;
        ConcordData data = ConcordData.get(level.getServer());
        Settlement s = data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(market)).orElse(null);
        if (s == null || !SettlementService.canBuild(player, data, s)) {
            if (!quiet) player.displayClientMessage(s == null ? net.minecraft.network.chat.Component.translatable("concord.market.outside")
                    : net.minecraft.network.chat.Component.translatable("concord.claim.protected", s.name()), true);
            return;
        }
        PacketDistributor.sendToPlayer(player, view(level, data, s, market));
    }

    public static ShopViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos market) {
        EconomyData eco = EconomyData.get(level.getServer());
        ColonyEcon ce = eco.colony(s.colonyId());
        SettlementEcon se = eco.settlement(s.id());
        String dim = SettlementService.dimensionId(level);
        ConcordData.Shop shop = data.shopOf(dim, market);
        double worth = worth(level, ce, se);
        Map<String, Long> on = shelved(level, data, s, market), stock = Economy.stock(level, data, s);
        List<ShopViewPayload.Row> rows = new ArrayList<>();
        if (shop != null) shop.goods.forEach((item, sale) -> {
            double hours = Economy.labour(level, ce, item), scarcity = scarcity(sale);
            Prices.Tag tag = Prices.tag(hours, scarcity, worth);
            rows.add(new ShopViewPayload.Row(item, new ShopViewPayload.Shelf(on.getOrDefault(item, 0L).intValue(), sale.keep, stock.getOrDefault(item, 0L)),
                    new ShopViewPayload.Price(tag.coins(), tag.units(), hours, scarcity, Math.max(0, sale.wanted)), sale.sold, sale.missed));
        });
        List<String> options = new ArrayList<>();
        for (String item : new TreeSet<>(stock.keySet())) {
            if (stock.get(item) > 0 && (shop == null || !shop.goods.containsKey(item)) && sells(level, item)) options.add(item);
        }
        String wrong = problem(level, market);
        if (wrong.isEmpty()) wrong = rows.isEmpty() ? "no_goods" : !open(level, data, s).contains(market) ? "shut" : "";
        List<StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(market)) workers.add(worker(level, v, market));
        return new ShopViewPayload(market, new FarmViewPayload.Place(s.name(), data.structureName(dim, market)),
                new ShopViewPayload.Goods(wrong, rows, options, worth),
                shop == null ? ShopViewPayload.Sales.NONE : new ShopViewPayload.Sales(List.copyOf(shop.days), shop.day, shop.coins, shop.customers, shop.without),
                new StaffView.Staff(workers, CREW.wanted(level, data, market)));
    }

    /** A change from its screen. */
    public static void act(ServerPlayer player, ShopPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.market().getCenter()) > 16 * 16 || !isMarket(level, p.market())) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Settlement s = data.claimOwner(dim, ChunkPos.asLong(p.market())).filter(st -> SettlementService.canBuild(player, data, st)).orElse(null);
        if (s == null) return;
        ConcordData.Shop shop = data.shop(dim, p.market());
        ConcordData.Sale sale = shop.goods.get(p.item());
        switch (p.action()) {
            case "add" -> {
                if (sale == null && shop.goods.size() < MOST_GOODS && sells(level, p.item())) {
                    ConcordData.Sale made = new ConcordData.Sale();
                    made.keep = Math.min(16, Economy.item(p.item()).getDefaultMaxStackSize());
                    shop.goods.put(p.item(), made);
                    shop.dropped.remove(p.item());
                }
            }
            case "keep" -> {
                if (sale != null) sale.keep = Math.max(0, Math.min(MOST_KEPT, sale.keep + Math.max(-64, Math.min(64, p.step()))));
            }
            case "remove" -> {
                if (sale != null) {
                    shop.goods.remove(p.item());
                    shop.dropped.add(p.item());
                }
            }
            default -> {
                return;
            }
        }
        data.shopChanged();
        changed(level, p.market());
        sendView(player, level, p.market(), true);
    }
}
