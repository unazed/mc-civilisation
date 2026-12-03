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
    /** Air in a room (J/K a cell: 1.2 kg/m³ × 1005 J/kgK), and the inner skin of its walls (J/K a lining block). */
    private static final double AIR_CELL = 1206, WALL_SKIN = 1e5;
    private static final long ROOM_FRESH = 100;

    private static final Map<ResourceKey<Level>, Set<BlockPos>> BODIES = new HashMap<>();
    private static final Map<Long, Double> ROOM_T = new HashMap<>();

    private record Room(long key, double capacity, double walls, double ambient, long at) {
    }

    private static final Map<Long, Room> ROOMS = new HashMap<>();

    public static void register(IEventBus bus) {
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel sl && sl.getGameTime() % 20 == 7) step(sl);
        });
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            BODIES.clear();
            ROOM_T.clear();
            ROOMS.clear();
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

    /** A room's temperature now (K), or the outside's where it isn't in one. */
    public static double roomTemperature(ServerLevel level, BlockPos pos) {
        Room r = room(level, pos);
        return r.key == Long.MIN_VALUE ? r.ambient : ROOM_T.getOrDefault(r.key, r.ambient);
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
        RoomScanner.Result found = dev.concord.settlement.RoomCheck.around(level, pos, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!found.ok()) {
            r = new Room(Long.MIN_VALUE, 0, 0, ambient, now);
        } else {
            double walls = 0;
            Set<Long> lining = RoomBoxes.lining(found.cells());
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (long c : lining) {
                p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
                walls += wall(level.getBlockState(p));
            }
            long key = java.util.Collections.min(found.cells());
            r = new Room(key, found.cells().size() * AIR_CELL + lining.size() * WALL_SKIN, walls, ambient, now);
        }
        ROOMS.put(pos.asLong(), r);
        return r;
    }

    private static void step(ServerLevel level) {
        Set<BlockPos> at = BODIES.get(level.dimension());
        if (at == null || at.isEmpty()) return;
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
            net.link(n, air, b.loss());
            if (!b.fire()) continue;
            for (Direction d : Direction.values()) {
                BlockPos q = p.relative(d);
                HeatBody other = bodies.get(q);
                if (other != null && !other.fire()) net.link(n, node.get(q), CONTACT);
            }
        }
        net.step(1);
        for (var e : bodies.entrySet()) e.getValue().temperature(net.temperature(node.get(e.getKey())));
        rooms.forEach((key, n) -> ROOM_T.put(key, net.temperature(n)));
        for (HeatBody b : bodies.values()) b.heated(1);
    }
}
