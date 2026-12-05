package dev.concord.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Fireboxes side by side in a layer are one grate (the owner's call, 2026-12-05): one bed of fuel,
 * one fuel and ash store, one fire, burning across all of them as their air lets it. Each block is
 * still its own heat body (what it touches it heats), and its own flue opening. The lead (the lowest
 * position) keeps what the grate holds. Found by flooding face to face on the level, kept per level
 * until a firebox anywhere in it comes or goes.
 */
public final class Grates {
    private Grates() {
    }

    /** The most blocks one grate is looked for in (a big boiler's floor). */
    public static final int MOST = 64;

    private static final Map<Level, Map<Long, List<FireboxBlockEntity>>> FOUND = new WeakHashMap<>();

    /** A firebox's grate, lead first; just itself on a client or with nothing beside it. */
    public static List<FireboxBlockEntity> of(FireboxBlockEntity f) {
        Level level = f.getLevel();
        if (level == null || level.isClientSide || f.isRemoved()) return List.of(f);
        Map<Long, List<FireboxBlockEntity>> found = FOUND.computeIfAbsent(level, l -> new HashMap<>());
        List<FireboxBlockEntity> g = found.get(f.getBlockPos().asLong());
        if (g != null) return g;
        g = flood(level, f, found);
        for (FireboxBlockEntity m : g) found.put(m.getBlockPos().asLong(), g);
        return g;
    }

    /** A firebox came or went: every grate in its level is found again when next asked. */
    public static void changed(Level level) {
        if (level == null || level.isClientSide) return;
        Map<Long, List<FireboxBlockEntity>> found = FOUND.get(level);
        if (found != null) found.clear();
    }

    /**
     * The grate from a start: face-joined fireboxes in its layer, up to MOST, none already in another
     * grate (past MOST a layer is more than one, the same whoever asks first), and only those whose
     * chunk has the start's claim (or both none): a firebox set against a settlement's from outside
     * its claim isn't joined, so it can't become the lead and take the grate's fuel.
     */
    private static List<FireboxBlockEntity> flood(Level level, FireboxBlockEntity start, Map<Long, List<FireboxBlockEntity>> taken) {
        java.util.function.LongFunction<Object> owner = claims(level);
        Object mine = owner.apply(net.minecraft.world.level.ChunkPos.asLong(start.getBlockPos()));
        List<FireboxBlockEntity> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        seen.add(start.getBlockPos());
        todo.add(start.getBlockPos());
        out.add(start);
        while (!todo.isEmpty() && out.size() < MOST) {
            BlockPos p = todo.poll();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(d);
                if (!seen.add(q) || !level.isLoaded(q) || taken.containsKey(q.asLong())) continue;
                if (!java.util.Objects.equals(owner.apply(net.minecraft.world.level.ChunkPos.asLong(q)), mine)) continue;
                if (level.getBlockEntity(q) instanceof FireboxBlockEntity m && !m.isRemoved()) {
                    out.add(m);
                    todo.add(q);
                    if (out.size() >= MOST) break;
                }
            }
        }
        out.sort(Comparator.comparingLong(m -> m.getBlockPos().asLong()));
        return List.copyOf(out);
    }

    /** Each chunk's claiming settlement's id (null: none), asked once a chunk. */
    private static java.util.function.LongFunction<Object> claims(Level level) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl)) return c -> null;
        var data = dev.concord.data.ConcordData.get(sl.getServer());
        String dim = dev.concord.settlement.SettlementService.dimensionId(sl);
        Map<Long, Object> seen = new HashMap<>();
        return c -> seen.computeIfAbsent(c, k -> data.claimOwner(dim, k).map(s -> (Object) s.id()).orElse(""));
    }
}
