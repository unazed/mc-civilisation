package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.HouseBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.sim.Housing;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Where a settlement's villagers sleep. Beds in a House count fully, up to what its floor area
 * allows; beds lining any other structure's working space are makeshift and count half. A bed only
 * counts if there's floor beside it inside the working space ({@link Access}), and a villager only
 * gets one they haven't been found unable to walk to: from where their body is, or from the Town
 * Hall if it isn't loaded. So a bed nobody can reach houses nobody, and housing (loyalty) drops.
 *
 * <p>A bed is its villager's own (VillagerRecord.bed, saved): they keep it for as long as it's
 * still a usable bed they can walk to (found unable to for 10 s and it's lost: they're homeless),
 * whatever beds are added or taken away around it, and a
 * House's capacity is filled by the beds that are somebody's first. Only villagers without one
 * are given a bed: longest-serving first, proper beds before makeshift ones, and beds that are
 * nobody's before one whose owner can't use it just now. A villager left with no bed keeps the
 * claim on their old one until someone else has it, so a room that's open for a moment gives
 * everyone their own bed back.
 */
public final class Homes {
    /** A bed (its head block), how good a home it is (1 or makeshift), and the House it's in, if any. */
    public record Bed(BlockPos head, double quality, BlockPos house, Access.Destination access) {
    }

    /** What a House bed is doing: someone's home, free, past what the floor allows, or unusable. */
    public enum State { HOME, FREE, OVER_CAPACITY, NO_FLOOR, UNREACHABLE }

    /** One bed in a House, for its screen. */
    public record Slot(BlockPos head, BlockPos foot, State state, String resident) {
    }

    /** One House: its floor, how many it can sleep, and each of its beds. */
    public record House(BlockPos controller, int floorArea, int capacity, List<Slot> slots) {
        /** Beds with floor beside them (whether or not they're within capacity or reachable). */
        public int beds() {
            return (int) slots.stream().filter(sl -> sl.state() != State.NO_FLOOR).count();
        }

        public int blocked() {
            return (int) slots.stream().filter(sl -> sl.state() == State.NO_FLOOR || sl.state() == State.UNREACHABLE).count();
        }

        public List<String> residents() {
            return slots.stream().filter(sl -> sl.state() == State.HOME).map(Slot::resident).toList();
        }
    }

    /** A settlement's housing: each villager's bed (if any), its Houses, bed counts, and every usable bed. */
    public record Result(Map<UUID, Bed> homes, List<House> houses, int proper, int makeshift, int overcrowded, List<Bed> usable) {
        public double housing(UUID villager) {
            Bed b = homes.get(villager);
            return b == null ? 0 : b.quality();
        }
    }

    /** Last known bed per villager, for the sleeping AI; refreshed periodically for loaded settlements. */
    private static final Map<UUID, Bed> HOME_OF = new HashMap<>();

    private Homes() {
    }

    public static Bed homeOf(UUID villager) {
        return HOME_OF.get(villager);
    }

    /** Works out housing, remembers each villager's bed for the AI, and settles whose each bed is. */
    public static Result refresh(ServerLevel level, ConcordData data, Settlement s) {
        Result r = compute(level, data, s);
        Set<BlockPos> taken = new java.util.HashSet<>();
        for (Bed b : r.homes().values()) taken.add(b.head());
        for (VillagerRecord v : data.villagersOf(s)) {
            Bed b = r.homes().get(v.id());
            if (b == null) {
                HOME_OF.remove(v.id());
                if (v.bed() != null && taken.contains(v.bed())) data.setBed(v, null); // it's someone else's now
            } else {
                HOME_OF.put(v.id(), b);
                data.setBed(v, b.head());
            }
        }
        return r;
    }

    /**
     * Whether a bed counts as within a villager's reach: what their own body last found, and where
     * that isn't known (never tried, or too long ago) what the Town Hall's check found. Unknown to
     * both counts as reachable. So someone who's lost a bed isn't handed the next one nobody can
     * get to, nor the same one back once their own failed walk is forgotten.
     */
    private static boolean inReach(UUID who, UUID hall, BlockPos bed, long now) {
        Boolean a = Access.answer(who, bed, now);
        if (a == null && !who.equals(hall)) a = Access.answer(hall, bed, now);
        return a == null || a;
    }

    /** How long a villager's own bed can be out of their reach before it stops being theirs (ticks). */
    private static final long LOST_AFTER = 200;
    /** Since when each villager has been found unable to walk to their own bed. */
    private static final Map<UUID, Long> CUT_OFF = new HashMap<>();

    /** Whether a villager keeps their own bed: while they can reach it, and for 10 s after they're found unable to. */
    private static boolean stillTheirs(UUID villager, boolean reachable, long now) {
        if (reachable) {
            CUT_OFF.remove(villager);
            return true;
        }
        long since = CUT_OFF.computeIfAbsent(villager, k -> now);
        if (now < since) CUT_OFF.put(villager, since = now); // another world's clock
        return now - since < LOST_AFTER;
    }

    /** Settlements where a bed was placed or broken: their housing is worked out again on the next tick, not the next pass. */
    private static final Set<UUID> TOUCHED = new java.util.HashSet<>();

    /** A block was placed or broken: if it's a bed on a settlement's ground, its housing is looked at again straight away. */
    public static void touched(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof BedBlock)) return;
        ConcordData.get(level.getServer()).claimOwner(SettlementService.dimensionId(level), ChunkPos.asLong(pos))
                .ifPresent(s -> TOUCHED.add(s.id()));
    }

    /** Whether a settlement's beds changed since this was last asked. */
    static boolean takeTouched(UUID settlement) {
        return TOUCHED.remove(settlement);
    }

    public static Result compute(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        long now = level.getGameTime();
        UUID hall = Access.hallKey(s.id());
        List<BlockPos> controllers = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || Farms.isFarm(level, c)) continue; // open-air: no room, no beds
            Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(c));
            if (owner.isPresent() && owner.get().id().equals(s.id())) controllers.add(c);
        }
        // Houses first, so a bed shared with another structure counts as the House's.
        controllers.sort(Comparator.comparing((BlockPos c) -> !(level.getBlockState(c).getBlock() instanceof HouseBlock))
                .thenComparing(BlockPos::asLong));

        Set<BlockPos> seen = new LinkedHashSet<>();
        List<Bed> proper = new ArrayList<>();
        List<Bed> makeshift = new ArrayList<>();
        Map<BlockPos, List<BlockPos>> noFloor = new LinkedHashMap<>();
        Map<BlockPos, List<Bed>> over = new LinkedHashMap<>();
        Map<BlockPos, int[]> houseStats = new LinkedHashMap<>();
        int overcrowded = 0;
        Set<BlockPos> owned = new java.util.HashSet<>();
        for (VillagerRecord v : data.villagersOf(s)) if (v.bed() != null) owned.add(v.bed());
        double makeshiftQuality = ConcordConfig.MAKESHIFT_HOUSING.get();
        for (BlockPos c : controllers) {
            RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
            if (!room.ok()) continue;
            Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, c));
            List<Access.Destination> beds = new ArrayList<>();
            List<BlockPos> blocked = new ArrayList<>();
            // Beds inside the working space (furniture is part of it) or lining its edge.
            Set<Long> candidates = new java.util.HashSet<>(working);
            candidates.addAll(RoomBoxes.lining(working));
            for (long p : candidates) {
                BlockPos head = bedHead(level, new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p)));
                if (head == null || !seen.add(head)) continue;
                Access.Destination d = Access.destination(level, head, List.of(head, foot(level, head)), working);
                if (d == null) blocked.add(head);
                else beds.add(d);
            }
            // Beds that are somebody's fill a House's capacity first, then those the Town Hall can reach.
            beds.sort(Comparator.comparing((Access.Destination d) -> !owned.contains(d.key()))
                    .thenComparing(d -> Boolean.FALSE.equals(Access.answer(hall, d.key(), now)))
                    .thenComparingLong(d -> d.key().asLong()));
            blocked.sort(Comparator.comparingLong(BlockPos::asLong));
            if (level.getBlockState(c).getBlock() instanceof HouseBlock) {
                int floor = RoomBoxes.floorArea(working);
                int cap = Housing.capacity(floor, ConcordConfig.HOUSE_FIRST_AREA.get(), ConcordConfig.HOUSE_EXTRA_AREA.get());
                List<Bed> extra = new ArrayList<>();
                for (int i = 0; i < beds.size(); i++) {
                    Bed bed = new Bed(beds.get(i).key(), 1.0, c, beds.get(i));
                    if (i < cap) proper.add(bed);
                    else extra.add(bed);
                }
                overcrowded += extra.size();
                over.put(c, extra);
                noFloor.put(c, blocked);
                houseStats.put(c, new int[]{floor, cap});
            } else {
                for (Access.Destination b : beds) makeshift.add(new Bed(b.key(), makeshiftQuality, null, b));
            }
        }

        Map<UUID, Bed> homes = new LinkedHashMap<>();
        Map<BlockPos, String> residentOf = new HashMap<>();
        List<Bed> free = new ArrayList<>(proper);
        free.addAll(makeshift);
        // Judged by their own body if it's loaded, otherwise from the Town Hall.
        // (A stranded body is judged from the Town Hall too: being stuck isn't held against them.)
        java.util.function.Function<VillagerRecord, UUID> judge =
                v -> v.entity() != null && level.getEntity(v.entity()) != null && !Stranded.is(v.id()) ? v.entity() : hall;
        // Their own bed first, while it's still a bed they can use.
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.bed() == null) continue;
            for (int i = 0; i < free.size(); i++) {
                Bed b = free.get(i);
                if (!b.head().equals(v.bed())) continue;
                if (stillTheirs(v.id(), inReach(judge.apply(v), hall, b.head(), now), now)) {
                    homes.put(v.id(), b);
                    residentOf.put(b.head(), v.name());
                    free.remove(i);
                }
                break;
            }
        }
        // Then a bed for everyone without: one that's nobody's if there is one.
        for (int pass = 0; pass < 2; pass++) {
            for (VillagerRecord v : data.villagersOf(s)) {
                if (homes.containsKey(v.id())) continue;
                UUID who = judge.apply(v);
                for (int i = 0; i < free.size(); i++) {
                    Bed b = free.get(i);
                    if (pass == 0 && owned.contains(b.head()) || !inReach(who, hall, b.head(), now)) continue;
                    homes.put(v.id(), b);
                    residentOf.put(b.head(), v.name());
                    free.remove(i);
                    break;
                }
            }
        }

        List<House> houses = new ArrayList<>();
        houseStats.forEach((c, st) -> {
            List<Slot> slots = new ArrayList<>();
            for (Bed b : proper) {
                if (!c.equals(b.house())) continue;
                String r = residentOf.get(b.head());
                State state = r != null ? State.HOME
                        : Boolean.FALSE.equals(Access.answer(hall, b.head(), now)) ? State.UNREACHABLE : State.FREE;
                slots.add(new Slot(b.head(), foot(level, b.head()), state, r == null ? "" : r));
            }
            for (Bed b : over.get(c)) slots.add(new Slot(b.head(), foot(level, b.head()), State.OVER_CAPACITY, ""));
            for (BlockPos h : noFloor.get(c)) slots.add(new Slot(h, foot(level, h), State.NO_FLOOR, ""));
            houses.add(new House(c, st[0], st[1], slots));
        });
        List<Bed> usable = new ArrayList<>(proper);
        usable.addAll(makeshift);
        return new Result(homes, houses, proper.size(), makeshift.size(), overcrowded, usable);
    }

    private static BlockPos foot(ServerLevel level, BlockPos head) {
        BlockState st = level.getBlockState(head);
        return st.getBlock() instanceof BedBlock ? head.relative(st.getValue(BedBlock.FACING).getOpposite()) : head;
    }

    /** Re-checks (when stale) whether the Town Hall's working space has a path to each of these beds. */
    public static void checkFromHall(ServerLevel level, ConcordData data, Settlement s, List<Bed> beds) {
        if (beds.isEmpty()) return;
        Villagers.hallSpot(level, data, s).ifPresent(p -> {
            var probe = Access.fromHall(level, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
            if (probe == null) return;
            UUID key = Access.hallKey(s.id());
            for (Bed b : beds) Access.refresh(probe, key, b.access());
        });
    }

    /** The head block of a bed at pos (either half), or null if there's no bed. */
    private static BlockPos bedHead(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BedBlock)) return null;
        return st.getValue(BedBlock.PART) == BedPart.HEAD ? pos.immutable() : pos.relative(st.getValue(BedBlock.FACING)).immutable();
    }
}
