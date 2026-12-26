package dev.concord.settlement;

import dev.concord.block.ShaftFurnaceBlockEntity;
import dev.concord.block.TuyereBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Kiln;
import dev.concord.sim.Professions;
import dev.concord.sim.Smelting;
import dev.concord.sim.Techs;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shaft furnaces in the world (the owner's design, 2026-12-22; the rules are sim/Smelting's, the
 * smelt a heat body: ShaftFurnaceBlockEntity): a top on a shaft one block across walled in masonry
 * (the flood is a kiln's: Kiln.scan), a flue over it, a tuyere at the foot of its wall. Charged with
 * ore and charcoal through its top, lit, it smelts; done, it's tapped at its tuyere for its copper
 * and slag, and charged again. Its smelter does each of those, and works a blower at its tuyere by
 * hand while it burns if one stands there.
 */
public final class Smelters {
    private Smelters() {
    }

    public static final String COPPER = "minecraft:copper_ingot", SLAG = "concord:slag", CHARCOAL = "minecraft:charcoal";
    /** What it smelts, each metal's richest first. */
    public static final List<String> ORES = Smelting.ORES.stream().map(Smelting.Ore::id).toList();
    /** Copper's ores, and tin's (charged with copper's for bronze, never by themselves: sim/Alloys). */
    private static final List<String> COPPER_ORES = Smelting.ores(dev.concord.sim.Alloys.COPPER).stream().map(Smelting.Ore::id).toList(),
            TIN_ORES = Smelting.ores(dev.concord.sim.Alloys.TIN).stream().map(Smelting.Ore::id).toList(),
            IRON_ORES = Smelting.ores(dev.concord.sim.Alloys.IRON).stream().map(Smelting.Ore::id).toList();

    /**
     * The ores its smelter charges it with now (tin's go with copper's: fill): what's in it already is
     * added to; empty, whichever of copper's and iron's its stockpiles have more of, so one furnace
     * drawing both gets through both. To keep it to one, don't let it draw the other (Logistics).
     */
    private static List<String> charging(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k != null && k.ore() > 0) return k.takes(IRON_ORES.get(0)) ? IRON_ORES : COPPER_ORES;
        return count(level, data, s, top, IRON_ORES) > count(level, data, s, top, COPPER_ORES) ? IRON_ORES : COPPER_ORES;
    }

    private static long count(ServerLevel level, ConcordData data, Settlement s, BlockPos top, List<String> ores) {
        long n = 0;
        for (long c : stocked(level, data, s, top, ores).values()) n += c;
        return n;
    }

    /** The richest of some ores its stockpiles hold, or null. */
    private static Smelting.Ore richest(ServerLevel level, ConcordData data, Settlement s, BlockPos top, List<String> ores) {
        Map<String, Long> stock = stocked(level, data, s, top, ores);
        for (String id : ores) if (stock.getOrDefault(id, 0L) > 0) return Smelting.ore(id);
        return null;
    }

    /**
     * Tin ore still to go into a charge for it to tap as bronze (items): none with no tin ore to be
     * had, or no copper ore to go with it (tin smelted alone couldn't be alloyed afterwards).
     */
    private static int tinWanted(ServerLevel level, ConcordData data, Settlement s, BlockPos top, ShaftFurnaceBlockEntity k) {
        Smelting.Ore tin = richest(level, data, s, top, TIN_ORES);
        if (tin == null) return 0;
        Smelting.Ore copper = richest(level, data, s, top, COPPER_ORES);
        int in = 0;
        for (Map.Entry<String, Integer> e : k.ores().entrySet()) {
            if (TIN_ORES.contains(e.getKey())) in += e.getValue();
            else if (copper == null) copper = Smelting.ore(e.getKey());
        }
        if (copper == null) return 0;
        return Math.max(0, dev.concord.sim.Alloys.added(dev.concord.sim.Alloys.BRONZE, k.holds(), copper.copper(), tin.copper()) - in);
    }

    public static boolean isFurnace(Level level, BlockPos pos) {
        return StructureKinds.at(level, pos) == StructureKinds.FURNACE;
    }

    /** A settlement's furnaces, in a set order. */
    public static List<BlockPos> furnacesOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.FURNACE);
    }

    /** The furnace a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isFurnace(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isFurnace(level, p)) return p;
        return null;
    }

    public static Smelting.Setting setting(ServerLevel level, BlockPos top) {
        return ConcordData.get(level.getServer()).smelter(SettlementService.dimensionId(level), top);
    }

    public static ShaftFurnaceBlockEntity entity(Level level, BlockPos top) {
        return level.isLoaded(top) && level.getBlockEntity(top) instanceof ShaftFurnaceBlockEntity k ? k : null;
    }

    /** Ore, or anything that burns: what's used on its top to charge it. */
    public static boolean charges(ItemStack stack) {
        return !stack.isEmpty() && (ORES.contains(Planting.id(stack.getItem())) || Fuels.burn(stack.getItem()) > 0);
    }

    // ---- the shaft as it stands ----

    /** What a cell is to a furnace (as Kilns.cell; a tuyere facing out its VENT; nothing's stacked in it, so only air is inside). */
    private static Kiln.Cell cell(ServerLevel level, BlockPos at, int side, List<BlockPos> tuyeres) {
        if (!level.isLoaded(at)) return null;
        BlockState st = level.getBlockState(at);
        if (st.isAir()) return Kiln.Cell.OPEN;
        if (st.getBlock() instanceof TuyereBlock) {
            if (st.getValue(TuyereBlock.FACING) != Direction.from3DDataValue(side)) return Kiln.Cell.WALL;
            if (!tuyeres.contains(at)) tuyeres.add(at.immutable());
            return Kiln.Cell.VENT;
        }
        if (!st.getFluidState().isEmpty() || !st.isCollisionShapeFullBlock(level, at)) return Kiln.Cell.LEAK;
        if (st.isFlammable(level, at, Direction.from3DDataValue(side).getOpposite())) return Kiln.Cell.LEAK;
        // Its walls are masonry, as a kiln's; its floor is whatever ground it stands on.
        if (Direction.from3DDataValue(side) != Direction.DOWN && !st.is(Kilns.MASONRY)) return Kiln.Cell.LEAK;
        return Kiln.Cell.WALL;
    }

    private record Seen(Kiln.Scan scan, List<BlockPos> tuyeres) {
    }

    private static final dev.concord.sim.Timed<Seen> SCANS = new dev.concord.sim.Timed<>(40);
    private static final Kiln.Scan NONE = new Kiln.Scan(List.of(), List.of(), List.of(), List.of(), 0, 0, false);

    private static Seen seen(ServerLevel level, BlockPos top) {
        return SCANS.get(SettlementService.dimensionId(level), top.asLong(), level.getGameTime(), was -> {
            List<BlockPos> tuyeres = new ArrayList<>();
            Kiln.Scan scan = Kiln.scan((dx, dy, dz, side) -> cell(level, top.offset(dx, dy, dz), side, tuyeres));
            if (scan != null) return new Seen(scan, List.copyOf(tuyeres));
            return was != null ? was : new Seen(NONE, List.of());
        });
    }

    /** The shaft under the top, looked at every two seconds at most (or after a block in it or its walls changed). */
    public static Kiln.Scan scan(ServerLevel level, BlockPos top) {
        return seen(level, top).scan();
    }

    /** Its tuyeres (facing out of the shaft). */
    public static List<BlockPos> tuyeres(ServerLevel level, BlockPos top) {
        return seen(level, top).tuyeres();
    }

    /** Whether what's under a top is a shaft: one block across, straight down, LOWEST to HIGHEST cells. */
    public static boolean shaft(Kiln.Scan scan) {
        if (scan.tooBig() || scan.cells() < Smelting.LOWEST || scan.cells() > Smelting.HIGHEST) return false;
        for (int[] c : scan.open()) if (c[0] != 0 || c[2] != 0) return false;
        return true;
    }

    public static void forget(Level level, BlockPos top) {
        SCANS.forget(SettlementService.dimensionId(level), top.asLong());
    }

    /** A block changed: any furnace near enough to have it in its shaft or walls looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Kiln.REACH + 1;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos c = BlockPos.of(p);
            return Math.abs(c.getX() - pos.getX()) <= r && Math.abs(c.getZ() - pos.getZ()) <= r
                    && pos.getY() <= c.getY() && pos.getY() >= c.getY() - Kiln.DEEP - 1;
        });
    }

    // ---- its charge ----

    /** Fuel (items) so much ore takes, as it's set. */
    public static int fuelFor(ServerLevel level, BlockPos top, int ore) {
        return (int) Math.ceil(ore * setting(level, top).fuel());
    }

    /** What it may burn that would go in now (item ids, in order): anything allowed, or, while what's in it wouldn't catch, what lights from cold. */
    private static List<String> burns(ServerLevel level, ConcordData data, BlockPos top) {
        List<String> all = new ArrayList<>(Fuels.allowed(level, data, top));
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null || !k.catches()) all.removeIf(id -> !Fuels.kindles(id));
        return all;
    }

    /** Ore and fuel it's short of a full charge by, while it isn't lit: {ore, fuel}; kindling, if it's full of what won't catch. */
    public static int[] shortOf(ServerLevel level, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null || k.burn().phase == Smelting.Phase.BURNING || k.burn().phase == Smelting.Phase.DONE) return new int[]{0, 0};
        int holds = k.holds();
        int fuel = Math.max(0, fuelFor(level, top, holds) - k.fuel());
        return new int[]{Math.max(0, holds - k.ore()), fuel == 0 && k.fuel() > 0 && !k.catches() ? TarStills.KINDLING : fuel};
    }

    /** What its stockpiles have of some goods now, item id to count. */
    private static Map<String, Long> stocked(ServerLevel level, ConcordData data, Settlement s, BlockPos top, List<String> kinds) {
        return Charge.stocked(level, data, s, top, kinds);
    }

    /** Whether the stockpiles it draws from hold any ore, and any fuel it would take now. */
    public static boolean[] inStock(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        // Copper's ore or iron's, whichever it's on: tin's is only charged along with copper's.
        return new boolean[]{!stocked(level, data, s, top, charging(level, data, s, top)).isEmpty(), !stocked(level, data, s, top, burns(level, data, top)).isEmpty()};
    }

    /**
     * Whether it holds enough to be worth lighting: a full charge of ore, or half of one with no more
     * to be had (or however little, if ore it can't take along with that is waiting its turn); and
     * fuel for what it holds, that will catch.
     */
    public static boolean charged(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null || k.ore() <= 0) return false;
        int holds = k.holds();
        if (k.fuel() < fuelFor(level, top, k.ore()) || !k.catches()) return false;
        if (k.ore() >= holds) return true;
        if (inStock(level, data, s, top)[0]) return false;
        List<String> other = charging(level, data, s, top) == IRON_ORES ? COPPER_ORES : IRON_ORES;
        return k.ore() * 2 >= holds || !stocked(level, data, s, top, other).isEmpty();
    }

    /** Takes up to so many of some goods from the stockpiles it draws from, the first kind first: what was got, by kind. */
    private static Map<String, Integer> fetch(ServerLevel level, ConcordData data, Settlement s, BlockPos top, List<String> kinds, int want) {
        Map<String, Integer> got = new LinkedHashMap<>();
        int left = want;
        for (String kind : kinds) {
            Item item = Planting.item(kind);
            if (item == null) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, top, kind)) {
                if (left <= 0) break;
                ItemStack taken = sp.extract(new ItemStack(item), left);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                got.merge(kind, taken.getCount(), Integer::sum);
                left -= taken.getCount();
            }
        }
        return got;
    }

    /** A load at a time, a smelter's: how much goes in at one go. */
    private static final int LOAD = 16;

    /** Charges it from the stockpiles, a load of ore or of fuel: false if there's none to be had. */
    public static boolean fill(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null) return false;
        int[] shortOf = shortOf(level, top);
        if (shortOf[0] > 0) {
            // Tin ore first, as much as makes the charge bronze; the rest copper's, room kept for the tin still to come.
            List<String> ores = charging(level, data, s, top);
            int still = ores == IRON_ORES ? 0 : tinWanted(level, data, s, top, k);
            int load = Math.min(LOAD, shortOf[0]), tin = Math.min(load, still);
            Map<String, Integer> got = new LinkedHashMap<>();
            if (tin > 0) got.putAll(fetch(level, data, s, top, TIN_ORES, tin));
            int had = got.values().stream().mapToInt(Integer::intValue).sum();
            int rest = Math.min(load - had, shortOf[0] - still);
            if (rest > 0) got.putAll(fetch(level, data, s, top, ores, rest));
            got.forEach(k::addOre);
            if (!got.isEmpty()) return true;
        }
        // Fuel for what's in it, once no more ore's to come: never a full charge's for half a charge.
        int want = Math.min(LOAD, fuelFor(level, top, shortOf[0] > 0 ? k.ore() : k.holds()) - k.fuel());
        if (!k.catches()) {
            // Kindling first: only a little, if what it would rather burn won't light from cold (coke).
            Map<String, Long> stock = stocked(level, data, s, top, new ArrayList<>(Fuels.allowed(level, data, top)));
            String first = Fuels.allowed(level, data, top).stream().filter(stock::containsKey).findFirst().orElse(null);
            if (want <= 0) want = TarStills.KINDLING;
            else if (first != null && !Fuels.kindles(first)) want = Math.min(want, TarStills.KINDLING);
        }
        if (want <= 0) return false;
        Map<String, Integer> got = fetch(level, data, s, top, burns(level, data, top), want);
        got.forEach((id, n) -> k.addFuel(id, n, Integer.MAX_VALUE));
        return !got.isEmpty();
    }

    /** Ore or fuel used on its top by hand: what's said about it. */
    public static Component chargeByHand(ServerLevel level, BlockPos top, ItemStack stack, boolean creative) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null) return Component.translatable("concord.furnace.state.no_shaft");
        Smelting.Phase phase = k.burn().phase;
        if (phase == Smelting.Phase.BURNING || phase == Smelting.Phase.DONE) {
            return Component.translatable("concord.furnace.state." + (phase == Smelting.Phase.DONE ? "to_tap" : "lit"));
        }
        if (k.holds() <= 0) return Component.translatable("concord.furnace.state.no_shaft");
        String id = Planting.id(stack.getItem());
        boolean ore = ORES.contains(id);
        if (ore && !k.takes(id)) return Component.translatable("concord.furnace.apart");
        int in = ore ? k.addOre(id, stack.getCount()) : k.addFuel(id, stack.getCount(), (int) Math.ceil(k.holds() * Smelting.MOST));
        if (in > 0 && !creative) stack.shrink(in);
        return Component.translatable("concord.furnace.charge", k.ore(), k.holds(), k.fuel());
    }

    /** What it's charged with and hasn't lit, as items: dropped when its top's broken. */
    public static List<ItemStack> held(ServerLevel level, BlockPos top) {
        List<ItemStack> out = new ArrayList<>();
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null) return out;
        k.ores().forEach((id, n) -> stacks(out, Planting.item(id), n));
        k.fuels().forEach((id, n) -> stacks(out, Planting.item(id), n));
        return out;
    }

    private static void stacks(List<ItemStack> out, Item item, int count) {
        if (item == null) return;
        for (int left = count; left > 0; left -= 64) out.add(new ItemStack(item, Math.min(64, left)));
    }

    // ---- what it's doing ----

    /**
     * Where a furnace is, as the last part of a lang key: catching (lit, not yet hot enough to smelt),
     * smelting; to_tap (done); or, not lit, no_shaft (nothing that's a shaft under it), open (a leak),
     * no_tuyere, no_flue, capped, charging (short of a charge), out (gone out), ready.
     */
    public static String state(ServerLevel level, ConcordData data, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null) return "no_shaft";
        Smelting.Burn b = k.burn();
        if (b.phase == Smelting.Phase.BURNING) return k.temperature() >= Smelting.FROM ? "smelting" : "catching";
        if (b.phase == Smelting.Phase.DONE) return "to_tap";
        String built = built(level, top, k);
        if (built != null) return built;
        if (b.phase == Smelting.Phase.OUT) return "out";
        int[] shortOf = shortOf(level, top);
        return shortOf[0] > 0 || shortOf[1] > 0 ? "charging" : "ready";
    }

    /** What's wrong with how it's built, or null. */
    private static String built(ServerLevel level, BlockPos top, ShaftFurnaceBlockEntity k) {
        Kiln.Scan s = scan(level, top);
        if (!s.leaks().isEmpty() && s.cells() <= Smelting.HIGHEST) return "open";
        if (!shaft(s)) return "no_shaft";
        if (s.vents() <= 0) return "no_tuyere";
        if (!k.flued()) return "no_flue";
        if (!k.outlet()) return "capped";
        return null;
    }

    /**
     * Lights a furnace: why it can't be (a state above), or null once it's lit. By hand it takes
     * whatever's in it; its smelter waits for a charge worth lighting (charged).
     */
    public static String light(ServerLevel level, ConcordData data, BlockPos top, boolean byHand) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null || !isFurnace(level, top)) return "no_shaft";
        forget(level, top);
        String st = state(level, data, top);
        if (st.equals("smelting") || st.equals("catching")) return "lit";
        if (!st.equals("ready") && !st.equals("out") && !st.equals("charging")) return st;
        if (k.burn().phase != Smelting.Phase.OUT) {
            if (k.ore() <= 0) return "no_ore";
            if (k.fuel() <= 0) return "no_fuel";
            if (!k.catches()) return "wont_catch";
            if (!byHand && st.equals("charging")) {
                Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(top));
                if (s.isEmpty() || !charged(level, data, s.get(), top)) return "charging";
            }
        }
        k.lit();
        return null;
    }

    /** From a settlement's pass: a gap in a lit furnace's walls puts it out. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        for (BlockPos top : furnacesOf(level, data, s)) {
            ShaftFurnaceBlockEntity k = entity(level, top);
            if (k == null) continue;
            if (k.burn().phase == Smelting.Phase.BURNING && (!scan(level, top).leaks().isEmpty() || !shaft(scan(level, top)))) {
                k.burn().out();
                k.setChanged();
            }
        }
    }

    /** Its smelter keeps at its blowers for so long. */
    public static void watch(ServerLevel level, BlockPos top, double ticks) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k != null) k.tend((long) Math.ceil(ticks) + 40);
    }

    /** Tapped: its copper and slag, counted as made. Empty if it isn't done. */
    public static List<ItemStack> tap(ServerLevel level, Settlement s, BlockPos top) {
        List<ItemStack> out = new ArrayList<>();
        ShaftFurnaceBlockEntity k = entity(level, top);
        if (k == null || k.burn().phase != Smelting.Phase.DONE) return out;
        ShaftFurnaceBlockEntity.Tapped got = k.tap();
        k.spent().forEach((item, n) -> {
            if (s != null) Economy.used(level.getServer(), s, top, item, n);
        });
        // The smelter's hours go on the metal: slag is what's left over.
        got.ingots().forEach((ingot, n) -> {
            if (s != null) Economy.made(level.getServer(), s, top, ingot, n, n * Smelting.INGOT_KG);
            stacks(out, Planting.item(ingot), n);
        });
        stacks(out, Planting.item(SLAG), got.slag());
        return out;
    }

    /** An empty hand at a tuyere: its furnace tapped into the player's hands. Why not (a lang key's last part), or null. */
    public static String tapByHand(ServerLevel level, BlockPos tuyere, net.minecraft.world.entity.player.Player player) {
        ShaftFurnaceBlockEntity k = TuyereBlock.furnace(level, tuyere);
        if (k == null) return "no_furnace";
        if (k.burn().phase == Smelting.Phase.BURNING) return "smelting";
        if (k.burn().phase != Smelting.Phase.DONE) return "empty";
        tapInto(level, k, player, tuyere);
        return null;
    }

    /** A furnace that's done, tapped into a player's hands (what doesn't fit, at their feet), heard at a place: its tuyere, or its top from its screen. */
    private static void tapInto(ServerLevel level, ShaftFurnaceBlockEntity k, net.minecraft.world.entity.player.Player player, BlockPos heard) {
        if (k.burn().phase != Smelting.Phase.DONE) return;
        Optional<Settlement> s = ConcordData.get(level.getServer()).claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(k.getBlockPos()));
        for (ItemStack it : tap(level, s.orElse(null), k.getBlockPos())) if (!player.getInventory().add(it)) player.drop(it, false);
        level.playSound(null, heard, net.minecraft.sounds.SoundEvents.LAVA_EXTINGUISH, net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 0.8f);
    }

    // ---- its people and its place ----

    /** How near a smelter comes to the top: anywhere round the shaft, down to its floor. */
    public static final double REACH = Smelting.HIGHEST + 5.5;

    /** Where a smelter stands to work it: round the shaft from its foot to its top, nearest its tuyeres first. */
    public static Access.Destination destination(ServerLevel level, BlockPos top) {
        List<BlockPos> spots = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = -Smelting.HIGHEST - 1; dy <= 1; dy++) {
                    BlockPos c = top.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        List<BlockPos> tuyeres = tuyeres(level, top);
        BlockPos by = tuyeres.isEmpty() ? top : tuyeres.get(0);
        spots.sort(Comparator.comparingDouble(c -> c.distSqr(by)));
        if (spots.size() > 32) spots = new ArrayList<>(spots.subList(0, 32));
        return spots.isEmpty() ? null : new Access.Destination(top.immutable(), List.of(top.immutable()), List.copyOf(spots));
    }

    public static Optional<String> problem(ServerLevel level, ConcordData data, BlockPos top) {
        String st = state(level, data, top);
        return st.equals("open") || st.equals("no_shaft") || st.equals("no_tuyere") || st.equals("no_flue") || st.equals("capped") ? Optional.of(st) : Optional.empty();
    }

    public static String status(ServerLevel level, VillagerRecord v, BlockPos top) {
        if (!top.equals(Shifts.workingAt(level, v))) return "concord.smelter.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.smelter." + (s == null ? "waiting" : s);
    }

    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos top) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        return new dev.concord.network.StaffView.Worker(v.name(),
                Techs.skill(v.worked(Professions.SMELTER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, top), new dev.concord.network.FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held));
    }

    /** The fuel to an ore and "keep it going" from its screen (by someone who may build there, standing near). */
    public static void act(net.minecraft.server.level.ServerPlayer player, dev.concord.network.SmelterPayload p) {
        if (!(player.level() instanceof ServerLevel level) || !isFurnace(level, p.top()) || player.distanceToSqr(p.top().getCenter()) > 16 * 16) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        Optional<Settlement> s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.top()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        ShaftFurnaceBlockEntity k = entity(level, p.top());
        if (!p.tap()) data.setSmelter(dim, p.top(), data.smelter(dim, p.top()).with(p.fuel()).going(p.keepGoing()));
        else if (k != null) tapInto(level, k, player, p.top());
        sendView(player, level, p.top(), true);
    }

    /** Sends the furnace screen's data; quiet (a refresh of an open screen) skips the messages. */
    public static void sendView(net.minecraft.server.level.ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!isFurnace(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), net.minecraft.world.level.ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.furnace.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp, view(sl, data, s.get(), pos));
    }

    public static dev.concord.network.SmelterViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos top) {
        ShaftFurnaceBlockEntity k = entity(level, top);
        Smelting.Burn b = k == null ? new Smelting.Burn() : k.burn();
        Kiln.Scan scan = scan(level, top);
        Smelting.Setting set = setting(level, top);
        boolean lit = b.phase != Smelting.Phase.UNLIT;
        double t = k == null ? Double.NaN : k.temperature(), w = k == null ? Double.NaN : k.walls();
        int ore = k == null ? 0 : lit ? (int) Math.round(b.ore0 / Smelting.ORE_KG) : k.ore();
        int fuel = k == null ? 0 : lit ? b.unburnt() : k.fuel();
        // Lit: what tapping it now would give. Charged: what it would give where a shaft on its own draught settles, or where it is if that's hotter.
        Map<String, Integer> ingots = new LinkedHashMap<>();
        int slagExpected = 0;
        if (k != null && lit) {
            ingots.putAll(k.tapped().ingots());
            slagExpected = k.tapped().slag();
        } else if (k != null) {
            Map<String, Double> metals = new LinkedHashMap<>();
            double slag = 0;
            for (Map.Entry<String, Integer> e : k.ores().entrySet()) {
                Smelting.Ore o = Smelting.ore(e.getKey());
                if (o == null) continue;
                double[] g = Smelting.gives(o, e.getValue() * Smelting.ORE_KG, Math.max(Smelting.onDraught(k.parts().values()), t));
                metals.merge(o.metal(), g[0], Double::sum);
                slag += g[1];
            }
            dev.concord.sim.Alloys.cast(metals).forEach((ingot, kg) -> {
                int n = (int) Math.floor(kg / Smelting.INGOT_KG);
                if (n > 0) ingots.put(ingot, n);
            });
            slagExpected = (int) Math.floor(slag / Smelting.SLAG_KG);
        }
        List<BlockPos> leaks = new ArrayList<>();
        for (int[] o : scan.leaks()) leaks.add(top.offset(o[0], o[1], o[2]));
        boolean[] blowers = k == null ? new boolean[]{false, false} : k.blowers();
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(top)) workers.add(worker(level, v, top));
        float[][] h = k == null ? new float[4][0] : k.history();
        List<dev.concord.network.HeatReadingPayload.Series> chart = List.of(
                dev.concord.heat.Heat.line("beehive_inside", 0xFFE8742A, "°C", h[0], h[1]),
                dev.concord.heat.Heat.line("beehive_walls", 0xFFC9A26B, "°C", h[0], h[2]),
                dev.concord.heat.Heat.line("beehive_air", 0xFF7FB0E0, "g/s", h[0], h[3]));
        return new dev.concord.network.SmelterViewPayload(top, Naming.place(level, top), new dev.concord.network.SmelterViewPayload.Body(
                new dev.concord.network.SmelterViewPayload.Smelt(state(level, data, top), (float) b.progress(), (float) (t - 273.15), (float) (w - 273.15)),
                new dev.concord.network.SmelterViewPayload.Charge(ore, k == null ? 0 : k.holds(), fuel, ingots, slagExpected, leaks),
                new dev.concord.network.SmelterViewPayload.Air(scan.vents(), blowers[1] ? "shaft" : blowers[0] ? "hand" : "plain",
                        k != null && k.outlet(), k == null ? 0 : (float) (k.air() * 1000), k == null || !k.outlet() ? Float.NaN : (float) k.draught()),
                new dev.concord.network.SmelterViewPayload.Set((float) set.fuel(), set.keepGoing()),
                new dev.concord.network.StaffView.Staff(workers, 1)), Logistics.sharing(level, data, s, top), chart,
                Groups.members(level, data, s, top, Groups.FUEL));
    }

    /** What a furnace takes in and gives out (settlement/Freight). */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public List<String> imports(ServerLevel level, ConcordData data, BlockPos at) {
            List<String> out = new ArrayList<>(ORES);
            out.add(Logistics.FUEL);
            return out;
        }

        @Override
        public List<String> fuels() {
            return List.of(CHARCOAL);
        }

        /** All it can give: copper, bronze and tin once tin ore's charged, and iron's blooms. */
        private List<String> ingots() {
            return dev.concord.sim.Alloys.ingots();
        }

        @Override
        public List<String> goods(ServerLevel level, ConcordData data, BlockPos at) {
            java.util.Set<String> out = new java.util.LinkedHashSet<>(Charge.goods(level, data, at, COPPER));
            out.addAll(ingots());
            out.add(SLAG);
            return new ArrayList<>(out);
        }

        /** What's in it comes out as; empty, what it would be charged with next. */
        @Override
        public List<String> sending(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
            ShaftFurnaceBlockEntity k = entity(level, at);
            java.util.Set<String> out = new java.util.LinkedHashSet<>();
            if (k != null) out.addAll(k.tapped().ingots().keySet());
            if (out.isEmpty()) {
                Map<String, Double> metals = new LinkedHashMap<>();
                if (k != null) k.ores().forEach((ore, n) -> {
                    Smelting.Ore o = Smelting.ore(ore);
                    if (o != null) metals.merge(o.metal(), (double) n, Double::sum);
                });
                Smelting.Ore next = metals.isEmpty() ? richest(level, data, s, at, charging(level, data, s, at)) : null;
                if (next != null) metals.put(next.metal(), 1.0);
                out.addAll(dev.concord.sim.Alloys.cast(metals).keySet());
            }
            if (!out.isEmpty()) out.add(SLAG);
            return new ArrayList<>(out);
        }

        @Override
        public Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
            int[] shortOf = shortOf(level, at);
            String ore = charging(level, data, s, at) == IRON_ORES ? Smelting.HEMATITE.id() : Smelting.MALACHITE.id();
            return Map.of(ore, (double) shortOf[0], Logistics.FUEL, (double) shortOf[1]);
        }
    };
}
