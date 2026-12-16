package dev.concord.settlement;

import dev.concord.block.PenBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.PenViewPayload;
import dev.concord.sim.Husbandry;
import dev.concord.sim.Timed;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pens in the world (sim/Husbandry has the rules): the ground a pen's fence encloses, looked at
 * every five seconds at most or when a block near it changes, and the animals standing on it. A
 * pen adopts what's inside: nothing is tagged, an animal is the pen's while it's on its ground.
 */
public final class Pens {
    private Pens() {
    }

    public static boolean isPen(Level level, BlockPos pos) {
        return StructureKinds.ofController(level.getBlockState(pos).getBlock()) == StructureKinds.PEN;
    }

    /** The ground in front of a pen's block: where its ground is followed from. */
    public static BlockPos front(Level level, BlockPos pen) {
        return pen.relative(level.getBlockState(pen).getValue(PenBlock.FACING));
    }

    // ---- the ground as it stands ----

    private static boolean fence(BlockState st) {
        return st.is(BlockTags.FENCES) || st.is(BlockTags.WALLS) || st.is(BlockTags.FENCE_GATES);
    }

    /** Husbandry.World for a pen: offsets from the ground in front of its block. A gate counts shut: it's a fence either way. */
    private static int ground(ServerLevel level, BlockPos from, int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int ax = from.getX() + x, ay = from.getY() + y, az = from.getZ() + z;
        if (!level.isLoaded(p.set(ax, ay, az))) return Husbandry.BLOCKED;
        for (int l = ay + 1; l >= ay - 4; l--) {
            BlockState st = level.getBlockState(p.set(ax, l, az));
            if (fence(st)) return Husbandry.FENCE;
            if (st.getBlock() instanceof PenBlock || !st.getFluidState().isEmpty()) return Husbandry.BLOCKED;
            VoxelShape shape = st.getCollisionShape(level, p);
            if (shape.isEmpty()) continue;
            if (shape.max(net.minecraft.core.Direction.Axis.Y) > 1.0) return Husbandry.FENCE; // anything else too tall to hop
            if (l == ay + 1) return Husbandry.BLOCKED; // a rise of two, or something at head height
            if (l == ay && !level.getBlockState(p.set(ax, ay + 2, az)).getCollisionShape(level, p).isEmpty()) return Husbandry.BLOCKED;
            return l + 1 - from.getY();
        }
        return Husbandry.BLOCKED; // a drop too far
    }

    /** A pen as last looked at: its ground and gaps in the world. */
    public record Seen(Husbandry.Pen pen, List<BlockPos> ground, List<BlockPos> gaps) {
    }

    private static final Timed<Seen> SCANS = new Timed<>(100);
    private static final Seen NONE = new Seen(new Husbandry.Pen(List.of(), List.of(), false), List.of(), List.of());

    public static Seen scan(ServerLevel level, BlockPos pen) {
        if (!isPen(level, pen)) return NONE;
        return SCANS.get(SettlementService.dimensionId(level), pen.asLong(), level.getGameTime(), was -> {
            BlockPos from = front(level, pen);
            Husbandry.Pen found = Husbandry.scan((x, y, z) -> ground(level, from, x, y, z));
            List<BlockPos> ground = new ArrayList<>(), gaps = new ArrayList<>();
            for (int[] c : found.ground()) ground.add(from.offset(c[0], c[1], c[2]));
            for (int[] c : found.gaps()) gaps.add(from.offset(c[0], c[1], c[2]));
            return new Seen(found, List.copyOf(ground), List.copyOf(gaps));
        });
    }

    public static void forget(Level level, BlockPos pen) {
        SCANS.forget(SettlementService.dimensionId(level), pen.asLong());
    }

    /** A block changed: any pen near enough to have it in its fence looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Husbandry.RANGE + 3;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos s = BlockPos.of(p);
            return Math.abs(s.getX() - pos.getX()) <= r && Math.abs(s.getZ() - pos.getZ()) <= r;
        });
    }

    /** "none" (nowhere to stand in front of it), "open", or "pen". */
    public static String state(ServerLevel level, BlockPos pen) {
        Husbandry.Pen p = scan(level, pen).pen();
        return p.open() ? "open" : p.ground().isEmpty() ? "none" : "pen";
    }

    // ---- its animals ----

    /** The animals standing on a pen's ground, by kind, in Husbandry's order (kinds it has none of left out). Empty while it's open. */
    public static Map<Husbandry.Kind, List<Animal>> herd(ServerLevel level, BlockPos pen) {
        Seen seen = scan(level, pen);
        Map<Husbandry.Kind, List<Animal>> out = new LinkedHashMap<>();
        if (!seen.pen().enclosed()) return out;
        Map<Long, Integer> heights = new HashMap<>();
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (BlockPos g : seen.ground()) {
            heights.put(column(g.getX(), g.getZ()), g.getY());
            x0 = Math.min(x0, g.getX());
            y0 = Math.min(y0, g.getY());
            z0 = Math.min(z0, g.getZ());
            x1 = Math.max(x1, g.getX());
            y1 = Math.max(y1, g.getY());
            z1 = Math.max(z1, g.getZ());
        }
        Map<Husbandry.Kind, List<Animal>> by = new HashMap<>();
        for (Animal a : level.getEntitiesOfClass(Animal.class, new AABB(x0, y0 - 1, z0, x1 + 1, y1 + 3, z1 + 1), Animal::isAlive)) {
            Husbandry.Kind kind = Husbandry.byEntity(BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).toString());
            Integer h = heights.get(column(a.getBlockX(), a.getBlockZ()));
            if (kind == null || h == null || Math.abs(a.getBlockY() - h) > 2) continue;
            by.computeIfAbsent(kind, k -> new ArrayList<>()).add(a);
        }
        for (Husbandry.Kind k : Husbandry.KINDS) if (by.containsKey(k)) out.put(k, by.get(k));
        return out;
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    // ---- the Buildings page, the screen ----

    static final KindRules.Standing STANDING = (level, data, s, c, homes) -> {
        Seen seen = scan(level, c);
        if (seen.pen().open()) return new KindRules.Status("pen_open", false);
        if (seen.ground().isEmpty()) return new KindRules.Status("pen_none", false);
        int animals = 0;
        for (List<Animal> l : herd(level, c).values()) animals += l.size();
        return new KindRules.Status("pen|" + animals, true);
    };

    public static PenViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos pen) {
        Seen seen = scan(level, pen);
        List<PenViewPayload.Row> rows = new ArrayList<>();
        herd(level, pen).forEach((kind, animals) -> {
            int young = 0;
            for (Animal a : animals) if (a.isBaby()) young++;
            rows.add(new PenViewPayload.Row(kind.id(), animals.size() - young, young));
        });
        return new PenViewPayload(pen, new FarmViewPayload.Place(s.name(), data.structureName(SettlementService.dimensionId(level), pen)),
                state(level, pen), seen.gaps(), seen.ground().size(), rows);
    }
}
