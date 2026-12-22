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
 * allows, more or less by how the House is to live in (its light, warmth and space: sim/Housing);
 * beds lining any other structure's working space are makeshift and count half. A bed only
 * counts if there's floor beside it inside the working space ({@link Access}).
 *
 * <p>Reach is judged from the Town Hall alone, every housing pass ({@link #checkFromHall}): one
 * path from the Hall's working space to each building with beds. A building it can't get to
 * houses nobody, so everyone in it is unhoused and housing (loyalty) drops; inside one it can,
 * each bed is checked by itself, so a single walled-off bed doesn't count either. A villager's
 * own body isn't asked: it paths from where it stands when it goes to bed, and a body that can
 * get to the Town Hall (the stranded check) can get to anything the Hall can.
 *
 * <p>A bed is its villager's own (VillagerRecord.bed, saved): they keep it for as long as it's
 * still a usable bed the Hall can reach, whatever beds are added or taken away around it, and a
 * House's capacity is filled by the beds that are somebody's first. Only villagers without one
 * are given a bed: longest-serving first, proper beds before makeshift ones, and beds that are
 * nobody's before one whose owner can't use it just now. A villager left with no bed keeps the
 * claim on their old one until someone else has it, so a room that's open for a moment gives
 * everyone their own bed back.
 */
public final class Homes {
    /** A bed (its head block), how good a home it is (its House's quality, or makeshift), the House it's in, if any, and the structure whose room it's in. */
    public record Bed(BlockPos head, double quality, BlockPos house, Access.Destination access, BlockPos building) {
    }

    /** What a House bed is doing: someone's home, free, past what the floor allows, or unusable. */
    public enum State { HOME, FREE, OVER_CAPACITY, NO_FLOOR, UNREACHABLE }

    /** One bed in a House, for its screen. */
    public record Slot(BlockPos head, BlockPos foot, State state, String resident) {
    }

    /** What a House's quality goes by besides its floor: lamplight over it (0 to 15 on average), its air (°C), and how many live there. */
    public record Living(double light, double celsius, int people) {
    }

    /** One House: its floor, how many it can sleep, how it is to live in, the fireboxes in it, and each of its beds. */
    public record House(BlockPos controller, int floorArea, int capacity, Living living, List<BlockPos> fireboxes, List<Slot> slots) {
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

    /** Each settlement's Houses as last found, by their controller. */
    private static final Map<UUID, Map<BlockPos, House>> HOUSES = new HashMap<>();

    private Homes() {
    }

    /** A settlement's House as its housing was last worked out, or null. */
    static House house(Settlement s, BlockPos controller) {
        return HOUSES.getOrDefault(s.id(), Map.of()).get(controller);
    }

    /** What's remembered here belongs to one world. */
    public static void clear() {
        HOME_OF.clear();
        HOUSES.clear();
        TOUCHED.clear();
    }

    public static Bed homeOf(UUID villager) {
        return HOME_OF.get(villager);
    }

    /** Works out housing, remembers each villager's bed for the AI, and settles whose each bed is. */
    public static Result refresh(ServerLevel level, ConcordData data, Settlement s) {
        Result r = compute(level, data, s);
        Map<BlockPos, House> houses = new HashMap<>();
        for (House h : r.houses()) houses.put(h.controller(), h);
        HOUSES.put(s.id(), houses);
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

    /** Whether the Town Hall's check has a bed within reach: unknown (not checked yet) counts as reachable. */
    private static boolean inReach(UUID hall, BlockPos bed, long now) {
        return !Boolean.FALSE.equals(Access.answer(hall, bed, now));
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
    public static boolean takeTouched(UUID settlement) {
        return TOUCHED.remove(settlement);
    }

    public static Result compute(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        long now = level.getGameTime();
        UUID hall = Access.hallKey(s.id());
        List<BlockPos> controllers = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || Farms.isFarm(level, c) || Forests.isLodge(level, c) || Clamps.isClamp(level, c) || Kilns.isKiln(level, c)
                    || Beehives.isOven(level, c) || Smelters.isFurnace(level, c) || TarStills.isStill(level, c) || Pens.isPen(level, c)) continue; // open-air: no room, no beds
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
        Map<BlockPos, double[]> air = new HashMap<>();
        Map<BlockPos, List<BlockPos>> fires = new HashMap<>();
        int overcrowded = 0;
        Set<BlockPos> owned = new java.util.HashSet<>();
        for (VillagerRecord v : data.villagersOf(s)) if (v.bed() != null) owned.add(v.bed());
        double makeshiftQuality = ConcordConfig.MAKESHIFT_HOUSING.get();
        for (BlockPos c : controllers) {
            RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
            if (!room.ok() || Accessories.isHallRoom(level, data, room)) continue;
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
                    Bed bed = new Bed(beds.get(i).key(), 1.0, c, beds.get(i), c);
                    if (i < cap) proper.add(bed);
                    else extra.add(bed);
                }
                overcrowded += extra.size();
                over.put(c, extra);
                noFloor.put(c, blocked);
                houseStats.put(c, new int[]{floor, cap});
                air.put(c, air(level, c, working));
                List<BlockPos> in = new ArrayList<>();
                for (long p : candidates) {
                    BlockPos b = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
                    if (level.getBlockState(b).getBlock() instanceof dev.concord.block.FireboxBlock) in.add(b);
                }
                fires.put(c, List.copyOf(in));
            } else {
                for (Access.Destination b : beds) makeshift.add(new Bed(b.key(), makeshiftQuality, null, b, c));
            }
        }

        Map<UUID, Bed> homes = new LinkedHashMap<>();
        Map<BlockPos, String> residentOf = new HashMap<>();
        List<Bed> free = new ArrayList<>(proper);
        free.addAll(makeshift);
        // Their own bed first, while it's still a bed they can use.
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.bed() == null) continue;
            for (int i = 0; i < free.size(); i++) {
                Bed b = free.get(i);
                if (!b.head().equals(v.bed())) continue;
                if (inReach(hall, b.head(), now)) {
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
                for (int i = 0; i < free.size(); i++) {
                    Bed b = free.get(i);
                    if (pass == 0 && owned.contains(b.head()) || !inReach(hall, b.head(), now)) continue;
                    homes.put(v.id(), b);
                    residentOf.put(b.head(), v.name());
                    free.remove(i);
                    break;
                }
            }
        }

        // How each House is to live in, now it's known how many do.
        Map<BlockPos, Living> living = new HashMap<>();
        Map<BlockPos, Double> quality = new HashMap<>();
        houseStats.forEach((c, st) -> {
            int people = (int) homes.values().stream().filter(b -> c.equals(b.house())).count();
            Living l = new Living(air.get(c)[0], air.get(c)[1], people);
            living.put(c, l);
            quality.put(c, Housing.quality(l.light(), l.celsius(), st[0], people, ConcordConfig.HOUSE_FIRST_AREA.get(), ConcordConfig.HOUSE_EXTRA_AREA.get()).factor());
        });
        homes.replaceAll((v, b) -> b.house() == null ? b : new Bed(b.head(), quality.get(b.house()), b.house(), b.access(), b.building()));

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
            houses.add(new House(c, st[0], st[1], living.get(c), fires.get(c), slots));
        });
        List<Bed> usable = new ArrayList<>(proper);
        usable.addAll(makeshift);
        return new Result(homes, houses, proper.size(), makeshift.size(), overcrowded, usable);
    }

    /** Lamplight over a House's floor (daylight aside: it's evenings that count), on average, and its air's temperature (°C). */
    private static double[] air(ServerLevel level, BlockPos controller, Set<Long> working) {
        double light = 0;
        int n = 0;
        BlockPos in = controller;
        for (long p : working) {
            if (!RoomBoxes.isFloor(working, p)) continue;
            in = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
            light += level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, in);
            n++;
        }
        return new double[]{n == 0 ? 0 : light / n, dev.concord.heat.Heat.roomTemperature(level, in) - 273.15};
    }

    private static BlockPos foot(ServerLevel level, BlockPos head) {
        BlockState st = level.getBlockState(head);
        return st.getBlock() instanceof BedBlock ? head.relative(st.getValue(BedBlock.FACING).getOpposite()) : head;
    }

    /**
     * The Town Hall's reach check, every housing pass: one path from its working space to each
     * building these beds are in (to floor beside any of them). A building it can't get to has
     * every bed in it written down as out of reach. Inside one it can, each bed is checked by
     * itself: straight away if it was out of reach or never checked, otherwise when its answer is stale.
     */
    public static void checkFromHall(ServerLevel level, ConcordData data, Settlement s, List<Bed> beds) {
        if (beds.isEmpty()) return;
        Villagers.hallSpot(level, data, s).ifPresent(p -> {
            var probe = Access.fromHall(level, RoomScanner.unpackX(p) + 0.5, RoomScanner.unpackY(p), RoomScanner.unpackZ(p) + 0.5);
            if (probe == null) return;
            UUID key = Access.hallKey(s.id());
            long now = level.getGameTime();
            Map<BlockPos, List<Bed>> buildings = new LinkedHashMap<>();
            for (Bed b : beds) buildings.computeIfAbsent(b.building(), c -> new ArrayList<>()).add(b);
            buildings.forEach((building, inside) -> {
                List<BlockPos> blocks = new ArrayList<>(), spots = new ArrayList<>();
                // Floor beside a few of its beds, spread through the building: a failed path is the dear kind.
                int step = Math.max(1, (inside.size() + BUILDING_TRIES - 1) / BUILDING_TRIES);
                for (int i = 0; i < inside.size(); i += step) {
                    Bed b = inside.get(i);
                    blocks.addAll(b.access().blocks());
                    if (!b.access().spots().isEmpty() && !spots.contains(b.access().spots().get(0))) spots.add(b.access().spots().get(0));
                }
                Boolean ok = Access.check(probe, key, new Access.Destination(building, blocks, spots));
                if (ok == null) return; // can't tell right now
                for (Bed b : inside) {
                    if (!ok) Access.cutOff(probe, key, b.access());
                    else if (!Boolean.TRUE.equals(Access.answer(key, b.head(), now))) Access.check(probe, key, b.access());
                    else Access.refresh(probe, key, b.access());
                }
            });
        });
    }

    /** How many of a building's beds the Town Hall tries to path to before calling it out of reach. */
    private static final int BUILDING_TRIES = 6;

    /** The head block of a bed at pos (either half), or null if there's no bed. */
    private static BlockPos bedHead(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BedBlock)) return null;
        return st.getValue(BedBlock.PART) == BedPart.HEAD ? pos.immutable() : pos.relative(st.getValue(BedBlock.FACING)).immutable();
    }
}
