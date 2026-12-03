package dev.concord.settlement;

import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.AdminSnapshotPayload.LinkView;
import dev.concord.network.LinkPayload;
import dev.concord.sim.Techs;
import dev.concord.sim.logistics.Distribution;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Which stockpiles each structure uses. Until the chief says otherwise a settlement's stockpiles
 * act as one: every structure takes from all of them, and a farm's workers carry its harvest to
 * the one nearest by path (any other if that's full). With Logistics researched, a structure can
 * be given its own lists: the stockpiles it takes from, and for a farm those it delivers to, in
 * order. The Town Hall's list covers meals, wages, the Workbench and research samples; a farm's
 * covers its seed. Only working stockpiles in the same settlement count.
 *
 * <p>With Logistics researched a farm also supplies itself: a harvest is resown out of the
 * farmer's hands, and a haul leaves them the seed the farm's empty plots are waiting for. What's
 * left is shared out good by good (see {@link #round}): each good has a list of rules, in order,
 * saying where it goes and how much (the farm's own, written in its screen, else a default over
 * the stockpiles it delivers to). A rule only sends to a stockpile the farm is linked to.
 */
public final class Logistics {
    private static final long FRESH = 100;

    private record Known(List<LinkView> links, long at) {
    }

    private static final Map<UUID, Known> VIEWS = new HashMap<>();

    private Logistics() {
    }

    public static boolean unlocked(ConcordData data, Settlement s) {
        return data.colony(s.colonyId()).map(c -> c.research().isDone(Techs.LOGISTICS.id())).orElse(false);
    }

    /** Whether farms here keep their own seed before sending anything on. */
    public static boolean selfSupplies(ConcordData data, Settlement s) {
        return unlocked(data, s);
    }

    private static boolean storeOf(ServerLevel level, ConcordData data, Settlement s, String dim, BlockPos c) {
        return level.isLoaded(c) && level.getBlockState(c).getBlock() instanceof StockpileBlock
                && data.claimOwner(dim, ChunkPos.asLong(c)).filter(o -> o.id().equals(s.id())).isPresent();
    }

    /** The settlement's working stockpiles' controllers, in a set order. */
    public static List<BlockPos> stores(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (storeOf(level, data, s, dim, c) && Stockpile.problem(level, c).isEmpty()) out.add(c.immutable());
        }
        out.sort(Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /**
     * A structure's own list for one side, cut down to stockpiles that still work here, and (what
     * it delivers to) structures that still take some of what it makes; null while it has none.
     */
    private static List<BlockPos> listed(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, int side) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> list = data.links(dim, structure, side);
        if (list == null) return null;
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : list) {
            if (storeOf(level, data, s, dim, c) && Stockpile.problem(level, c).isEmpty()) out.add(c);
            else if (side == ConcordData.LINK_TO && !offer(level, data, s, structure, c).isEmpty()) out.add(c);
        }
        return out;
    }

    // ---- structures linked to each other ----

    /** Whether goods can be put into a structure itself (a bakehouse's machines); farms and the Town Hall hold nothing. */
    /** A settlement's worked structures, whose workers carry: farms, bakehouses, mines. */
    public static List<BlockPos> worked(ServerLevel level, ConcordData data, Settlement s) {
        List<BlockPos> out = new ArrayList<>(Farms.farmsOf(level, data, s));
        out.addAll(Bakehouses.bakehousesOf(level, data, s));
        out.addAll(Mines.minesOf(level, data, s));
        out.addAll(Workshops.workshopsOf(level, data, s));
        return out;
    }

    /** Whether a structure is worked: a farm, a bakehouse or a mine. */
    public static boolean isWorked(ServerLevel level, BlockPos pos) {
        dev.concord.structure.StructureKind k = dev.concord.structure.StructureKinds.ofController(level.getBlockState(pos).getBlock());
        return k != null && k.worked();
    }

    public static boolean holds(ServerLevel level, BlockPos structure) {
        return level.isLoaded(structure) && (Bakehouses.isBakehouse(level, structure) || Workshops.isWorkshop(level, structure));
    }

    /**
     * What one structure can carry straight to another: the goods it makes that the other imports,
     * where the other can hold goods and both are the settlement's. Empty: no link between them.
     */
    public static List<String> offer(ServerLevel level, ConcordData data, Settlement s, BlockPos from, BlockPos to) {
        if (from.equals(to) || !holds(level, to) || !level.isLoaded(from)) return List.of();
        String dim = SettlementService.dimensionId(level);
        if (data.claimOwner(dim, ChunkPos.asLong(to)).filter(o -> o.id().equals(s.id())).isEmpty()) return List.of();
        if (!isWorked(level, from)) return List.of();
        List<String> out = new ArrayList<>();
        for (String good : goods(level, data, from)) if (importOf(level, data, to, good) != null) out.add(good);
        return out;
    }

    /** Whether a structure takes a good brought straight to it (it's one of its imports). */
    private static boolean importsGood(ServerLevel level, ConcordData data, BlockPos structure, String good) {
        return holds(level, structure) && importOf(level, data, structure, good) != null;
    }

    /** Room a structure has for a good brought in. */
    private static long roomIn(ServerLevel level, ConcordData data, BlockPos structure, ItemStack item) {
        if (!importsGood(level, data, structure, Planting.id(item.getItem()))) return 0;
        if (Workshops.isWorkshop(level, structure)) return Workshops.roomFor(level, structure, Planting.id(item.getItem()));
        return Bakehouses.roomFor(level, data, structure, item.getItem());
    }

    /** Puts goods into a structure; what didn't fit. */
    private static ItemStack putIn(ServerLevel level, ConcordData data, BlockPos structure, ItemStack stack) {
        if (!importsGood(level, data, structure, Planting.id(stack.getItem()))) return stack;
        if (Workshops.isWorkshop(level, structure)) return Workshops.putIn(level, structure, stack);
        return Bakehouses.putIn(level, data, structure, stack);
    }

    /** Whether a structure takes from every stockpile (it has no list of its own). */
    public static boolean pooled(ServerLevel level, ConcordData data, BlockPos structure) {
        return data.links(SettlementService.dimensionId(level), structure, ConcordData.LINK_FROM) == null;
    }

    /**
     * The stockpiles a structure takes from: those on its list, in its order, else all of the
     * settlement's nearest first, so each good comes from the nearest stockpile that has it.
     */
    public static List<Stockpile> sources(ServerLevel level, ConcordData data, Settlement s, BlockPos structure) {
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : sourcePlaces(level, data, s, structure)) Stockpile.open(level, c).ifPresent(out::add);
        return out;
    }

    /** The controllers of the stockpiles a structure takes from, in order: those on its list, else all of the settlement's, nearest first. */
    public static List<BlockPos> sourcePlaces(ServerLevel level, ConcordData data, Settlement s, BlockPos structure) {
        List<BlockPos> list = listed(level, data, s, structure, ConcordData.LINK_FROM);
        return list != null ? list : byDistance(level, data, s, structure);
    }

    private record Order(List<BlockPos> stores, long at) {
    }

    private static final Map<String, Order> ORDERS = new HashMap<>();

    /**
     * The settlement's stockpiles by the walk from a structure, nearest first; those that can't be
     * walked to after, by straight distance. Worked out at most every five seconds.
     */
    public static List<BlockPos> byDistance(ServerLevel level, ConcordData data, Settlement s, BlockPos structure) {
        String key = SettlementService.dimensionId(level) + "@" + structure.asLong();
        long now = level.getGameTime();
        Order o = ORDERS.get(key);
        if (o != null && now >= o.at() && now - o.at() < FRESH) return o.stores();
        BlockPos at = Walking.standNear(level, structure);
        Map<BlockPos, Double> walk = new HashMap<>();
        List<BlockPos> out = new ArrayList<>(stores(level, data, s));
        for (BlockPos c : out) walk.put(c, at == null ? Double.NaN : Walking.length(level, at, c));
        out.sort(Comparator.comparing((BlockPos c) -> Double.isNaN(walk.get(c)))
                .thenComparingDouble(c -> Double.isNaN(walk.get(c)) ? c.distSqr(structure) : walk.get(c))
                .thenComparingLong(BlockPos::asLong));
        List<BlockPos> done = List.copyOf(out);
        ORDERS.put(key, new Order(done, now));
        return done;
    }

    /**
     * The stockpiles a structure with no list of its own is shown drawing from: for each of its
     * imports the nearest that has some, else (none has any of them, or it imports nothing listed)
     * the nearest one.
     */
    private static List<BlockPos> nearestByImport(ServerLevel level, ConcordData data, Settlement s, BlockPos structure) {
        List<BlockPos> order = byDistance(level, data, s, structure);
        java.util.Set<String> wanted = new java.util.HashSet<>(imports(level, data, structure));
        if (order.isEmpty() || wanted.isEmpty()) return List.of(); // nothing to draw (a mine): no default draw link
        java.util.LinkedHashSet<BlockPos> out = new java.util.LinkedHashSet<>();
        for (BlockPos c : order) {
            if (wanted.isEmpty()) break;
            Optional<Stockpile> sp = Stockpile.open(level, c);
            if (sp.isEmpty()) continue;
            for (dev.concord.network.StockpileViewPayload.Entry e : sp.get().view().entries()) {
                if (e.count() <= 0) continue;
                String key = importOf(level, data, structure, Planting.id(e.item().getItem()));
                if (key != null && wanted.remove(key)) out.add(c);
            }
        }
        if (out.isEmpty()) out.add(order.get(0));
        return List.copyOf(out);
    }

    /** Imports standing for every fuel a bakehouse is allowed, and for anything villagers eat. */
    public static final String FUEL = "fuel", FOOD = "food";

    /**
     * A structure's imports, each of which a draw link can be given or not: a bakehouse's wheat,
     * flour and fuel (its allowed fuels as one), a farm's seeds in its mix, the Town Hall's food
     * (for meals). Anything else a structure draws (the Hall's wages, samples and building
     * materials) isn't an import: any link it has gives it.
     */
    public static List<String> imports(ServerLevel level, ConcordData data, BlockPos structure) {
        if (Bakehouses.isBakehouse(level, structure)) return List.of(Bakehouses.WHEAT, Bakehouses.FLOUR, FUEL);
        if (Workshops.isWorkshop(level, structure)) return Workshops.imports(level, structure);
        if (level.getBlockState(structure).getBlock() instanceof dev.concord.block.TownHallBlock) return List.of(FOOD);
        if (Farms.isFarm(level, structure)) {
            List<String> out = new ArrayList<>();
            Planting.mix(level, data, structure).forEach((seed, pct) -> {
                if (pct > 0) out.add(seed);
            });
            return out;
        }
        return List.of();
    }

    /** The import an item is drawn as by a structure, or null: not one of its imports (any link gives it). */
    private static String importOf(ServerLevel level, ConcordData data, BlockPos structure, String item) {
        if (Bakehouses.isBakehouse(level, structure)) {
            if (item.equals(Bakehouses.WHEAT) || item.equals(Bakehouses.FLOUR)) return item;
            return Bakehouses.fuels(level, data, structure).contains(item) ? FUEL : null;
        }
        if (Workshops.isWorkshop(level, structure)) {
            List<String> in = Workshops.imports(level, structure);
            if (in.contains(item)) return item;
            return in.contains(FUEL) && Bakehouses.fuels(level, data, structure).contains(item) ? FUEL : null;
        }
        if (Farms.isFarm(level, structure) && Planting.isSeed(item)) return item;
        if (level.getBlockState(structure).getBlock() instanceof dev.concord.block.TownHallBlock
                && Meals.points(level, new ItemStack(Planting.item(item))) > 0) return FOOD;
        return null;
    }

    /** Whether a structure draws an item from a stockpile it takes from: everything, unless the link was given only some imports. */
    public static boolean provides(ServerLevel level, ConcordData data, BlockPos structure, BlockPos stockpile, String item) {
        java.util.Set<String> only = data.draws(SettlementService.dimensionId(level), structure, stockpile);
        if (only == null) return true;
        String key = importOf(level, data, structure, item);
        return key == null || only.contains(key);
    }

    /** The stockpiles a structure draws a good from, in order. */
    public static List<BlockPos> sourcePlaces(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, String good) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : sourcePlaces(level, data, s, structure)) if (provides(level, data, structure, c, good)) out.add(c);
        return out;
    }

    /** The stockpiles a structure draws a good from, opened, in order. */
    public static List<Stockpile> sources(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, String good) {
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : sourcePlaces(level, data, s, structure, good)) Stockpile.open(level, c).ifPresent(out::add);
        return out;
    }

    /** The stockpiles a farm delivers to, in order; null while it has no list (then the nearest by path, or any). */
    public static List<BlockPos> deliveries(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        return listed(level, data, s, farm, ConcordData.LINK_TO);
    }

    /** Where a farm's harvest can be put: the stockpiles it delivers to, in order, else all of the settlement's. */
    public static List<Stockpile> deliveryStores(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        List<BlockPos> list = deliveries(level, data, s, farm);
        if (list == null) return Meals.stockpiles(level, data, s);
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : list) Stockpile.open(level, c).ifPresent(out::add);
        return out;
    }

    // ---- a farm's goods and their rules ----

    public static final String SELF = Distribution.SELF;

    /** How many harvests are tried to learn what a crop gives, and in how many of them an item must turn up to count. */
    private static final int ROLLS = 16, COMMON = 4;
    private static final Map<net.minecraft.world.level.block.Block, List<Item>> DROPS = new HashMap<>();

    private static String id(BlockPos store) {
        return String.valueOf(store.asLong());
    }

    private static long day(ServerLevel level) {
        return Math.floorDiv(level.getDayTime(), 24000L);
    }

    /** What a ripe crop usually drops: its produce first, its seed last. */
    private static List<Item> drops(ServerLevel level, BlockPos at, net.minecraft.world.level.block.CropBlock crop, Item seed) {
        return DROPS.computeIfAbsent(crop, c -> {
            Map<Item, Integer> seen = new LinkedHashMap<>();
            net.minecraft.world.level.block.state.BlockState ripe = crop.getStateForAge(crop.getMaxAge());
            for (int i = 0; i < ROLLS; i++) {
                java.util.Set<Item> once = new java.util.HashSet<>();
                for (ItemStack d : net.minecraft.world.level.block.Block.getDrops(ripe, level, at, null)) {
                    if (!d.isEmpty() && once.add(d.getItem())) seen.merge(d.getItem(), 1, Integer::sum);
                }
            }
            List<Item> out = new ArrayList<>();
            seen.forEach((item, n) -> {
                if (n >= COMMON && item != seed) out.add(item);
            });
            if (seen.getOrDefault(seed, 0) >= COMMON) out.add(seed);
            return List.copyOf(out);
        });
    }

    /**
     * The goods a worked structure gives (item ids), and anything it has rules for. A farm: what
     * the crops in its mix and on its plots drop. A bakehouse: flour if it has a quern, bread if
     * it has an oven. A mine: the minerals it digs (those with a share), most of it first.
     */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos farm) {
        String dim = SettlementService.dimensionId(level);
        if (Mines.isMine(level, farm)) {
            List<dev.concord.sim.mining.Geology.Lode> lodes = Mines.lodes(level, new ChunkPos(farm));
            List<Map.Entry<String, Double>> shares = new ArrayList<>(Mines.shares(level, data, farm, lodes).entrySet());
            shares.sort(Map.Entry.<String, Double>comparingByValue().reversed());
            // Only what the colony knows is down there: an unsurveyed mine doesn't say what it digs.
            java.util.Set<String> seen = data.claimOwner(dim, ChunkPos.asLong(farm)).flatMap(o -> data.colony(o.colonyId()))
                    .flatMap(c -> Mines.known(level, c, new ChunkPos(farm))).map(sv -> sv.abundance().keySet()).orElse(java.util.Set.of());
            java.util.Set<String> dug = new java.util.LinkedHashSet<>();
            for (Map.Entry<String, Double> e : shares) {
                if (e.getValue() > 0 && seen.contains(e.getKey()) && Mines.item(e.getKey()) != null) dug.add(e.getKey());
            }
            dug.addAll(new java.util.TreeSet<>(data.rulesOf(dim, farm).keySet()));
            return new ArrayList<>(dug);
        }
        if (Workshops.isWorkshop(level, farm)) {
            java.util.Set<String> made = new java.util.LinkedHashSet<>(Workshops.exports(level, farm));
            made.addAll(new java.util.TreeSet<>(data.rulesOf(dim, farm).keySet()));
            return new ArrayList<>(made);
        }
        if (Bakehouses.isBakehouse(level, farm)) {
            Bakehouses.Stations st = Bakehouses.stations(level, farm);
            java.util.Set<String> made = new java.util.LinkedHashSet<>();
            if (!st.querns().isEmpty()) made.add(Bakehouses.FLOUR);
            if (!st.ovens().isEmpty()) made.add(Bakehouses.BREAD);
            made.addAll(new java.util.TreeSet<>(data.rulesOf(dim, farm).keySet()));
            return new ArrayList<>(made);
        }
        java.util.Set<String> crops = new java.util.LinkedHashSet<>();
        Planting.mix(level, data, farm).forEach((crop, share) -> {
            if (share > 0) crops.add(crop);
        });
        crops.addAll(new java.util.TreeSet<>(Planting.counts(level, Farms.plots(level, data, dim, farm)).keySet()));
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String c : crops) {
            Item seed = Planting.item(c);
            if (!(seed instanceof net.minecraft.world.item.BlockItem bi) || !(bi.getBlock() instanceof net.minecraft.world.level.block.CropBlock crop)) continue;
            for (Item item : drops(level, farm, crop, seed)) out.add(Planting.id(item));
        }
        out.addAll(new java.util.TreeSet<>(data.rulesOf(dim, farm).keySet()));
        return new ArrayList<>(out);
    }

    /** Every farm's goods, for the logistics page. */
    public static List<dev.concord.network.AdminSnapshotPayload.Exports> exports(ServerLevel level, ConcordData data, Settlement s) {
        List<dev.concord.network.AdminSnapshotPayload.Exports> out = new ArrayList<>();
        List<BlockPos> worked = worked(level, data, s);
        for (BlockPos from : worked) {
            List<dev.concord.network.AdminSnapshotPayload.Offer> offers = new ArrayList<>();
            for (BlockPos to : worked) {
                List<String> goods = offer(level, data, s, from, to);
                if (!goods.isEmpty()) offers.add(new dev.concord.network.AdminSnapshotPayload.Offer(to, goods));
            }
            out.add(new dev.concord.network.AdminSnapshotPayload.Exports(from, goods(level, data, from), imports(level, data, from), offers));
        }
        return out;
    }

    /**
     * Whether a structure's default list for a good starts with itself: a farm that supplies
     * itself keeps its seed, and a bakehouse with an oven keeps its flour to bake.
     */
    private static boolean wantsOwn(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, String good) {
        if (structure == null || Workshops.isWorkshop(level, structure)) return false;
        if (Bakehouses.isBakehouse(level, structure)) {
            return good.equals(Bakehouses.FLOUR) && !Bakehouses.stations(level, structure).ovens().isEmpty();
        }
        return selfSupplies(data, s) && Planting.isSeed(good);
    }

    /** A good's rules until the chief writes others: the structure keeps what it wants of its own, then each stockpile in order takes what's left. */
    private static List<Distribution.Rule> defaults(boolean self, String good, List<BlockPos> order) {
        List<Distribution.Rule> out = new ArrayList<>();
        if (self) out.add(new Distribution.Rule(SELF, Distribution.Kind.MAX, 0));
        for (BlockPos c : order) out.add(new Distribution.Rule(id(c), Distribution.Kind.REST, 0));
        return out;
    }

    /**
     * As above where the order may hold structures linked to: each that imports the good asks for
     * what it has room for (max), after the structure itself and before the stockpiles; one that
     * doesn't import it is left out.
     */
    private static List<Distribution.Rule> defaults(ServerLevel level, ConcordData data, boolean self, String good, List<BlockPos> order) {
        List<BlockPos> stores = new ArrayList<>();
        List<Distribution.Rule> out = new ArrayList<>();
        if (self) out.add(new Distribution.Rule(SELF, Distribution.Kind.MAX, 0));
        for (BlockPos c : order) {
            if (!holds(level, c)) stores.add(c);
            else if (importsGood(level, data, c, good)) out.add(new Distribution.Rule(id(c), Distribution.Kind.MAX, 0));
        }
        for (BlockPos c : stores) out.add(new Distribution.Rule(id(c), Distribution.Kind.REST, 0));
        return out;
    }

    /** A farm's rules for a good: its own list, else the default over the stockpiles it delivers to. */
    public static List<Distribution.Rule> rules(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, String good) {
        return rules(level, data, s, farm, good, deliveryOrder(level, data, s, farm, farm));
    }

    /**
     * As above, with the farm's delivery order already worked out (it costs a look at every
     * stockpile). A rule of its own list for a destination that's no longer among the ones it
     * delivers to (unlinked, or gone) is left out, wherever the list is read.
     */
    private static List<Distribution.Rule> rules(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, String good, List<BlockPos> order) {
        List<Distribution.Rule> own = data.rules(SettlementService.dimensionId(level), farm, good);
        if (own == null) return defaults(level, data, wantsOwn(level, data, s, farm, good), good, order);
        java.util.Set<String> linked = new java.util.HashSet<>();
        linked.add(SELF);
        for (BlockPos c : order) linked.add(id(c));
        return dev.concord.sim.logistics.Rules.keep(own, linked);
    }

    /**
     * How much of so much flour a bakehouse would keep to bake: what its rules for flour give to
     * itself, with every other destination taking all it's offered. Nothing without an oven. An
     * estimate for planning a fetch: a quern's flour is really shared out by {@link #share}.
     */
    public static long toBake(ServerLevel level, ConcordData data, Settlement s, BlockPos bakehouse, long flour, boolean ovens) {
        if (!ovens || flour <= 0) return 0;
        List<Distribution.Rule> list = rules(level, data, s, bakehouse, Bakehouses.FLOUR);
        Distribution.Tally today = data.sent(SettlementService.dimensionId(level), bakehouse, Bakehouses.FLOUR, day(level)).copy();
        Distribution.Result r = Distribution.allot(flour, list, to -> new Distribution.Taker(flour, flour), today);
        long kept = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).to().equals(SELF)) kept += r.given()[i];
        return kept;
    }

    /** Whether a farm keeps this seed for itself: farms supply themselves, and its rules for the seed still say so. */
    public static boolean keeps(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, String seed) {
        if (!selfSupplies(data, s)) return false;
        List<Distribution.Rule> own = data.rules(SettlementService.dimensionId(level), farm, seed);
        if (own == null) return Planting.isSeed(seed);
        for (Distribution.Rule r : own) if (r.to().equals(SELF)) return true;
        return false;
    }

    /** A sower's seed as far as the farm keeps it: null where farms don't supply themselves. */
    public static Planting.Hand own(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, Planting.Hand hand) {
        if (hand == null || !selfSupplies(data, s)) return null;
        return new Planting.Hand() {
            @Override
            public List<ItemStack> holding() {
                List<ItemStack> out = new ArrayList<>();
                for (ItemStack it : hand.holding()) {
                    if (!it.isEmpty() && keeps(level, data, s, farm, Planting.id(it.getItem()))) out.add(it);
                }
                return out;
            }

            @Override
            public boolean useUp(Item seed) {
                return keeps(level, data, s, farm, Planting.id(seed)) && hand.useUp(seed);
            }
        };
    }

    /** The farm screen's Distribution section: each good's rules, and where a rule can send to. */
    public static dev.concord.network.FarmViewPayload.Sharing sharing(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        if (!unlocked(data, s)) return dev.concord.network.FarmViewPayload.Sharing.NONE;
        List<dev.concord.network.FarmViewPayload.Dest> places = new ArrayList<>();
        // A workshop moves goods between its own machines by its flow: it isn't a destination of its own.
        if (!Workshops.isWorkshop(level, farm)) places.add(new dev.concord.network.FarmViewPayload.Dest(SELF, ""));
        List<BlockPos> order = deliveryOrder(level, data, s, farm, farm);
        for (BlockPos c : order) places.add(new dev.concord.network.FarmViewPayload.Dest(id(c), Naming.of(level, c)));
        List<dev.concord.network.FarmViewPayload.Good> goods = new ArrayList<>();
        for (String good : goods(level, data, farm)) {
            List<Distribution.Rule> list = rules(level, data, s, farm, good, order);
            List<dev.concord.network.FarmViewPayload.Rule> rows = new ArrayList<>();
            for (Distribution.Rule r : list) rows.add(new dev.concord.network.FarmViewPayload.Rule(r.to(), r.kind().name(), r.value()));
            goods.add(new dev.concord.network.FarmViewPayload.Good(good, rows, dev.concord.sim.logistics.Rules.leaves(list, SELF)));
        }
        return new dev.concord.network.FarmViewPayload.Sharing(true, places, goods);
    }

    /** A change to a good's rules from the farm screen. The first change turns the default into the farm's own list. */
    public static void edit(ServerPlayer player, dev.concord.network.RulePayload p) {
        if (!(player.level() instanceof ServerLevel level) || !level.isLoaded(p.farm())) return;
        if (!isWorked(level, p.farm())) return;
        if (player.distanceToSqr(p.farm().getCenter()) > 16 * 16) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(p.farm()));
        if (owner.isEmpty() || !SettlementService.canBuild(player, data, owner.get()) || !unlocked(data, owner.get())) return;
        Settlement s = owner.get();
        net.minecraft.resources.ResourceLocation item = net.minecraft.resources.ResourceLocation.tryParse(p.good());
        if (item == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(item)) return;
        List<BlockPos> order = deliveryOrder(level, data, s, p.farm(), p.farm());
        List<Distribution.Rule> now = rules(level, data, s, p.farm(), p.good(), order);
        java.util.Set<String> places = new java.util.HashSet<>();
        if (!Workshops.isWorkshop(level, p.farm())) places.add(SELF);
        for (BlockPos c : order) if (!holds(level, c) || importsGood(level, data, c, p.good())) places.add(id(c));
        List<Distribution.Rule> next = now;
        try {
            next = switch (p.action()) {
                case "add" -> places.contains(p.arg()) ? dev.concord.sim.logistics.Rules.add(now, p.arg()) : now;
                case "remove" -> dev.concord.sim.logistics.Rules.remove(now, p.index());
                case "up" -> dev.concord.sim.logistics.Rules.move(now, p.index(), -1);
                case "down" -> dev.concord.sim.logistics.Rules.move(now, p.index(), 1);
                case "to" -> places.contains(p.arg()) ? dev.concord.sim.logistics.Rules.retarget(now, p.index(), p.arg()) : now;
                case "kind" -> dev.concord.sim.logistics.Rules.kind(now, p.index(), Distribution.Kind.valueOf(p.arg()));
                case "value" -> dev.concord.sim.logistics.Rules.value(now, p.index(), Double.parseDouble(p.arg()));
                default -> now;
            };
        } catch (IllegalArgumentException e) {
            // not a kind or a number: nothing changes
        }
        if (next != now) {
            data.setRules(dim, p.farm(), p.good(), next);
            VIEWS.remove(s.id());
            NODES.remove(s.id());
        }
        dev.concord.block.FarmControllerBlock.sendView(player, level, p.farm(), true);
        dev.concord.block.BakehouseBlock.sendView(player, level, p.farm(), true);
        dev.concord.block.MineBlock.sendView(player, level, p.farm(), true);
    }

    // ---- hauls ----

    /** One stop of a haul: the stockpile, where to stand by it, what to put in, and the farm whose rules sent it (null: none). */
    public record Stop(BlockPos store, Access.Destination at, Map<Item, Integer> goods, BlockPos farm) {
    }

    /**
     * A haul: its stops in order, what nothing would take, and whether that's for want of room
     * (every stockpile it could go to was looked at) rather than a stockpile nobody can get to.
     */
    public record Round(List<Stop> stops, Map<Item, Integer> spare, boolean full) {
    }

    /** The stockpiles a load can go to, in the order they're tried: the farm's list, else the nearest by path, then the others by distance. */
    private static List<BlockPos> deliveryOrder(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos from) {
        List<BlockPos> listed = farm == null ? null : deliveries(level, data, s, farm);
        if (listed != null) return listed;
        BlockPos origin = farm == null ? from : farm;
        List<BlockPos> out = new ArrayList<>(stores(level, data, s));
        out.sort(Comparator.comparingDouble(c -> c.distSqr(origin)));
        BlockPos nearest = farm == null ? null : Walking.nearestStockpile(level, data, s, farm);
        if (nearest != null && out.remove(nearest)) out.add(0, nearest);
        return out;
    }

    /**
     * Plans a farmer's haul of what they carry: every good shared out by its rules (Distribution),
     * each destination taking its cut and what it has room for and passing the rest on. The farm
     * itself takes the seed its empty plots are waiting for. done are stockpiles this haul has
     * already been to; blocked ones couldn't be walked to. farm may be null (no farm now): then
     * every stockpile takes what's left, the nearest first.
     */
    public static Round round(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos from, List<ItemStack> load,
                              Set<BlockPos> done, Set<BlockPos> blocked) {
        return plan(level, data, s, farm, from, load, done, blocked, true, true, null);
    }

    /** A good shared out where it's made: how much of it was shared out, what the structure keeps of that, and the haul for what leaves. */
    public record Shared(int batch, int kept, Round round) {
    }

    private static int count(Map<Item, Integer> goods) {
        int n = 0;
        for (int v : goods.values()) n += v;
        return n;
    }

    /** How much a haul's stops take, together. */
    public static int leaving(Round round) {
        int n = 0;
        for (Stop stop : round.stops()) n += count(stop.goods());
        return n;
    }

    /**
     * Shares out a good a structure makes and also uses (a bakehouse's flour) before it's picked
     * up, once: by its rules, the structure itself (keeps: it has a use for it) taking all it's
     * given, every other destination what it has room for now. No more is shared out than leaves
     * what a carrier has free hands for; the rest waits for another time. The haul's stops are
     * the carrier's to walk as they are: planning what's picked up again would share it out twice.
     */
    public static Shared share(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, BlockPos from, Item good,
                               int count, int hands, boolean keeps, Set<BlockPos> blocked) {
        String id = Planting.id(good);
        int batch = count;
        while (batch > 0) {
            List<ItemStack> load = new ArrayList<>();
            for (int left = batch; left > 0; left -= 64) load.add(new ItemStack(good, Math.min(left, 64)));
            Map<String, Long> own = keeps ? Map.of(id, (long) batch) : Map.of();
            boolean fits = batch <= hands; // no more than the batch can leave
            Round round = plan(level, data, s, structure, from, load, Set.of(), blocked, true, fits, own);
            int out = leaving(round);
            if (out <= hands) {
                // The same again for good: what shares are left owed is only kept from the plan that's used.
                if (!fits) round = plan(level, data, s, structure, from, load, Set.of(), blocked, true, true, own);
                return new Shared(batch, batch - out - count(round.spare()), round);
            }
            batch = Math.min(batch - 1, (int) ((long) batch * hands / out));
        }
        return new Shared(0, 0, new Round(List.of(), Map.of(), false));
    }

    /**
     * As {@link #round}; hands: someone's carrying it, so the farm can keep seed in them. owe: what shares are left owed is
     * remembered. own: what the structure itself takes of each good (null: a farm's seed for its empty plots, worked out here).
     */
    private static Round plan(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos from, List<ItemStack> load,
                              Set<BlockPos> done, Set<BlockPos> blocked, boolean hands, boolean owe, Map<String, Long> own) {
        String dim = SettlementService.dimensionId(level);
        long day = day(level);
        Map<String, Long> goods = new LinkedHashMap<>();
        Map<String, ItemStack> kinds = new HashMap<>();
        for (ItemStack it : load) {
            if (it.isEmpty()) continue;
            String id = Planting.id(it.getItem());
            goods.merge(id, (long) it.getCount(), Long::sum);
            kinds.putIfAbsent(id, it.copyWithCount(1));
        }
        List<BlockPos> order = deliveryOrder(level, data, s, farm, from);
        Map<String, Stockpile> open = new LinkedHashMap<>();
        Map<String, BlockPos> inside = new HashMap<>();
        Map<String, Stop> places = new HashMap<>();
        boolean unseen = false;
        for (BlockPos c : order) {
            if (done.contains(c)) continue;
            if (holds(level, c)) {
                // A structure linked to: goods go into it, handed in by one of its stations.
                Access.Destination at = blocked.contains(c) || !hands ? null
                        : Workshops.isWorkshop(level, c) ? Workshops.dropAt(level, c) : Bakehouses.dropAt(level, data, c);
                if (at == null && hands) {
                    unseen = true;
                    continue;
                }
                inside.put(id(c), c);
                places.put(id(c), new Stop(c, at, new LinkedHashMap<>(), farm));
                continue;
            }
            Access.Destination at = blocked.contains(c) ? null : Jobs.stockpileDestination(level, data, s, c);
            Optional<Stockpile> sp = at == null ? Optional.empty() : Stockpile.open(level, c);
            if (sp.isEmpty()) {
                unseen = true;
                continue;
            }
            open.put(id(c), sp.get());
            places.put(id(c), new Stop(c, at, new LinkedHashMap<>(), farm));
        }
        boolean self = farm != null && hands && selfSupplies(data, s) && Farms.isFarm(level, farm);
        java.util.Set<String> kept = new java.util.HashSet<>();
        if (self) {
            for (String seed : Planting.seedsIn(load).keySet()) if (keeps(level, data, s, farm, seed)) kept.add(seed);
        }
        Map<String, Long> keep = own != null ? own : self ? Planting.wanted(level, data, farm, kept) : Map.of();
        Map<String, Distribution.Tally> counts = new HashMap<>();
        Distribution.Plan plan = Distribution.plan(goods,
                good -> farm == null ? defaults(false, good, order) : rules(level, data, s, farm, good, order),
                (to, good) -> {
                    if (to.equals(SELF)) {
                        long n = keep.getOrDefault(good, 0L);
                        return new Distribution.Taker(n, n);
                    }
                    BlockPos in = inside.get(to);
                    if (in != null) {
                        long room = roomIn(level, data, in, kinds.get(good));
                        return new Distribution.Taker(room, room);
                    }
                    Stockpile sp = open.get(to);
                    if (sp == null) return null;
                    long room = room(sp, kinds.get(good));
                    return new Distribution.Taker(room, room);
                },
                // A copy: the day's count only grows by what's really put in (unload).
                good -> counts.computeIfAbsent(good, g -> farm == null ? new Distribution.Tally() : data.sent(dim, farm, g, day).copy()),
                SELF);
        if (farm != null && owe) {
            counts.forEach((good, planned) -> data.sent(dim, farm, good, day).keepOwed(planned));
            data.sentChanged();
        }
        List<Stop> stops = new ArrayList<>();
        for (Distribution.Stop st : plan.stops()) {
            Stop stop = places.get(st.to());
            st.goods().forEach((good, n) -> stop.goods().put(kinds.get(good).getItem(), (int) Math.min(Integer.MAX_VALUE, n)));
            stops.add(stop);
        }
        Map<Item, Integer> spare = new LinkedHashMap<>();
        plan.left().forEach((good, n) -> spare.put(kinds.get(good).getItem(), (int) Math.min(Integer.MAX_VALUE, n)));
        return new Round(stops, spare, !order.isEmpty() && !unseen);
    }

    /** Room a stockpile has for an item: in the containers holding it, and in its free ones. */
    private static long room(Stockpile sp, ItemStack item) {
        long n = sp.spare(item);
        for (Stockpile.Slot slot : sp.freeSlots()) n += slot.capacity(item);
        return n;
    }

    /** What a villager is carrying (copies): their body's load, or without one the load kept for them. */
    public static List<ItemStack> carried(ServerLevel level, dev.concord.data.VillagerRecord v) {
        if (v.entity() == null) return Unseen.carried(ConcordData.get(level.getServer()), v.id());
        return level.getEntity(v.entity()) instanceof dev.concord.entity.ConcordVillager c ? c.carried() : List.of();
    }

    /** Goods went into a stockpile: the stock count hears of it, and so do the day's amounts of the farm that sent them. */
    private static void sent(ServerLevel level, Stop stop, Item item, int n) {
        if (n <= 0) return;
        ConcordData data = ConcordData.get(level.getServer());
        if (!holds(level, stop.store())) {
            data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(stop.store()))
                    .ifPresent(owner -> Economy.stored(owner, new ItemStack(item), n));
        }
        if (stop.farm() == null) return;
        data.sent(SettlementService.dimensionId(level), stop.farm(), Planting.id(item), day(level)).add(id(stop.store()), n);
        data.sentChanged();
    }

    /**
     * Puts a stop's goods into its stockpile out of the farmer's hands. What doesn't fit after all
     * stays with them: how much that was.
     */
    public static int unload(ServerLevel level, Carrier carrier, Stop stop) {
        boolean into = holds(level, stop.store());
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Stockpile> sp = into ? Optional.empty() : Stockpile.open(level, stop.store());
        int back = 0;
        for (Map.Entry<Item, Integer> e : stop.goods().entrySet()) {
            if (sp.isEmpty() && !into) {
                back += e.getValue();
                continue;
            }
            for (ItemStack part : carrier.uncarry(e.getKey(), e.getValue())) {
                ItemStack left = into ? putIn(level, data, stop.store(), part) : sp.get().insert(part);
                back += left.getCount();
                sent(level, stop, e.getKey(), part.getCount() - left.getCount());
                if (!left.isEmpty()) carrier.carry(List.of(left));
            }
        }
        return back;
    }

    /** Throws away what a haul found no room for anywhere. */
    public static void discard(Carrier carrier, Map<Item, Integer> spare) {
        spare.forEach(carrier::uncarry);
    }

    /** Whether any of a harvest nobody carries would be taken by the stockpiles its farm's rules send it to. */
    public static boolean takes(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, List<ItemStack> drops) {
        return !plan(level, data, s, farm, farm, drops, Set.of(), Set.of(), false, false, null).stops().isEmpty();
    }

    /** The stockpile a farm with no list delivers to: the nearest by path, else the nearest its workers can stand by. */
    private static BlockPos nearest(ServerLevel level, ConcordData data, Settlement s, BlockPos farm) {
        BlockPos nearest = Walking.nearestStockpile(level, data, s, farm);
        if (nearest != null) return nearest;
        Access.Destination d = Jobs.nearestStockpile(level, data, s, farm);
        return d == null ? null : d.key();
    }

    /** Each structure's imports (what it wants, and what could supply it now) and exports (sent today), for the logistics page. */
    private record KnownNodes(List<dev.concord.network.AdminSnapshotPayload.Node> nodes, long at) {
    }

    private static final Map<UUID, KnownNodes> NODES = new HashMap<>();

    public static List<dev.concord.network.AdminSnapshotPayload.Node> nodes(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        KnownNodes k = NODES.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.nodes();
        List<dev.concord.network.AdminSnapshotPayload.Node> out = new ArrayList<>();
        String dim = SettlementService.dimensionId(level);
        long day = day(level);
        List<BlockPos> worked = worked(level, data, s);
        List<BlockPos> all = new ArrayList<>(worked);
        if (level.isLoaded(s.townHall())) all.add(0, s.townHall());
        for (BlockPos c : all) {
            List<dev.concord.network.AdminSnapshotPayload.Want> wants = new ArrayList<>();
            Map<String, Long> seeds = Farms.isFarm(level, c)
                    ? Planting.wanted(level, data, c, new java.util.HashSet<>(Planting.mix(level, data, c).keySet())) : Map.of();
            for (String good : imports(level, data, c)) {
                double amount;
                String unit = "items";
                if (good.equals(FOOD)) {
                    amount = Economy.mealsPerDay(level, data, s);
                    unit = "servings";
                } else if (Workshops.isWorkshop(level, c)) {
                    amount = good.equals(FUEL) ? Workshops.fuelRoom(level, data, c) : Workshops.roomFor(level, c, good);
                } else if (good.equals(FUEL)) {
                    amount = Bakehouses.fuelShort(level, data, c);
                } else if (good.equals(Bakehouses.FLOUR)) {
                    amount = Bakehouses.ovenRoom(level, Bakehouses.stations(level, c));
                } else if (good.equals(Bakehouses.WHEAT)) {
                    amount = Bakehouses.roomFor(level, data, c, net.minecraft.world.item.Items.WHEAT);
                } else {
                    amount = seeds.getOrDefault(good, 0L);
                }
                wants.add(new dev.concord.network.AdminSnapshotPayload.Want(good, amount, unit, suppliers(level, data, s, c, good, worked)));
            }
            List<dev.concord.network.AdminSnapshotPayload.Made> made = new ArrayList<>();
            if (!c.equals(s.townHall())) {
                for (String good : goods(level, data, c)) {
                    made.add(new dev.concord.network.AdminSnapshotPayload.Made(good, data.sentTotal(dim, c, good, day)));
                }
            }
            out.add(new dev.concord.network.AdminSnapshotPayload.Node(c, wants, made));
        }
        NODES.put(s.id(), new KnownNodes(List.copyOf(out), now));
        return out;
    }

    /**
     * What could supply one of a structure's imports now: the stockpiles it takes from whose links
     * give it and that hold some, and the structures carrying it straight there.
     */
    private static List<BlockPos> suppliers(ServerLevel level, ConcordData data, Settlement s, BlockPos structure, String key,
                                            List<BlockPos> worked) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : sourcePlaces(level, data, s, structure)) {
            java.util.Set<String> only = data.draws(dim, structure, c);
            if (only != null && !only.contains(key)) continue;
            Optional<Stockpile> sp = Stockpile.open(level, c);
            if (sp.isEmpty()) continue;
            for (dev.concord.network.StockpileViewPayload.Entry e : sp.get().view().entries()) {
                if (e.count() > 0 && key.equals(importOf(level, data, structure, Planting.id(e.item().getItem())))) {
                    out.add(c);
                    break;
                }
            }
        }
        for (BlockPos w : worked) {
            List<BlockPos> to = listed(level, data, s, w, ConcordData.LINK_TO);
            if (to == null || !to.contains(structure)) continue;
            for (String good : offer(level, data, s, w, structure)) {
                if (key.equals(importOf(level, data, structure, good))) {
                    out.add(w);
                    break;
                }
            }
        }
        return out;
    }

    /** A settlement's links for the logistics page, with what goes along each, worked out at most every five seconds. */
    public static List<LinkView> view(ServerLevel level, ConcordData data, Settlement s) {
        long now = level.getGameTime();
        Known k = VIEWS.get(s.id());
        if (k != null && now >= k.at() && now - k.at() < FRESH) return k.links();
        List<LinkView> out = new ArrayList<>();
        Map<BlockPos, List<dev.concord.network.StockpileViewPayload.Entry>> held = new HashMap<>();
        List<BlockPos> hall = listed(level, data, s, s.townHall(), ConcordData.LINK_FROM);
        List<String> hallImports = imports(level, data, s.townHall());
        for (BlockPos store : hall == null ? nearestByImport(level, data, s, s.townHall()) : hall) {
            out.add(drawn(level, data, s.townHall(), store, hallImports, held));
        }
        List<BlockPos> worked = worked(level, data, s);
        for (BlockPos farm : worked) {
            List<BlockPos> to = deliveries(level, data, s, farm);
            if (to == null) {
                BlockPos nearest = nearest(level, data, s, farm);
                to = nearest == null ? List.of() : List.of(nearest);
            }
            BlockPos at = Walking.standNear(level, farm);
            List<BlockPos> order = deliveryOrder(level, data, s, farm, farm);
            List<String> goods = goods(level, data, farm);
            for (BlockPos store : to) {
                out.add(new LinkView(farm, store, true, Walking.length(level, at, store), List.of(), carriedLines(level, data, s, farm, store, goods, order)));
            }
            List<BlockPos> from = listed(level, data, s, farm, ConcordData.LINK_FROM);
            List<String> imports = imports(level, data, farm);
            for (BlockPos store : from == null ? nearestByImport(level, data, s, farm) : from) {
                out.add(drawn(level, data, farm, store, imports, held));
            }
        }
        VIEWS.put(s.id(), new Known(List.copyOf(out), now));
        return out;
    }

    /** Each good a structure sends to a stockpile by its rules: the rule there and how many have gone there today. */
    private static List<dev.concord.network.AdminSnapshotPayload.LinkLine> carriedLines(ServerLevel level, ConcordData data, Settlement s,
                                                                                        BlockPos farm, BlockPos store, List<String> goods,
                                                                                        List<BlockPos> order) {
        String dim = SettlementService.dimensionId(level), to = id(store);
        long day = day(level);
        List<dev.concord.network.AdminSnapshotPayload.LinkLine> out = new ArrayList<>();
        for (String good : goods) {
            for (Distribution.Rule r : rules(level, data, s, farm, good, order)) {
                if (!r.to().equals(to)) continue;
                long sent = data.sentOn(dim, farm, good, to, day);
                out.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(good, r.kind().name(), r.value(), sent));
                break;
            }
        }
        return out;
    }

    /** How many of the food items shown under a draw link's food line. */
    private static final int LARGEST = 3;

    /** A draw link: the imports it gives (all of them: no goods named) and how much of each the stockpile holds. */
    private static LinkView drawn(ServerLevel level, ConcordData data, BlockPos structure, BlockPos store, List<String> imports,
                                  Map<BlockPos, List<dev.concord.network.StockpileViewPayload.Entry>> held) {
        java.util.Set<String> given = data.draws(SettlementService.dimensionId(level), structure, store);
        List<String> only = new ArrayList<>();
        for (String good : imports) if (given == null || given.contains(good)) only.add(good);
        List<dev.concord.network.StockpileViewPayload.Entry> there = held.computeIfAbsent(store,
                c -> Stockpile.open(level, c).map(sp -> sp.view().entries()).orElse(List.of()));
        List<dev.concord.network.AdminSnapshotPayload.LinkLine> lines = new ArrayList<>();
        for (String good : only) {
            if (good.equals(FUEL)) {
                java.util.Set<String> allowed = Bakehouses.fuels(level, data, structure);
                int before = lines.size();
                for (dev.concord.network.StockpileViewPayload.Entry e : there) {
                    String item = Planting.id(e.item().getItem());
                    if (e.count() > 0 && allowed.contains(item)) lines.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(item, "HELD", 0, e.count()));
                }
                if (lines.size() == before) lines.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(FUEL, "HELD", 0, 0));
            } else if (good.equals(FOOD)) {
                List<dev.concord.network.StockpileViewPayload.Entry> food = new ArrayList<>();
                long total = 0;
                for (dev.concord.network.StockpileViewPayload.Entry e : there) {
                    if (e.count() > 0 && Meals.points(level, e.item()) > 0) {
                        food.add(e);
                        total += e.count();
                    }
                }
                lines.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(FOOD, "HELD", 0, total));
                food.sort(Comparator.comparingLong(dev.concord.network.StockpileViewPayload.Entry::count).reversed());
                for (dev.concord.network.StockpileViewPayload.Entry e : food.subList(0, Math.min(LARGEST, food.size()))) {
                    lines.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(Planting.id(e.item().getItem()), "PART", 0, e.count()));
                }
            } else {
                long n = 0;
                for (dev.concord.network.StockpileViewPayload.Entry e : there) if (Planting.id(e.item().getItem()).equals(good)) n += e.count();
                lines.add(new dev.concord.network.AdminSnapshotPayload.LinkLine(good, "HELD", 0, n));
            }
        }
        return new LinkView(store, structure, false, Double.NaN, only.size() == imports.size() ? List.of() : List.copyOf(only), lines);
    }

    /**
     * A link drawn or removed on the logistics page. The first change to a side of a structure
     * turns what it was doing anyway into its list, so removing one link leaves the others.
     */
    public static void act(ServerPlayer player, LinkPayload p) {
        if (!(player.level() instanceof ServerLevel level) || !level.isLoaded(p.structure()) || !level.isLoaded(p.stockpile())) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(p.structure()));
        if (owner.isEmpty() || !SettlementService.canBuild(player, data, owner.get()) || !unlocked(data, owner.get())) return;
        Settlement s = owner.get();
        // A worked structure (a farm, a bakehouse) takes from stockpiles and carries to them; the Town Hall only takes.
        boolean farm = isWorked(level, p.structure());
        if (!farm && !p.structure().equals(s.townHall())) return;
        boolean deliver = p.action().equals("deliver") || p.action().equals("undeliver");
        boolean add = p.action().equals("deliver") || p.action().equals("draw");
        if (!add && !p.action().equals("undeliver") && !p.action().equals("undraw")) return;
        if (deliver && !farm) return;
        // The far end is a stockpile, or (carrying only) a structure that takes some of what this one makes.
        List<String> offered = deliver ? offer(level, data, s, p.structure(), p.stockpile()) : List.of();
        boolean toStructure = deliver && holds(level, p.stockpile());
        if (toStructure ? add && offered.isEmpty() : !storeOf(level, data, s, dim, p.stockpile())) return;
        int side = deliver ? ConcordData.LINK_TO : ConcordData.LINK_FROM;
        List<BlockPos> list = data.links(dim, p.structure(), side);
        if (list == null) {
            list = new ArrayList<>();
            if (deliver) {
                BlockPos nearest = nearest(level, data, s, p.structure());
                if (nearest != null) list.add(nearest);
            } else {
                list.addAll(nearestByImport(level, data, s, p.structure())); // what the page showed it drawing from
            }
        }
        if (deliver && add) {
            String store = id(p.stockpile());
            List<BlockPos> before = new ArrayList<>(list);
            before.remove(p.stockpile());
            Map<String, List<Distribution.Rule>> own = data.rulesOf(dim, p.structure());
            for (String good : goods(level, data, p.structure())) {
                List<Distribution.Rule> mine = own.get(good);
                boolean goes = toStructure ? offered.contains(good) : true;
                if (goes && (p.goods().isEmpty() || p.goods().contains(good))) {
                    // A good on the default list gets the new stockpile with it; one with its own has it added at the end,
                    // or a structure, asking for what it has room for, straight after the structure itself.
                    if (mine != null && !toStructure) data.setRules(dim, p.structure(), good, dev.concord.sim.logistics.Rules.add(mine, store));
                    else if (mine != null && !dev.concord.sim.logistics.Rules.has(mine, store)) {
                        List<Distribution.Rule> next = new ArrayList<>(mine);
                        int at = !next.isEmpty() && next.get(0).to().equals(SELF) ? 1 : 0;
                        next.add(at, new Distribution.Rule(store, Distribution.Kind.MAX, 0));
                        data.setRules(dim, p.structure(), good, List.copyOf(next));
                    }
                } else if (mine == null && (goes || !toStructure)) {
                    // Not for this good: its list is fixed as it stood, before the stockpile joins the default.
                    data.setRules(dim, p.structure(), good, defaults(level, data, wantsOwn(level, data, s, p.structure(), good), good, before));
                }
            }
        }
        if (!deliver) {
            // A draw gives the imports picked; every one of them, or none picked, is everything.
            List<String> imports = imports(level, data, p.structure());
            java.util.Set<String> only = new java.util.TreeSet<>();
            for (String good : p.goods()) if (imports.contains(good)) only.add(good);
            boolean all = !add || only.isEmpty() || only.size() == imports.size();
            data.setDraws(dim, p.structure(), p.stockpile(), all ? null : only);
        }
        list.remove(p.stockpile());
        if (add) list.add(p.stockpile().immutable());
        data.setLinks(dim, p.structure(), side, list);
        if (deliver) {
            // A rule only sends to a stockpile the farm delivers to: the others go from its lists.
            java.util.Set<String> linked = new java.util.HashSet<>();
            linked.add(SELF);
            for (BlockPos c : list) linked.add(id(c));
            new HashMap<>(data.rulesOf(dim, p.structure())).forEach((good, mine) -> {
                List<Distribution.Rule> kept = dev.concord.sim.logistics.Rules.keep(mine, linked);
                if (kept != mine) data.setRules(dim, p.structure(), good, kept);
            });
        }
        VIEWS.remove(s.id());
        NODES.remove(s.id());
        Economy.forgetPantry(s);
    }
}
