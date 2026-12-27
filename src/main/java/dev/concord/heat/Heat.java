package dev.concord.heat;

import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.sim.flows.ThermalNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Heat in the world (slice 2 of heat, gas and liquids): once a second, every loaded HeatBody, the
 * rooms they stand in and the outside air become one ThermalNetwork (sim/flows), stepped a second.
 * Bodies that touch exchange heat; every body loses heat to (or takes it from) its room; a room loses heat through its
 * walls to outside (one conductance from the blocks lining it). Outside, a body loses to the air
 * directly. Rooms' temperatures are kept in memory (they start at the outside temperature); a warm
 * room with nothing left heating it cools through its walls all the same, and is forgotten once it's
 * back at the outside's. Numbers are placeholders until balancing.
 */
public final class Heat {
    private Heat() {
    }

    /** W/K through a fire's contact with what it heats. */
    public static final double CONTACT = 150;
    /** A shell's convection to still air (W/m²K) and its emissivity (brick, iron); radiation is taken linear about its temperature each second. */
    private static final double CONVECTION = 10, EMISSIVITY = 0.9, SIGMA = 5.670e-8;

    /** W/K a shell at a temperature loses to air at another: convection plus radiation, linearised. */
    static double shellLoss(double area, double shellK, double airK) {
        return area * (CONVECTION + EMISSIVITY * SIGMA * (shellK * shellK + airK * airK) * (shellK + airK));
    }
    /** Air in a room (J/K a cell: 1.2 kg/m³ × 1005 J/kgK), and the inner skin of its walls (J/K a lining block). */
    private static final double AIR_CELL = 1206, WALL_SKIN = 1e5;

    /** W/K between a room's air and each lining block's inner face: still air's convection and the walls' radiation to one another. */
    private static final double INNER_FACE = 8;

    /** W/K a room loses straight to the outside, with the air it changes (AIR_CHANGES an hour, as its smoke clears). */
    private static double airLoss(Room r) {
        return r.cells * AIR_CELL * AIR_CHANGES / 3600;
    }

    /**
     * A room in the network: its air, which a fire warms in minutes, and its walls' inner skin, which the air warms over
     * hours and which keeps it warm after (they were one body once, and no fire could be felt). The air's node, the walls'.
     */
    private static int[] roomNodes(ThermalNetwork net, Map<Long, Integer> outside, Room r) {
        int out = outside.computeIfAbsent(Math.round(r.ambient * 10), k -> net.fixed(r.ambient));
        double air = ROOM_T.getOrDefault(r.key, r.ambient);
        int a = net.body(r.cells * AIR_CELL, air), w = net.body(r.lining * WALL_SKIN, WALLS_T.getOrDefault(r.key, r.ambient));
        net.link(a, w, r.lining * INNER_FACE);
        net.link(w, out, r.walls);
        net.link(a, out, airLoss(r));
        return new int[]{a, w};
    }

    /** What brings the air of the room at a place to a temperature within a second and holds it there (W; NaN outdoors). */
    public static double toWarm(ServerLevel level, BlockPos pos, double kelvin) {
        Room r = room(level, pos);
        if (r.key == Long.MIN_VALUE) return Double.NaN;
        double air = ROOM_T.getOrDefault(r.key, r.ambient), walls = WALLS_T.getOrDefault(r.key, r.ambient);
        return (kelvin - air) * r.cells * AIR_CELL + (kelvin - walls) * r.lining * INNER_FACE + (kelvin - r.ambient) * airLoss(r);
    }
    /**
     * How long an answer about a place's room stands (ticks): a room 5 s; outdoors 30 s and up to 10 s
     * more by the place (finding there's no room is the dear answer, a flood to the size limit from each
     * face, and a chimney's cells would otherwise all ask again in the same tick). How often stale
     * answers are thrown out, and how long a room nothing asks about is kept.
     */
    private static final long ROOM_FRESH = 100, OUTDOORS_FRESH = 600, OUTDOORS_SPREAD = 200, ROOM_SWEEP = 200, ROOM_KEEP = 1200;
    /** A room nothing heats is forgotten within this of the outside's temperature (K). */
    private static final double ROOM_SETTLED = 0.05;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> BODIES = new HashMap<>();
    /** By room: its air (K), and its walls' inner skin. They come and go together. */
    private static final Map<Long, Double> ROOM_T = new HashMap<>(), WALLS_T = new HashMap<>();

    /** A room as last scanned (key Long.MIN_VALUE: outdoors): open holds its open cells, so a place among them needn't be scanned again. */
    private record Room(long key, int lining, double walls, double ambient, long at, int cells, long[] sample,
                        ResourceKey<Level> dimension, Set<Long> open) {
        boolean fresh(long place, long now) {
            long keep = key != Long.MIN_VALUE ? ROOM_FRESH : OUTDOORS_FRESH + Math.floorMod(Long.hashCode(place * 0x9E3779B97F4A7C15L), (int) OUTDOORS_SPREAD);
            return now >= at && now - at < keep;
        }

        /** One of its cells (null: it has none). */
        BlockPos first() {
            return sample.length == 0 ? null : new BlockPos(RoomScanner.unpackX(sample[0]), RoomScanner.unpackY(sample[0]), RoomScanner.unpackZ(sample[0]));
        }
    }

    /** Air changes an hour in a room (smoke clears at this rate), and the share of smoke that shows. */
    private static final double AIR_CHANGES = 6, SMOKE_SHOWS = 0.002, SMOKE_GONE = 1e-4;
    /** Smoke in each room (kg of flue gas), and what's coming into rooms this second: smoke (kg) and heat (W). */
    private static final Map<Long, Double> ROOM_SMOKE = new HashMap<>();
    /** By dimension: each level's step takes in and clears only its own (another's step cleared them all once). */
    private static final Map<net.minecraft.resources.ResourceKey<Level>, Map<Long, double[]>> INTO_ROOM = new HashMap<>();

    private static Map<Long, double[]> intoRoom(Level level) {
        return INTO_ROOM.computeIfAbsent(level.dimension(), k -> new HashMap<>());
    }
    private static final Map<Long, Room> BY_KEY = new HashMap<>();

    /** The room each place asked about is in, by level; stale answers are swept out (sweep). */
    private static final Map<ResourceKey<Level>, Map<Long, Room>> ROOMS = new HashMap<>();
    private static final Map<ResourceKey<Level>, Long> SWEPT = new HashMap<>();
    /** Each body's heat in (W) and lost to its room (W) over the last second, by position. */
    private static final Map<ResourceKey<Level>, Map<Long, double[]>> FLOWS = new HashMap<>();

    public static void register(IEventBus bus) {
        Flues.register(bus);
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            BODIES.clear();
            FLOWS.clear();
            ROOM_T.clear();
            WALLS_T.clear();
            ROOMS.clear();
            SWEPT.clear();
            ROOM_SMOKE.clear();
            INTO_ROOM.clear();
            BY_KEY.clear();
            Flues.clear();
        });
    }

    public static void add(Level level, BlockPos pos) {
        if (!level.isClientSide) BODIES.computeIfAbsent(level.dimension(), k -> new HashSet<>()).add(pos.immutable());
    }

    public static void remove(Level level, BlockPos pos) {
        if (level.isClientSide) return; // the client unloads chunks too, and in singleplayer shares these maps
        Set<BlockPos> s = BODIES.get(level.dimension());
        if (s != null) s.remove(pos);
    }

    /** The outside air's temperature at a place (K): by its biome, 15 °C on plains, 45 in desert, −5 in snow. */
    public static double ambient(Level level, BlockPos pos) {
        return 273.15 + 25 * level.getBiome(pos).value().getBaseTemperature() - 5;
    }

    /** Flue gas (kg) and heat (W) let out into the air at a place this second; outdoors it's gone. */
    public static void vent(ServerLevel level, BlockPos pos, double kg, double watts) {
        Room r = room(level, pos);
        if (r.key == Long.MIN_VALUE) return;
        double[] in = intoRoom(level).computeIfAbsent(r.key, k -> new double[2]);
        in[0] += kg;
        in[1] += watts;
    }

    /** The share of the air that's smoke at a place (kg of flue gas a kg of air); 0 outdoors. */
    public static double smoke(ServerLevel level, BlockPos pos) {
        Room r = room(level, pos);
        if (r.key == Long.MIN_VALUE || r.cells == 0) return 0;
        return Math.min(1, ROOM_SMOKE.getOrDefault(r.key, 0.0) / (r.cells * 1.2));
    }

    /** Whether a place is in a room. */
    public static boolean indoors(ServerLevel level, BlockPos pos) {
        return room(level, pos).key != Long.MIN_VALUE;
    }

    /** The loaded heat bodies of a level: a copy, as looking one up can load another (and add it). */
    public static java.util.List<BlockPos> bodies(Level level) {
        return new java.util.ArrayList<>(BODIES.getOrDefault(level.dimension(), Set.of()));
    }

    /** A room's temperature now (K), or the outside's where it isn't in one. */
    public static double roomTemperature(ServerLevel level, BlockPos pos) {
        Room r = room(level, pos);
        return r.key == Long.MIN_VALUE ? r.ambient : ROOM_T.getOrDefault(r.key, r.ambient);
    }

    /** A body's readings for the thermometer's popup or its own chart (null if there's no heat body there). */
    public static dev.concord.network.HeatReadingPayload reading(ServerLevel level, BlockPos pos, boolean open) {
        if (!(level.getBlockEntity(pos) instanceof HeatBody b)) return null;
        double[] f = FLOWS.getOrDefault(level.dimension(), Map.of()).getOrDefault(pos.asLong(), new double[2]);
        java.util.List<Float> nums = java.util.List.of((float) (b.temperature() - 273.15), (float) f[0], (float) f[1],
                (float) (roomTemperature(level, pos) - 273.15), (float) b.minimum());
        java.util.List<dev.concord.network.HeatReadingPayload.Series> series = new java.util.ArrayList<>();
        float[][] h = b.history();
        series.add(line(b.fire() ? "fire" : "body", 0xFFE8742A, "°C", h[0], h[1]));
        if (b.fire()) {
            // What it heats, on the same axis, with that body's least °C.
            for (Direction d : Direction.values()) {
                if (level.getBlockEntity(pos.relative(d)) instanceof HeatBody other && !other.fire()) {
                    float[][] o = other.history();
                    series.add(line("heated", 0xFFFFD27F, "°C", o[0], o[1]));
                    nums = java.util.List.of(nums.get(0), nums.get(1), nums.get(2), nums.get(3), (float) other.minimum());
                    break;
                }
            }
            if (h.length > 2) series.add(line("burning", 0xFFB0B0B0, "kg/h", h[0], h[2]));
            if (h.length > 3 && b instanceof dev.concord.block.FireboxBlockEntity fb && fb.flued()) series.add(line("draught", 0xFF7FB4FF, "Pa", h[0], h[3]));
        }
        return new dev.concord.network.HeatReadingPayload(pos, level.getBlockState(pos).getBlock().getDescriptionId(), 0, nums, series, open);
    }

    public static dev.concord.network.HeatReadingPayload.Series line(String key, int colour, String unit, float[] times, float[] values) {
        java.util.List<Float> t = new java.util.ArrayList<>(times.length), v = new java.util.ArrayList<>(values.length);
        for (int i = 0; i < times.length; i++) {
            t.add(times[i]);
            v.add(values[i]);
        }
        return new dev.concord.network.HeatReadingPayload.Series(key, colour, unit, t, v);
    }

    /** Sends a body's readings to a player (open: show the thermometer's popup). */
    public static void sendReading(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos pos, boolean open) {
        var r = reading(level, pos, open);
        if (r != null) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, r);
    }

    /** W/K through one lining block (a 1 m² face), from the room's air to outside: glass leaks most, wool least. */
    private static double wall(BlockState s) {
        if (s.is(BlockTags.WOOL)) return 0.5;
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS)) return 1.5;
        if (s.getBlock() instanceof net.minecraft.world.level.block.DoorBlock) return 3;
        if (s.getSoundType() == net.minecraft.world.level.block.SoundType.GLASS) return 5;
        return 2.5;
    }

    private static Room room(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime(), place = pos.asLong();
        Map<Long, Room> asked = ROOMS.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        Room r = asked.get(place);
        if (r != null && r.fresh(place, now)) return r;
        // An open cell of a room scanned lately is in that room: no flood for it.
        long cell = RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ());
        for (Room known : BY_KEY.values()) {
            if (known.dimension == level.dimension() && known.fresh(place, now) && known.open.contains(cell)) {
                asked.put(place, known);
                return known;
            }
        }
        double ambient = ambient(level, pos);
        RoomScanner.Result found = dev.concord.settlement.RoomCheck.anywhere(level, pos, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        // A sealed space holds heat and smoke as well as a room with a door does.
        if (!found.ok() && found.outcome() != RoomScanner.Outcome.NO_DOOR) {
            r = new Room(Long.MIN_VALUE, 0, 0, ambient, now, 0, new long[0], level.dimension(), Set.of());
        } else {
            double walls = 0;
            Set<Long> lining = RoomBoxes.lining(found.cells());
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (long c : lining) {
                p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
                double through = wall(level.getBlockState(p));
                walls += 1 / (1 / through - 1 / INNER_FACE); // from the inner face on
            }
            long key = java.util.Collections.min(found.cells());
            java.util.List<Long> all = new java.util.ArrayList<>(found.cells());
            java.util.Collections.shuffle(all, new java.util.Random(key));
            long[] sample = all.stream().limit(64).mapToLong(Long::longValue).toArray();
            r = new Room(key, lining.size(), walls, ambient, now, found.cells().size(), sample,
                    level.dimension(), found.cells());
            BY_KEY.put(key, r);
        }
        asked.put(place, r);
        return r;
    }

    /** Every so often: answers gone stale are thrown out, and rooms nothing has asked about for a while that hold no heat or smoke. */
    private static void sweep(ServerLevel level) {
        long now = level.getGameTime();
        Long last = SWEPT.get(level.dimension());
        if (last != null && now >= last && now - last < ROOM_SWEEP) return;
        SWEPT.put(level.dimension(), now);
        Map<Long, Room> asked = ROOMS.get(level.dimension());
        if (asked != null) asked.entrySet().removeIf(e -> !e.getValue().fresh(e.getKey(), now));
        BY_KEY.values().removeIf(r -> r.dimension == level.dimension() && !(now >= r.at && now - r.at < ROOM_KEEP)
                && !ROOM_T.containsKey(r.key) && !ROOM_SMOKE.containsKey(r.key));
    }

    /** Once a second (TickSchedule.HEAT). */
    public static void step(ServerLevel level) {
        sweep(level);
        Set<BlockPos> at = BODIES.get(level.dimension());
        if (at == null || at.isEmpty()) {
            // No bodies: only rooms still warm from one are left to cool (and creative gas feeds' flues run).
            if (Flues.hasFeeds(level)) Flues.step(level);
            if (ROOM_T.isEmpty()) {
                smoke(level);
                return;
            }
            at = Set.of();
        } else {
            Flues.step(level);
        }
        ThermalNetwork net = new ThermalNetwork();
        Map<BlockPos, Integer> node = new HashMap<>();
        Map<BlockPos, HeatBody> bodies = new HashMap<>();
        for (BlockPos p : new java.util.ArrayList<>(at)) {
            if (!level.isLoaded(p)) continue;
            if (!(level.getBlockEntity(p) instanceof HeatBody b)) {
                remove(level, p);
                continue;
            }
            bodies.put(p, b);
            // A held body (a boiling drum) stays at its temperature; what comes in is told to it after.
            node.put(p, b.held() ? net.fixed(b.temperature()) : net.body(b.capacity(), b.temperature()));
        }
        // Each block a body fills, by the body (a boiler fills its whole shell; the rest only their own block).
        Map<BlockPos, BlockPos> owner = new HashMap<>();
        for (var e : bodies.entrySet()) {
            java.util.Collection<BlockPos> cs = e.getValue().cells();
            if (cs == null) owner.putIfAbsent(e.getKey(), e.getKey());
            else for (BlockPos c : cs) owner.putIfAbsent(c.immutable(), e.getKey());
        }
        Map<Long, int[]> rooms = new HashMap<>(); // a room's air node, its walls'
        Map<Long, Integer> outside = new HashMap<>();
        Map<BlockPos, Integer> lossLink = new HashMap<>();
        Map<BlockPos, int[]> shells = new HashMap<>(); // shell node, lining link, shell's loss link
        java.util.List<int[]> contacts = new java.util.ArrayList<>(); // one body's node, the other's, their link
        // Each body's heat this second, asked once: an oven or kiln steps its burn in heatIn and a heating
        // wall gives its heat there, so asking again for the readout burnt and gave twice a second.
        Map<BlockPos, Double> made = new HashMap<>();
        for (var e : bodies.entrySet()) {
            BlockPos p = e.getKey();
            HeatBody b = e.getValue();
            int n = node.get(p);
            double heat = b.heatIn();
            made.put(p, heat);
            net.heat(n, heat);
            Room r = room(level, p);
            int air;
            if (r.key == Long.MIN_VALUE) {
                air = outside.computeIfAbsent(Math.round(r.ambient * 10), k -> net.fixed(r.ambient));
            } else {
                air = rooms.computeIfAbsent(r.key, k -> roomNodes(net, outside, r))[0];
            }
            lossLink.put(p, net.link(n, air, b.loss()));
            HeatBody.Shell sh = b.shell();
            if (sh != null) {
                int sn = net.body(sh.capacity(), sh.temperature());
                shells.put(p, new int[]{sn, net.link(n, sn, sh.lining()), net.link(sn, air, shellLoss(sh.surface(), sh.temperature(), net.temperature(air)))});
            }
            if (b.exhaust() > 0) net.link(n, outside.computeIfAbsent(Math.round(r.ambient * 10), k -> net.fixed(r.ambient)), b.exhaust());
            if (b instanceof dev.concord.block.FireboxBlockEntity f && f.burning() > 0 && f.spill() > 0) vent(level, p, f.burning() * f.spill(), 0);
        }
        // Bodies touching exchange heat, whatever they are, a link for each face they share (each pair
        // of blocks once: the three faces looked at from each block); the blocks are kept for held bodies.
        java.util.List<BlockPos[]> touching = new java.util.ArrayList<>();
        for (var e : owner.entrySet()) {
            for (Direction d : new Direction[]{Direction.UP, Direction.SOUTH, Direction.EAST}) {
                BlockPos q = e.getKey().relative(d);
                BlockPos other = owner.get(q);
                if (other == null || other.equals(e.getValue())) continue;
                int a = node.get(e.getValue()), c = node.get(other);
                double k = Math.min(bodies.get(e.getValue()).contact(), bodies.get(other).contact());
                contacts.add(new int[]{a, c, net.link(a, c, k)});
                touching.add(new BlockPos[]{e.getKey(), q});
            }
        }
        // Heat let into rooms (flue pipes' walls, vents): rooms with no body in them get a node too.
        for (var e : intoRoom(level).entrySet()) {
            Room r = BY_KEY.get(e.getKey());
            if (r == null || e.getValue()[1] == 0) continue;
            int a = rooms.computeIfAbsent(r.key, k -> roomNodes(net, outside, r))[0];
            net.heat(a, e.getValue()[1]);
        }
        // A room nothing heats this second still loses through its walls, as it would with a body in it:
        // else it kept the temperature its last fire left it at for good.
        Map<Long, int[]> idle = new HashMap<>();
        for (var it = ROOM_T.entrySet().iterator(); it.hasNext(); ) {
            long key = it.next().getKey();
            if (rooms.containsKey(key)) continue;
            Room was = BY_KEY.get(key);
            BlockPos in = was == null ? null : was.first();
            if (in == null) {
                it.remove();
                WALLS_T.remove(key);
                continue;
            }
            if (was.dimension != level.dimension() || !level.isLoaded(in)) continue; // another level's, or unloaded: it waits
            // Opened up or rebuilt, its warmth is gone with its air.
            if (room(level, in).key != key) {
                it.remove();
                WALLS_T.remove(key);
                continue;
            }
            Room r = BY_KEY.get(key);
            idle.put(key, roomNodes(net, outside, r));
        }
        if (node.isEmpty() && rooms.isEmpty() && idle.isEmpty()) {
            smoke(level);
            return;
        }
        net.step(1);
        for (var e : bodies.entrySet()) e.getValue().temperature(net.temperature(node.get(e.getKey())));
        shells.forEach((p, sh) -> bodies.get(p).shell().temperature(net.temperature(sh[0])));
        rooms.forEach((key, n) -> {
            ROOM_T.put(key, net.temperature(n[0]));
            WALLS_T.put(key, net.temperature(n[1]));
        });
        idle.forEach((key, n) -> {
            double ambient = BY_KEY.get(key).ambient;
            if (Math.abs(net.temperature(n[0]) - ambient) < ROOM_SETTLED && Math.abs(net.temperature(n[1]) - ambient) < ROOM_SETTLED) {
                ROOM_T.remove(key);
                WALLS_T.remove(key);
            } else {
                ROOM_T.put(key, net.temperature(n[0]));
                WALLS_T.put(key, net.temperature(n[1]));
            }
        });
        Map<Long, double[]> flows = new HashMap<>();
        Map<Integer, Double> into = new HashMap<>();
        // Heat in by contact: what came across, to whichever side it came.
        for (int[] c : contacts) {
            double f = net.flow(c[2]);
            into.merge(f >= 0 ? c[1] : c[0], Math.abs(f), Double::sum);
        }
        for (var e : bodies.entrySet()) {
            int n = node.get(e.getKey());
            double in = into.getOrDefault(n, 0.0) + Math.max(0, made.getOrDefault(e.getKey(), 0.0));
            int[] sh = shells.get(e.getKey());
            flows.put(e.getKey().asLong(), new double[]{in, net.flow(lossLink.get(e.getKey())) + (sh == null ? 0 : net.flow(sh[2]))});
        }
        FLOWS.put(level.dimension(), flows);
        // Held bodies: what came into each of their blocks, and what they lost to their rooms.
        Map<BlockPos, Map<BlockPos, Double>> byCell = new HashMap<>();
        for (int i = 0; i < contacts.size(); i++) {
            double f = net.flow(contacts.get(i)[2]); // positive: from the first block to the second
            BlockPos[] t = touching.get(i);
            BlockPos first = owner.get(t[0]), second = owner.get(t[1]);
            if (bodies.get(second).held()) byCell.computeIfAbsent(second, k -> new HashMap<>()).merge(t[1], f, Double::sum);
            if (bodies.get(first).held()) byCell.computeIfAbsent(first, k -> new HashMap<>()).merge(t[0], -f, Double::sum);
        }
        for (var e : bodies.entrySet()) {
            if (!e.getValue().held()) continue;
            int[] sh = shells.get(e.getKey());
            double lost = net.flow(lossLink.get(e.getKey())) + (sh == null ? 0 : net.flow(sh[2]));
            e.getValue().took(byCell.getOrDefault(e.getKey(), Map.of()), lost);
        }
        for (HeatBody b : bodies.values()) b.heated(1);
        smoke(level);
    }

    /** Smoke let into rooms joins what's there, a room's air changes take some out, and a smoky room shows it. */
    private static void smoke(ServerLevel level) {
        double keep = Math.exp(-AIR_CHANGES / 3600);
        Map<Long, double[]> into = intoRoom(level);
        for (var e : into.entrySet()) if (e.getValue()[0] > 0) ROOM_SMOKE.merge(e.getKey(), e.getValue()[0], Double::sum);
        into.clear();
        var it = ROOM_SMOKE.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Room r = BY_KEY.get(e.getKey());
            if (r != null && r.dimension != level.dimension()) continue; // another level's: it clears on that level's second
            double kg = e.getValue() * keep;
            if (r != null && r.sample.length > 0) {
                // A room that's been opened up or rebuilt lets its smoke out.
                BlockPos at = r.first();
                if (level.isLoaded(at) && room(level, at).key != r.key) r = null;
            }
            if (r == null || kg < 1e-4 || kg / Math.max(1, r.cells * 1.2) < SMOKE_GONE) {
                it.remove();
                continue;
            }
            e.setValue(kg);
            double share = kg / Math.max(1, r.cells * 1.2);
            if (share < SMOKE_SHOWS || r.sample.length == 0) continue;
            long first = r.sample[0];
            if (!level.isLoaded(new BlockPos(RoomScanner.unpackX(first), RoomScanner.unpackY(first), RoomScanner.unpackZ(first)))) continue;
            int puffs = (int) Math.min(16, Math.ceil(share * 400));
            var rand = level.getRandom();
            for (int i = 0; i < puffs; i++) {
                long c = r.sample[rand.nextInt(r.sample.length)];
                level.sendParticles(share > 0.02 ? net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE : net.minecraft.core.particles.ParticleTypes.SMOKE,
                        RoomScanner.unpackX(c) + rand.nextDouble(), RoomScanner.unpackY(c) + rand.nextDouble(), RoomScanner.unpackZ(c) + rand.nextDouble(),
                        1, 0, 0.02, 0, 0.005);
            }
        }
    }
}
