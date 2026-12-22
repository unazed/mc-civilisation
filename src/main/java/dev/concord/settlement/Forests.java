package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.ConcordRegistry;
import dev.concord.block.CoppiceStoolBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.ForestViewPayload;
import dev.concord.network.StaffView;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import dev.concord.sim.CropMix;
import dev.concord.sim.Forestry;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Forester's lodges in the world (the rules are sim.Forestry's). Open-air, like a farm: its range is
 * a farm's, clipped to its claim, and its working space is the ground marked with the marking tool.
 * A stand is marked ground on the lodge's grid whose top is clear, holding a sapling, a stool or a
 * tree; every stand must be walkable-to from the top of the lodge. Its species mix (sapling id to
 * percent) is kept as a farm's crop mix is, and its coppiced species as its own setting.
 *
 * <p>Foresters plant empty stands from the mix (their own saplings first where structures supply
 * themselves, else the stockpiles'), fell grown trees whole (the trunk, and the leaves that are its
 * own rather than a neighbour's, which give saplings back), cut ready stools back, and tend their
 * share of the stands (extra random ticks for saplings and stools, as tending crops).
 */
public final class Forests {
    private Forests() {
    }

    private static final Random RANDOM = new Random();
    /** How long a lodge's reach check is trusted (5 min), as a farm's. */
    private static final long FRESH_TICKS = 6000;
    /** Blocks a tree's trunk and crown are looked for from its stand, sideways. */
    private static final int TRUNK_REACH = 6, CROWN_REACH = 4;
    /** The most logs and leaves one tree is taken as. */
    private static final int MOST_LOGS = 256, MOST_LEAVES = 600;

    public static boolean isLodge(Level level, BlockPos pos) {
        return StructureKinds.ofController(level.getBlockState(pos).getBlock()) == StructureKinds.LODGE;
    }

    /** A settlement's lodges (with a saved working boundary), loaded ones only. */
    public static List<BlockPos> lodgesOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.LODGE);
    }

    /** The lodge a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isLodge(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isLodge(level, p)) return p;
        return null;
    }

    // ---- stands ----

    /** What's on a stand. */
    public enum Holds { EMPTY, SAPLING, STOOL, CUT, TREE, BLOCKED }

    /** Whether a block is ground a tree can stand on. */
    public static boolean isGround(BlockState st) {
        return st.is(BlockTags.DIRT);
    }

    /** What's on the ground at a stand. */
    public static Holds holds(Level level, BlockPos stand) {
        BlockState st = level.getBlockState(stand.above());
        if (st.getBlock() instanceof CoppiceStoolBlock) return CoppiceStoolBlock.ready(st) ? Holds.CUT : Holds.STOOL;
        if (st.getBlock() instanceof SaplingBlock) return Holds.SAPLING;
        if (st.is(BlockTags.LOGS)) return Holds.TREE;
        if (st.canBeReplaced() && st.getFluidState().isEmpty()) return Holds.EMPTY;
        return Holds.BLOCKED;
    }

    /** Ground with a clear top, or a tree's things on it: where the marking tool may mark. */
    private static boolean open(Level level, BlockPos ground) {
        return isGround(level.getBlockState(ground)) && holds(level, ground) != Holds.BLOCKED;
    }

    /** The species on a stand (a sapling's, a stool's or a trunk's), or null. */
    public static Forestry.Species species(Level level, BlockPos stand) {
        BlockState st = level.getBlockState(stand.above());
        if (st.getBlock() instanceof CoppiceStoolBlock) return Forestry.byKey(st.getValue(CoppiceStoolBlock.SPECIES).getSerializedName());
        if (st.getBlock() instanceof SaplingBlock || st.is(BlockTags.LOGS)) {
            String id = Planting.id(st.getBlock().asItem());
            return st.is(BlockTags.LOGS) ? Forestry.byLog(id) : Forestry.bySapling(id);
        }
        return null;
    }

    /** Every patch of open ground in range and on the lodge's claim (loaded chunks only): what the marking tool may include. */
    public static Set<Long> space(Level level, BlockPos lodge) {
        Box r = Farms.range(lodge);
        java.util.function.LongPredicate claimed = Farms.claim(level, lodge);
        Set<Long> out = new HashSet<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = r.minX(); x <= r.maxX(); x++) {
            for (int z = r.minZ(); z <= r.maxZ(); z++) {
                if (!level.isLoaded(p.set(x, lodge.getY(), z)) || !claimed.test(ChunkPos.asLong(x >> 4, z >> 4))) continue;
                for (int y = r.minY(); y <= r.maxY(); y++) {
                    if (open(level, p.set(x, y, z))) out.add(RoomScanner.pack(x, y, z));
                }
            }
        }
        return out;
    }

    /** The stands a lodge works: open ground on its grid inside its saved boxes, its range and its claim. */
    public static Set<Long> stands(Level level, ConcordData data, String dim, BlockPos lodge) {
        Box r = Farms.range(lodge);
        java.util.function.LongPredicate claimed = Farms.claim(level, lodge);
        Set<Long> out = new HashSet<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (Box b : data.marks(dim, lodge)) {
            for (int x = Math.max(b.minX(), r.minX()); x <= Math.min(b.maxX(), r.maxX()); x++) {
                for (int z = Math.max(b.minZ(), r.minZ()); z <= Math.min(b.maxZ(), r.maxZ()); z++) {
                    if (!Forestry.isStand(lodge.getX(), lodge.getZ(), x, z) || !claimed.test(ChunkPos.asLong(x >> 4, z >> 4))) continue;
                    for (int y = Math.max(b.minY(), r.minY()); y <= Math.min(b.maxY(), r.maxY()); y++) {
                        if (level.isLoaded(p.set(x, y, z)) && open(level, p)) out.add(RoomScanner.pack(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    /** A lodge's stands its foresters can reach, in a set order. */
    public static List<Long> reachable(ServerLevel level, ConcordData data, BlockPos lodge) {
        Set<Long> bad = unreachable(level, data, lodge);
        List<Long> out = new ArrayList<>();
        for (long p : stands(level, data, SettlementService.dimensionId(level), lodge)) if (!bad.contains(p)) out.add(p);
        out.sort(Comparator.naturalOrder());
        return out;
    }

    // ---- access ----

    private static boolean passable(Level level, BlockPos c) {
        return level.getBlockState(c).getCollisionShape(level, c).isEmpty()
                && level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty();
    }

    /** How far from a stand's trunk a forester can work it (blocks sideways; ForesterWork's reach covers it). */
    public static final int WORK_FROM = 3;

    /**
     * Where to stand to work a stand: on it, if nothing's grown there to block it, or anywhere round
     * its trunk up to WORK_FROM away (low boughs fill the nearer rings), a step up or down. Nearest
     * first, so a body goes as close as it can.
     */
    public static Access.Destination destination(Level level, BlockPos stand) {
        BlockPos base = stand.above();
        List<BlockPos> spots = new ArrayList<>();
        if (passable(level, base)) spots.add(base);
        int r = WORK_FROM;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int far = dx * dx + dz * dz;
                if (far == 0 || far > r * r + 4) continue; // a round patch: three out straight, two and three on the slant
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos c = base.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        spots.sort(java.util.Comparator.comparingDouble(c -> c.distSqr(base)));
        return spots.isEmpty() ? null : new Access.Destination(stand.immutable(), List.of(stand.immutable(), base.immutable()), spots);
    }

    private static final Reaches REACH = new Reaches("Lodge", FRESH_TICKS,
            (level, data, c) -> stands(level, data, SettlementService.dimensionId(level), c), Forests::destination);

    private static String key(ServerLevel level, BlockPos c) {
        return SettlementService.dimensionId(level) + "@" + c.asLong();
    }

    /** The last reach check's unreachable stands (checked again when stale, a few searches a tick: Reaches). */
    public static Set<Long> unreachable(ServerLevel level, ConcordData data, BlockPos lodge) {
        return REACH.unreachable(level, data, lodge);
    }

    /** Drops a cached answer (the working boundary changed, the lodge's screen was opened, it was broken). */
    public static void forget(ServerLevel level, BlockPos lodge) {
        REACH.forget(level, lodge);
        PATCHES.remove(key(level, lodge));
    }

    /** A block was placed or broken by a player: lodges near it check their reach again, over a few ticks. */
    public static void touched(ServerLevel level, BlockPos pos) {
        REACH.touched(level, pos);
    }

    // ---- staffing and patches ----

    /** Foresters a lodge wants: by its stands they can reach. */
    public static int wanted(ServerLevel level, ConcordData data, BlockPos lodge) {
        return Forestry.wanted(reachable(level, data, lodge).size());
    }

    private record Patches(Map<UUID, Set<Long>> of, long at) {
    }

    private static final Map<String, Patches> PATCHES = new HashMap<>();

    /** Each forester's share of the stands, dealt out in turn; worked out again every five seconds. */
    private static Map<UUID, Set<Long>> patches(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge) {
        long now = level.getGameTime();
        Patches p = PATCHES.get(key(level, lodge));
        if (p != null && now >= p.at() && now - p.at() < 100) return p.of();
        List<VillagerRecord> workers = new ArrayList<>(Jobs.workersOf(data, s, lodge));
        workers.sort(Comparator.comparing(VillagerRecord::id));
        Map<UUID, Set<Long>> of = new HashMap<>();
        if (!workers.isEmpty()) {
            List<Long> stands = reachable(level, data, lodge);
            for (int i = 0; i < stands.size(); i++) of.computeIfAbsent(workers.get(i % workers.size()).id(), k -> new HashSet<>()).add(stands.get(i));
        }
        PATCHES.put(key(level, lodge), new Patches(of, now));
        return of;
    }

    /** The stands in this forester's share at their lodge (empty if they're not a forester). */
    public static Set<Long> patchOf(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos lodge = of(level, data, v);
        if (lodge == null) return Set.of();
        return data.settlement(v.settlementId()).map(s -> patches(level, data, s, lodge).getOrDefault(v.id(), Set.of())).orElse(Set.of());
    }

    /**
     * Called every 20 ticks for a forester at their lodge on shift: each sapling and growing stool in
     * their share gets extra random ticks, so it grows the tending boost times as fast while they're there.
     */
    public static void tend(ServerLevel level, VillagerRecord v) {
        double boost = ConcordConfig.FARM_TENDING.get() - 1;
        if (boost <= 0) return;
        double chance = boost * 20 * level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) / 4096.0;
        for (long p : patchOf(level, ConcordData.get(level.getServer()), v)) {
            if (level.random.nextDouble() >= chance) continue;
            BlockPos pos = Farms.unpack(p).above();
            BlockState st = level.getBlockState(pos);
            if (st.getBlock() instanceof SaplingBlock || st.getBlock() instanceof CoppiceStoolBlock && !CoppiceStoolBlock.ready(st)) {
                st.randomTick(level, pos, level.random);
            }
        }
    }

    // ---- the mix ----

    /** A lodge's species mix (sapling id to percent); a lodge without one gets 100% of what grows most on it, or oak. */
    public static Map<String, Integer> mix(ServerLevel level, ConcordData data, BlockPos lodge) {
        String dim = SettlementService.dimensionId(level);
        Map<String, Integer> mix = data.cropMix(dim, lodge);
        if (!mix.isEmpty()) return mix;
        String most = counts(level, stands(level, data, dim, lodge)).entrySet().stream().max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey).orElse(Forestry.ALL.get(0).sapling());
        data.setCropMix(dim, lodge, Map.of(most, 100));
        return data.cropMix(dim, lodge);
    }

    /** Whether a species is coppiced at a lodge (it must coppice at all). */
    public static boolean coppiced(ServerLevel level, ConcordData data, BlockPos lodge, Forestry.Species sp) {
        return sp != null && sp.coppices() && data.coppice(SettlementService.dimensionId(level), lodge).contains(sp.sapling());
    }

    /** Stands per species (by sapling id). */
    public static Map<String, Integer> counts(Level level, Set<Long> stands) {
        Map<String, Integer> out = new HashMap<>();
        for (long p : stands) {
            Forestry.Species sp = species(level, Farms.unpack(p));
            if (sp != null) out.merge(sp.sapling(), 1, Integer::sum);
        }
        return out;
    }

    public static boolean isSapling(String id) {
        return Forestry.bySapling(id) != null;
    }

    /** The saplings among some items, per species. */
    public static Map<String, Long> saplingsIn(List<ItemStack> items) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (ItemStack it : items) {
            if (it.isEmpty()) continue;
            String id = Planting.id(it.getItem());
            if (isSapling(id)) out.merge(id, (long) it.getCount(), Long::sum);
        }
        return out;
    }

    /** Saplings a lodge can draw: in the stockpiles it takes from, each from those whose links give it. */
    public static Map<String, Long> saplings(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, lodge)) {
            Stockpile.open(level, c).ifPresent(sp -> {
                for (dev.concord.network.StockpileViewPayload.Entry e : sp.view().entries()) {
                    String id = Planting.id(e.item().getItem());
                    if (e.count() > 0 && isSapling(id) && Logistics.provides(level, data, lodge, c, id)) out.merge(id, e.count(), Long::sum);
                }
            });
        }
        return out;
    }

    /** Whether any species in the mix has a sapling to plant, counting what the planter has on them (null: nothing). */
    public static boolean canPlant(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge, Planting.Hand hand) {
        Set<String> mix = Planting.inSeason(level, lodge.above(), mix(level, data, lodge).keySet());
        if (hand != null && saplingsIn(hand.holding()).keySet().stream().anyMatch(mix::contains)) return true;
        // The settlement's cached stock first: with none of the mix anywhere, no stockpile is opened.
        Map<String, Long> stock = Economy.stock(level, data, s);
        if (mix.stream().noneMatch(id -> stock.getOrDefault(id, 0L) > 0)) return false;
        Map<String, Long> have = saplings(level, data, s, lodge);
        return mix.stream().anyMatch(have::containsKey);
    }

    /** The saplings a lodge's empty stands are waiting for, per species, out of those there are saplings of. */
    public static Map<String, Long> wanted(ServerLevel level, ConcordData data, BlockPos lodge, Set<String> have) {
        Map<String, Long> out = new LinkedHashMap<>();
        have = Planting.inSeason(level, lodge.above(), have);
        if (have.isEmpty()) return out;
        Set<Long> stands = stands(level, data, SettlementService.dimensionId(level), lodge);
        Set<Long> bad = unreachable(level, data, lodge);
        Map<String, Integer> mix = mix(level, data, lodge);
        Map<String, Integer> counts = counts(level, stands);
        Random ties = new Random(lodge.asLong());
        for (long p : stands) {
            if (bad.contains(p) || holds(level, Farms.unpack(p)) != Holds.EMPTY) continue;
            String sp = CropMix.choose(mix, counts, stands.size(), have, ties);
            if (sp == null) break;
            counts.merge(sp, 1, Integer::sum);
            out.merge(sp, 1L, Long::sum);
        }
        return out;
    }

    /**
     * Plants an empty stand with the species the mix needs most: the planter's own sapling first
     * (hand; null for none), else one from the stockpiles. False if nothing could be planted.
     */
    public static boolean plant(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge, BlockPos stand, Planting.Hand hand) {
        if (holds(level, stand) != Holds.EMPTY) return false;
        String dim = SettlementService.dimensionId(level);
        Set<String> have = new HashSet<>(saplings(level, data, s, lodge).keySet());
        if (hand != null) have.addAll(saplingsIn(hand.holding()).keySet());
        have = new HashSet<>(Planting.inSeason(level, stand.above(), have));
        Set<Long> stands = stands(level, data, dim, lodge);
        String pick = CropMix.choose(mix(level, data, lodge), counts(level, stands), stands.size(), have, RANDOM);
        if (pick == null) return false;
        Item sapling = Planting.item(pick);
        if (!(sapling instanceof BlockItem bi)) return false;
        BlockState state = bi.getBlock().defaultBlockState();
        BlockPos at = stand.above();
        if (!state.canSurvive(level, at)) return false;
        if (hand == null || !hand.useUp(sapling)) {
            ItemStack taken = ItemStack.EMPTY;
            for (Stockpile sp : Logistics.sources(level, data, s, lodge, pick)) {
                taken = sp.extract(new ItemStack(sapling), 1);
                if (!taken.isEmpty()) break;
            }
            if (taken.isEmpty()) return false;
            Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
        }
        level.setBlock(at, state, Block.UPDATE_ALL);
        return true;
    }

    // ---- felling and cutting ----

    /** Whether the column (x, z) is another stand of the lodge than the one at base. */
    private static boolean otherStand(BlockPos lodge, BlockPos base, int x, int z) {
        return (x != base.getX() || z != base.getZ()) && Forestry.isStand(lodge.getX(), lodge.getZ(), x, z);
    }

    /** A tree's trunk and boughs: the logs joined to the one on its stand, never up another stand's column. */
    static List<BlockPos> trunk(Level level, BlockPos lodge, BlockPos base) {
        List<BlockPos> out = new ArrayList<>();
        if (!level.getBlockState(base).is(BlockTags.LOGS)) return out;
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(base.immutable());
        seen.add(base.immutable());
        while (!queue.isEmpty() && out.size() < MOST_LOGS) {
            BlockPos p = queue.poll();
            out.add(p);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos n = p.offset(dx, dy, dz);
                        if (n.getY() < base.getY() || Math.abs(n.getX() - base.getX()) > TRUNK_REACH || Math.abs(n.getZ() - base.getZ()) > TRUNK_REACH) continue;
                        if (otherStand(lodge, base, n.getX(), n.getZ()) || !seen.add(n)) continue;
                        if (level.isLoaded(n) && level.getBlockState(n).is(BlockTags.LOGS)) queue.add(n);
                    }
                }
            }
        }
        return out;
    }

    /** Whether a tree is standing on the stand at column (x, z), about level with y. */
    private static boolean treeAt(Level level, int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int dy = -2; dy <= 2; dy++) if (level.getBlockState(p.set(x, y + dy, z)).is(BlockTags.LOGS)) return true;
        return false;
    }

    /**
     * A felled tree's own leaves: grown leaves joined to its trunk, nearer its stand than any other
     * stand with a tree on it (crowns meet: a neighbour's are left on it).
     */
    static List<BlockPos> crown(Level level, BlockPos lodge, BlockPos base, List<BlockPos> trunk) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>(trunk);
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(trunk);
        Map<Long, Boolean> trees = new HashMap<>();
        while (!queue.isEmpty() && out.size() < MOST_LEAVES) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (n.getY() < base.getY() || !seen.add(n) || !level.isLoaded(n)) continue;
                int dx = n.getX() - base.getX(), dz = n.getZ() - base.getZ();
                if (Math.abs(dx) > CROWN_REACH || Math.abs(dz) > CROWN_REACH) continue;
                BlockState st = level.getBlockState(n);
                if (!st.is(BlockTags.LEAVES) || st.hasProperty(LeavesBlock.PERSISTENT) && st.getValue(LeavesBlock.PERSISTENT)) continue;
                if (nearerAnother(level, lodge, base, n, dx * dx + dz * dz, trees)) continue;
                out.add(n);
                queue.add(n);
            }
        }
        return out;
    }

    private static boolean nearerAnother(Level level, BlockPos lodge, BlockPos base, BlockPos leaf, int own, Map<Long, Boolean> trees) {
        int reach = Forestry.SPACING;
        for (int x = leaf.getX() - reach; x <= leaf.getX() + reach; x++) {
            for (int z = leaf.getZ() - reach; z <= leaf.getZ() + reach; z++) {
                if (!otherStand(lodge, base, x, z)) continue;
                int ex = leaf.getX() - x, ez = leaf.getZ() - z;
                if (ex * ex + ez * ez >= own) continue;
                int cx = x, cz = z;
                if (trees.computeIfAbsent(ChunkPos.asLong(cx, cz), k -> treeAt(level, cx, base.getY(), cz))) return true;
            }
        }
        return false;
    }

    /** A tree with more logs than a forester carries in one load: it isn't felled (the owner's rule: nobody's hands ever hold more than a load). */
    public static boolean tooBig(Level level, BlockPos lodge, BlockPos stand) {
        return trunk(level, lodge, stand.above()).size() > Carrier.limit();
    }

    /** What felling the tree on a stand would take, as it stands now (ticks): by its logs. */
    public static int fellTicks(Level level, BlockPos lodge, BlockPos stand) {
        return Forestry.fellTicks(trunk(level, lodge, stand.above()).size());
    }

    /**
     * Fells the tree on a stand into a forester's hands: its logs and its own leaves' drops (saplings,
     * sticks, apples). Then a coppiced species is left as a stool; any other is planted again. FULL
     * if they couldn't carry it all (and nothing's felled).
     */
    public static Jobs.Result fell(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge, BlockPos stand, Carrier hands, double work) {
        BlockPos base = stand.above();
        Forestry.Species sp = species(level, stand);
        List<BlockPos> logs = trunk(level, lodge, base);
        if (logs.isEmpty() || logs.size() > Carrier.limit()) return Jobs.Result.NOT_RIPE; // more timber than one load: left standing
        List<BlockPos> leaves = crown(level, lodge, base, logs);
        List<ItemStack> drops = new ArrayList<>();
        Map<String, Integer> timber = new LinkedHashMap<>();
        for (BlockPos p : logs) {
            for (ItemStack d : Block.getDrops(level.getBlockState(p), level, p, null)) {
                if (d.isEmpty()) continue;
                drops.add(d);
                timber.merge(Planting.id(d.getItem()), d.getCount(), Integer::sum);
            }
        }
        for (BlockPos p : leaves) for (ItemStack d : Block.getDrops(level.getBlockState(p), level, p, null)) if (!d.isEmpty()) drops.add(d);
        int items = drops.stream().mapToInt(ItemStack::getCount).sum();
        if (!hands.fits(items) && hands.carriedCount() > 0) return Jobs.Result.FULL;
        BlockState was = level.getBlockState(base);
        for (BlockPos p : leaves) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        for (int i = logs.size() - 1; i >= 0; i--) level.setBlock(logs.get(i), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.levelEvent(2001, base, Block.getId(was));
        level.gameEvent(GameEvent.BLOCK_DESTROY, base, GameEvent.Context.of(hands instanceof Entity e ? e : null, was));
        int total = timber.values().stream().mapToInt(Integer::intValue).sum();
        timber.forEach((log, n) -> Economy.made(level.getServer(), s, lodge, log, n, work * n / Math.max(1, total)));
        hands.collect(level, base, drops);
        if (coppiced(level, data, lodge, sp)) {
            BlockState stool = CoppiceStoolBlock.of(ConcordRegistry.COPPICE_STOOL.get(), sp.key());
            if (stool != null && stool.canSurvive(level, base)) level.setBlock(base, stool, Block.UPDATE_ALL);
        } else {
            plant(level, data, s, lodge, stand, Logistics.own(level, data, s, lodge, hands.asHand()));
        }
        return new Jobs.Result(Jobs.Outcome.DONE, null, items);
    }

    /**
     * Cuts a ready stool's poles into a forester's hands, back to a fresh stool; or, where its species
     * isn't coppiced any more, grubs it out and plants a sapling. FULL if they couldn't carry it.
     */
    public static Jobs.Result cut(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge, BlockPos stand, Carrier hands, double work) {
        BlockPos base = stand.above();
        BlockState st = level.getBlockState(base);
        if (!CoppiceStoolBlock.ready(st)) return Jobs.Result.NOT_RIPE;
        Forestry.Species sp = species(level, stand);
        Item log = sp == null ? Items.AIR : Planting.item(sp.log());
        List<ItemStack> drops = new ArrayList<>();
        if (log != Items.AIR) drops.add(new ItemStack(log, Forestry.STOOL_LOGS));
        drops.add(new ItemStack(Items.STICK, Forestry.STOOL_STICKS));
        int items = Forestry.STOOL_LOGS + Forestry.STOOL_STICKS;
        if (!hands.fits(items) && hands.carriedCount() > 0) return Jobs.Result.FULL;
        level.levelEvent(2001, base, Block.getId(st));
        if (log != Items.AIR) Economy.made(level.getServer(), s, lodge, sp.log(), Forestry.STOOL_LOGS, work);
        hands.collect(level, base, drops);
        if (coppiced(level, data, lodge, sp)) {
            level.setBlock(base, st.setValue(CoppiceStoolBlock.AGE, 0), Block.UPDATE_ALL);
        } else {
            level.setBlock(base, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            plant(level, data, s, lodge, stand, Logistics.own(level, data, s, lodge, hands.asHand()));
        }
        return new Jobs.Result(Jobs.Outcome.DONE, null, items);
    }

    /** What a lodge's stands give (item ids): the logs of every species in its mix or on its stands, then saplings, sticks, apples. */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos lodge) {
        Set<String> species = new java.util.LinkedHashSet<>();
        mix(level, data, lodge).forEach((sapling, pct) -> {
            if (pct > 0) species.add(sapling);
        });
        species.addAll(new java.util.TreeSet<>(counts(level, stands(level, data, SettlementService.dimensionId(level), lodge)).keySet()));
        Set<String> out = new java.util.LinkedHashSet<>();
        for (String s : species) {
            Forestry.Species sp = Forestry.bySapling(s);
            if (sp != null) out.add(sp.log());
        }
        out.addAll(species);
        out.add(Planting.id(Items.STICK));
        if (species.contains("minecraft:oak_sapling")) out.add(Planting.id(Items.APPLE));
        return new ArrayList<>(out);
    }

    // ---- what they're doing ----

    /** A forester's status as a lang key (concord.forester.*; set by ForesterWork). */
    public static String status(ServerLevel level, VillagerRecord v, BlockPos lodge) {
        if (!lodge.equals(Shifts.workingAt(level, v))) return "concord.forester.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.forester." + (s == null ? "waiting" : s);
    }

    /** A forester as their lodge's screen and the People page show them. */
    public static StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos lodge) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new FarmViewPayload.Held(item, n)));
        held.sort(Comparator.comparingInt(FarmViewPayload.Held::count).reversed());
        return new StaffView.Worker(v.name(), Techs.skill(v.worked(Professions.FORESTER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, lodge), new FarmViewPayload.Hands(ConcordConfig.FARM_CARRY.get(), held),
                Toolkits.view(level, dev.concord.data.ConcordData.get(level.getServer()), v, lodge));
    }

    // ---- the screen ----

    /** The lodge screen's data. */
    public static ForestViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos lodge) {
        String dim = SettlementService.dimensionId(level);
        Set<Long> all = stands(level, data, dim, lodge);
        Set<Long> bad = unreachable(level, data, lodge);
        String problem = all.isEmpty() ? "no_stands" : bad.size() == all.size() ? "unreachable" : "";
        Map<String, Integer> mix = mix(level, data, lodge);
        Set<String> coppice = data.coppice(dim, lodge);
        List<ForestViewPayload.Tree> trees = new ArrayList<>();
        for (Forestry.Species sp : Forestry.ALL) {
            trees.add(new ForestViewPayload.Tree(sp.sapling(), mix.getOrDefault(sp.sapling(), 0), sp.coppices(), sp.coppices() && coppice.contains(sp.sapling())));
        }
        Map<String, int[]> by = new LinkedHashMap<>(); // saplings, growing stools, ready, stands
        int empty = 0, blocked = bad.size();
        for (long p : all) {
            if (bad.contains(p)) continue;
            BlockPos stand = Farms.unpack(p);
            Holds h = holds(level, stand);
            if (h == Holds.EMPTY) {
                empty++;
                continue;
            }
            Forestry.Species sp = species(level, stand);
            if (sp == null) continue;
            int[] c = by.computeIfAbsent(sp.sapling(), k -> new int[4]);
            c[3]++;
            switch (h) {
                case SAPLING -> c[0]++;
                case STOOL -> c[1]++;
                case CUT, TREE -> c[2]++;
                default -> {
                }
            }
        }
        List<ForestViewPayload.Stands> rows = new ArrayList<>();
        for (Forestry.Species sp : Forestry.ALL) {
            int[] c = by.get(sp.sapling());
            if (c != null) rows.add(new ForestViewPayload.Stands(sp.sapling(), c[3], c[0], c[1], c[2]));
        }
        if (empty > 0) rows.add(new ForestViewPayload.Stands("", empty, 0, 0, 0));
        List<StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(lodge)) workers.add(worker(level, v, lodge));
        return new ForestViewPayload(lodge, Naming.place(level, lodge), new ForestViewPayload.Problem(problem, blocked),
                new ForestViewPayload.Body(trees, rows, new StaffView.Staff(workers, Forestry.wanted(all.size() - blocked), Toolkits.choices(level, data, s, lodge))),
                Logistics.sharing(level, data, s, lodge));
    }

    /** The settlement whose lodge this is, if this player may run it; nothing otherwise. */
    private static Optional<Settlement> runs(ServerPlayer player, ServerLevel level, BlockPos lodge) {
        if (!isLodge(level, lodge) || player.distanceToSqr(lodge.getCenter()) > 16 * 16) return Optional.empty();
        ConcordData data = ConcordData.get(level.getServer());
        return data.claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(lodge)).filter(st -> SettlementService.canBuild(player, data, st));
    }

    /** A change from the lodge's screen: "share" (a species' share a step up or down, never past 100% in all) or "coppice" (on or off). */
    public static void act(ServerPlayer player, dev.concord.network.ForestPayload p) {
        if (!(player.level() instanceof ServerLevel level)) return;
        if (runs(player, level, p.lodge()).isEmpty()) return;
        Forestry.Species sp = Forestry.bySapling(p.sapling());
        if (sp == null) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        switch (p.action()) {
            case "share" -> {
                if (Math.abs(p.step()) != 1) return;
                Map<String, Integer> mix = new LinkedHashMap<>(mix(level, data, p.lodge()));
                int total = mix.values().stream().mapToInt(Integer::intValue).sum();
                int now = mix.getOrDefault(sp.sapling(), 0);
                int next = Math.max(0, Math.min(100, now + p.step() * Planting.STEP));
                if (next - now > 100 - total) return;
                mix.put(sp.sapling(), next);
                data.setCropMix(dim, p.lodge(), mix);
            }
            case "coppice" -> {
                if (!sp.coppices()) return;
                data.setCoppice(dim, p.lodge(), sp.sapling(), !data.coppice(dim, p.lodge()).contains(sp.sapling()));
            }
            default -> {
                return;
            }
        }
        dev.concord.block.ForesterLodgeBlock.sendView(player, level, p.lodge(), true);
    }

    /** What a lodge takes in and gives out (settlement/Freight): what's in its mix to plant, kept for itself where structures supply themselves. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            java.util.List<String> out = new java.util.ArrayList<>();
            mix(level, data, at).forEach((seed, pct) -> {
                if (pct > 0) out.add(seed);
            });
            return out;
        }

        @Override
        public String importOf(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, String item) {
            return isSapling(item) ? item : null;
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            java.util.Set<String> cut = new java.util.LinkedHashSet<>(Forests.goods(level, data, at));
            cut.addAll(new java.util.TreeSet<>(data.rulesOf(SettlementService.dimensionId(level), at).keySet()));
            return new java.util.ArrayList<>(cut);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            java.util.Map<String, Double> out = new java.util.HashMap<>();
            wanted(level, data, at, new java.util.HashSet<>(mix(level, data, at).keySet())).forEach((seed, n) -> out.put(seed, (double) n));
            return out;
        }

        @Override
        public boolean sows() {
            return true;
        }

        @Override
        public boolean plants(String good) {
            return isSapling(good);
        }

        @Override
        public java.util.Map<String, Long> planted(java.util.List<net.minecraft.world.item.ItemStack> load) {
            return saplingsIn(load);
        }

        @Override
        public java.util.Map<String, Long> seeds(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, java.util.Set<String> have) {
            return wanted(level, data, at, have);
        }
    };
}
