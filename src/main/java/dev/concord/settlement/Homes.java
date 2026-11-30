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
 * allows; beds lining any other structure's working space are makeshift and count half. Villagers
 * get beds longest-serving first, proper beds before makeshift ones.
 */
public final class Homes {
    /** A bed (its head block), how good a home it is (1 or makeshift), and the House it's in, if any. */
    public record Bed(BlockPos head, double quality, BlockPos house) {
    }

    /** One House: its floor, how many it can sleep, how many beds it has, and who lives there. */
    public record House(BlockPos controller, int floorArea, int capacity, int beds, List<String> residents) {
    }

    /** A settlement's housing: each villager's bed (if any), its Houses, and bed counts. */
    public record Result(Map<UUID, Bed> homes, List<House> houses, int proper, int makeshift, int overcrowded) {
        public double housing(UUID villager) {
            Bed b = homes.get(villager);
            return b == null ? 0 : b.quality();
        }
    }

    /** Last known bed per villager, for the sleeping AI; refreshed periodically for loaded settlements. */
    private static final Map<UUID, BlockPos> HOME_OF = new HashMap<>();

    private Homes() {
    }

    public static BlockPos homeOf(UUID villager) {
        return HOME_OF.get(villager);
    }

    /** Works out housing and remembers each villager's bed for the AI. */
    public static Result refresh(ServerLevel level, ConcordData data, Settlement s) {
        Result r = compute(level, data, s);
        for (VillagerRecord v : data.villagersOf(s)) {
            Bed b = r.homes().get(v.id());
            if (b == null) HOME_OF.remove(v.id());
            else HOME_OF.put(v.id(), b.head());
        }
        return r;
    }

    public static Result compute(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<BlockPos> controllers = new ArrayList<>();
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c)) continue;
            Optional<Settlement> owner = data.claimOwner(dim, ChunkPos.asLong(c));
            if (owner.isPresent() && owner.get().id().equals(s.id())) controllers.add(c);
        }
        // Houses first, so a bed shared with another structure counts as the House's.
        controllers.sort(Comparator.comparing((BlockPos c) -> !(level.getBlockState(c).getBlock() instanceof HouseBlock))
                .thenComparing(BlockPos::asLong));

        Set<BlockPos> seen = new LinkedHashSet<>();
        List<Bed> proper = new ArrayList<>();
        List<Bed> makeshift = new ArrayList<>();
        Map<BlockPos, int[]> houseStats = new LinkedHashMap<>();
        int overcrowded = 0;
        double makeshiftQuality = ConcordConfig.MAKESHIFT_HOUSING.get();
        for (BlockPos c : controllers) {
            RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
            if (!room.ok()) continue;
            Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, c));
            List<BlockPos> beds = new ArrayList<>();
            // Beds inside the working space (furniture is part of it) or lining its edge.
            Set<Long> candidates = new java.util.HashSet<>(working);
            candidates.addAll(RoomBoxes.lining(working));
            for (long p : candidates) {
                BlockPos head = bedHead(level, new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p)));
                if (head != null && seen.add(head)) beds.add(head);
            }
            beds.sort(Comparator.comparingLong(BlockPos::asLong));
            if (level.getBlockState(c).getBlock() instanceof HouseBlock) {
                int floor = RoomBoxes.floorArea(working);
                int cap = Housing.capacity(floor, ConcordConfig.HOUSE_FIRST_AREA.get(), ConcordConfig.HOUSE_EXTRA_AREA.get());
                for (int i = 0; i < beds.size(); i++) {
                    if (i < cap) proper.add(new Bed(beds.get(i), 1.0, c));
                    else overcrowded++;
                }
                houseStats.put(c, new int[]{floor, cap, beds.size()});
            } else {
                for (BlockPos b : beds) makeshift.add(new Bed(b, makeshiftQuality, null));
            }
        }

        Map<UUID, Bed> homes = new LinkedHashMap<>();
        Map<BlockPos, List<String>> residents = new HashMap<>();
        List<Bed> all = new ArrayList<>(proper);
        all.addAll(makeshift);
        List<VillagerRecord> villagers = data.villagersOf(s);
        for (int i = 0; i < villagers.size() && i < all.size(); i++) {
            Bed b = all.get(i);
            homes.put(villagers.get(i).id(), b);
            if (b.house() != null) residents.computeIfAbsent(b.house(), k -> new ArrayList<>()).add(villagers.get(i).name());
        }
        List<House> houses = new ArrayList<>();
        houseStats.forEach((c, st) -> houses.add(new House(c, st[0], st[1], st[2], residents.getOrDefault(c, List.of()))));
        return new Result(homes, houses, proper.size(), makeshift.size(), overcrowded);
    }

    /** The head block of a bed at pos (either half), or null if there's no bed. */
    private static BlockPos bedHead(ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof BedBlock)) return null;
        return st.getValue(BedBlock.PART) == BedPart.HEAD ? pos.immutable() : pos.relative(st.getValue(BedBlock.FACING)).immutable();
    }
}
