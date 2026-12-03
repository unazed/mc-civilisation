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
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Heat in the world (slice 2 of heat, gas and liquids): once a second, every loaded HeatBody, the
 * rooms they stand in and the outside air become one ThermalNetwork (sim/flows), stepped a second.
 * A fire heats what touches it; every body loses heat to its room; a room loses heat through its
 * walls to outside (one conductance from the blocks lining it). Outside, a body loses to the air
 * directly. Rooms' temperatures are kept in memory (they start at the outside temperature).
 * Numbers are placeholders until balancing.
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
    private static final long ROOM_FRESH = 100;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> BODIES = new HashMap<>();
    private static final Map<Long, Double> ROOM_T = new HashMap<>();

    private record Room(long key, double capacity, double walls, double ambient, long at, int cells, long[] sample) {
    }

    /** Air changes an hour in a room (smoke clears at this rate), and the share of smoke that shows. */
    private static final double AIR_CHANGES = 6, SMOKE_SHOWS = 0.002, SMOKE_GONE = 1e-4;
    /** Smoke in each room (kg of flue gas), and what's coming into rooms this second: smoke (kg) and heat (W). */
    private static final Map<Long, Double> ROOM_SMOKE = new HashMap<>();
    private static final Map<Long, double[]> INTO_ROOM = new HashMap<>();
    private static final Map<Long, Room> BY_KEY = new HashMap<>();

    private static final Map<Long, Room> ROOMS = new HashMap<>();
    /** Each body's heat in (W) and lost to its room (W) over the last second, by position. */
    private static final Map<ResourceKey<Level>, Map<Long, double[]>> FLOWS = new HashMap<>();

    public static void register(IEventBus bus) {
        Flues.register(bus);
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl && sl.getGameTime() % 20 == 7) step(sl);
        });
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            BODIES.clear();
            FLOWS.clear();
            ROOM_T.clear();
            ROOMS.clear();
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
        double[] in = INTO_ROOM.computeIfAbsent(r.key, k -> new double[2]);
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
    static java.util.List<BlockPos> bodies(Level level) {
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

    static dev.concord.network.HeatReadingPayload.Series line(String key, int colour, String unit, float[] times, float[] values) {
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

    /** W/K through one lining block (a 1 m² face): glass leaks most, wool least. */
    private static double wall(BlockState s) {
        if (s.is(BlockTags.WOOL)) return 0.5;
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS)) return 1.5;
        if (s.getBlock() instanceof net.minecraft.world.level.block.DoorBlock) return 3;
        if (s.getSoundType() == net.minecraft.world.level.block.SoundType.GLASS) return 5;
        return 2.5;
    }

    private static Room room(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        Room r = ROOMS.get(pos.asLong());
        if (r != null && now >= r.at && now - r.at < ROOM_FRESH) return r;
        double ambient = ambient(level, pos);
        RoomScanner.Result found = dev.concord.settlement.RoomCheck.anywhere(level, pos, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        // A sealed space holds heat and smoke as well as a room with a door does.
        if (!found.ok() && found.outcome() != RoomScanner.Outcome.NO_DOOR) {
            r = new Room(Long.MIN_VALUE, 0, 0, ambient, now, 0, new long[0]);
        } else {
            double walls = 0;
            Set<Long> lining = RoomBoxes.lining(found.cells());
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (long c : lining) {
                p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
                walls += wall(level.getBlockState(p));
            }
            long key = java.util.Collections.min(found.cells());
            java.util.List<Long> all = new java.util.ArrayList<>(found.cells());
            java.util.Collections.shuffle(all, new java.util.Random(key));
            long[] sample = all.stream().limit(64).mapToLong(Long::longValue).toArray();
            r = new Room(key, found.cells().size() * AIR_CELL + lining.size() * WALL_SKIN, walls, ambient, now, found.cells().size(), sample);
            BY_KEY.put(key, r);
        }
        ROOMS.put(pos.asLong(), r);
        return r;
    }

    private static void step(ServerLevel level) {
        Set<BlockPos> at = BODIES.get(level.dimension());
        if (at == null || at.isEmpty()) {
            smoke(level);
            return;
        }
        Flues.step(level);
        ThermalNetwork net = new ThermalNetwork();
        Map<BlockPos, Integer> node = new HashMap<>();
        Map<BlockPos, HeatBody> bodies = new HashMap<>();
        for (BlockPos p : new java.util.ArrayList<>(at)) {
            if (!level.isLoaded(p)) continue;
            if (!(level.getBlockEntity(p) instanceof HeatBody b)) {
                at.remove(p);
                continue;
            }
            bodies.put(p, b);
            node.put(p, net.body(b.capacity(), b.temperature()));
        }
        Map<Long, Integer> rooms = new HashMap<>();
        Map<Long, Integer> outside = new HashMap<>();
        Map<BlockPos, Integer> lossLink = new HashMap<>();
        Map<BlockPos, int[]> shells = new HashMap<>(); // shell node, lining link, shell's loss link
        java.util.List<int[]> contacts = new java.util.ArrayList<>(); // fire node, heated node, link
        for (var e : bodies.entrySet()) {
            BlockPos p = e.getKey();
            HeatBody b = e.getValue();
            int n = node.get(p);
            net.heat(n, b.heatIn());
            Room r = room(level, p);
            int air;
            if (r.key == Long.MIN_VALUE) {
                air = outside.computeIfAbsent(Math.round(r.ambient * 10), k -> net.fixed(r.ambient));
            } else {
                air = rooms.computeIfAbsent(r.key, k -> {
                    int a = net.body(r.capacity, ROOM_T.getOrDefault(r.key, r.ambient));
                    net.link(a, outside.computeIfAbsent(Math.round(r.ambient * 10), j -> net.fixed(r.ambient)), r.walls);
                    return a;
                });
            }
            lossLink.put(p, net.link(n, air, b.loss()));
            HeatBody.Shell sh = b.shell();
            if (sh != null) {
                int sn = net.body(sh.capacity(), sh.temperature());
                shells.put(p, new int[]{sn, net.link(n, sn, sh.lining()), net.link(sn, air, shellLoss(sh.surface(), sh.temperature(), net.temperature(air)))});
            }
            if (b.exhaust() > 0) net.link(n, outside.computeIfAbsent(Math.round(r.ambient * 10), k -> net.fixed(r.ambient)), b.exhaust());
            if (b instanceof dev.concord.block.FireboxBlockEntity f && f.burning() > 0 && f.spill() > 0) vent(level, p, f.burning() * f.spill(), 0);
            if (!b.fire()) continue;
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                HeatBody other = bodies.get(q);
                if (other != null && !other.fire()) contacts.add(new int[]{n, node.get(q), net.link(n, node.get(q), CONTACT)});
            }
        }
        // Heat let into rooms (flue pipes' walls, vents): rooms with no body in them get a node too.
        for (var e : INTO_ROOM.entrySet()) {
            Room r = BY_KEY.get(e.getKey());
            if (r == null || e.getValue()[1] == 0) continue;
            int a = rooms.computeIfAbsent(r.key, k -> {
                int x = net.body(r.capacity, ROOM_T.getOrDefault(r.key, r.ambient));
                net.link(x, outside.computeIfAbsent(Math.round(r.ambient * 10), j -> net.fixed(r.ambient)), r.walls);
                return x;
            });
            net.heat(a, e.getValue()[1]);
        }
        net.step(1);
        for (var e : bodies.entrySet()) e.getValue().temperature(net.temperature(node.get(e.getKey())));
        shells.forEach((p, sh) -> bodies.get(p).shell().temperature(net.temperature(sh[0])));
        rooms.forEach((key, n) -> ROOM_T.put(key, net.temperature(n)));
        Map<Long, double[]> flows = new HashMap<>();
        Map<Integer, Double> into = new HashMap<>();
        for (int[] c : contacts) into.merge(c[1], net.flow(c[2]), Double::sum);
        for (var e : bodies.entrySet()) {
            int n = node.get(e.getKey());
            double in = into.getOrDefault(n, 0.0) + Math.max(0, e.getValue().heatIn());
            int[] sh = shells.get(e.getKey());
            flows.put(e.getKey().asLong(), new double[]{in, net.flow(lossLink.get(e.getKey())) + (sh == null ? 0 : net.flow(sh[2]))});
        }
        FLOWS.put(level.dimension(), flows);
        for (HeatBody b : bodies.values()) b.heated(1);
        smoke(level);
    }

    /** Smoke let into rooms joins what's there, a room's air changes take some out, and a smoky room shows it. */
    private static void smoke(ServerLevel level) {
        double keep = Math.exp(-AIR_CHANGES / 3600);
        for (var e : INTO_ROOM.entrySet()) if (e.getValue()[0] > 0) ROOM_SMOKE.merge(e.getKey(), e.getValue()[0], Double::sum);
        INTO_ROOM.clear();
        var it = ROOM_SMOKE.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            double kg = e.getValue() * keep;
            Room r = BY_KEY.get(e.getKey());
            if (r != null && r.sample.length > 0) {
                // A room that's been opened up or rebuilt lets its smoke out.
                long c = r.sample[0];
                BlockPos at = new BlockPos(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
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
