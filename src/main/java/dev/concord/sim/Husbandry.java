package dev.concord.sim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Livestock (the owner's design, 2026-12-16): a pen is whatever its fence encloses, nothing marked.
 * From the ground in front of the pen's block the ground is followed as an animal would walk it (a
 * step up, a drop of three), stopping at anything an animal can't cross: a fence, wall or gate, a
 * rise of two, water, a drop. Ground that runs on past the pen's range isn't enclosed: the pen is
 * open, and where the way out squeezes between two stretches of fence is a gap, to be shown.
 * Plain Java, unit tested.
 */
public final class Husbandry {
    private Husbandry() {
    }

    /** How far a pen reaches from the ground in front of its block (blocks, each way), and the most ground it holds. */
    public static final int RANGE = 16, MOST = 600;
    /** A gap is at most this wide: a wider way out is open ground, not a hole in a fence. */
    public static final int GAP = 3;
    /** Gaps looked for before giving up (each is closed in the mind and the ground followed again). */
    private static final int LOOKS = 8;

    /** What {@link World#ground} says of ground that can't be stood on: a fence (or wall, or gate), or anything else in the way. */
    public static final int FENCE = Integer.MIN_VALUE, BLOCKED = Integer.MIN_VALUE + 1;

    /** An animal that's kept: its id (lang keys, saves) and the entity it is. */
    public record Kind(String id, String entity) {
    }

    public static final Kind COW = new Kind("cow", "minecraft:cow"), SHEEP = new Kind("sheep", "minecraft:sheep"),
            PIG = new Kind("pig", "minecraft:pig"), CHICKEN = new Kind("chicken", "minecraft:chicken");
    public static final List<Kind> KINDS = List.of(COW, SHEEP, PIG, CHICKEN);

    /** The kind an entity is, or null: not livestock. */
    public static Kind byEntity(String entity) {
        for (Kind k : KINDS) if (k.entity().equals(entity)) return k;
        return null;
    }

    /** The ground round a pen, as offsets from the ground in front of its block. */
    public interface World {
        /**
         * Where an animal walking in from a place y high would stand at (x, z): the height of its
         * feet (a step up at most, a drop of three), or {@link #FENCE} or {@link #BLOCKED}.
         */
        int ground(int x, int y, int z);
    }

    /**
     * A pen as it stands: the ground it holds (x, y, z, feet high), the gaps in its fence, and
     * whether it's open (gaps, or a way out too wide to be one). No ground at all: nowhere to stand
     * in front of its block.
     */
    public record Pen(List<int[]> ground, List<int[]> gaps, boolean open) {
        public boolean enclosed() {
            return !open && !ground.isEmpty();
        }
    }

    private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    public static Pen scan(World world) {
        int y0 = world.ground(0, 0, 0);
        if (y0 == FENCE || y0 == BLOCKED) return new Pen(List.of(), List.of(), false);
        List<int[]> gaps = new ArrayList<>();
        Set<Long> shut = new HashSet<>();
        for (int look = 0; look <= LOOKS; look++) {
            Map<Long, int[]> seen = new HashMap<>(); // a column's cell: x, y, z, and the column it was reached from (x, z)
            ArrayDeque<int[]> queue = new ArrayDeque<>();
            int[] first = {0, y0, 0, 0, 0};
            seen.put(key(0, 0), first);
            queue.add(first);
            int[] out = null;
            while (!queue.isEmpty() && out == null) {
                int[] c = queue.poll();
                for (int[] s : STEPS) {
                    int x = c[0] + s[0], z = c[2] + s[1];
                    if (seen.containsKey(key(x, z)) || shut.contains(key(x, z))) continue;
                    int y = world.ground(x, c[1], z);
                    if (y == FENCE || y == BLOCKED) continue;
                    int[] n = {x, y, z, c[0], c[2]};
                    seen.put(key(x, z), n);
                    if (Math.abs(x) > RANGE || Math.abs(z) > RANGE || seen.size() > MOST) {
                        out = n;
                        break;
                    }
                    queue.add(n);
                }
            }
            if (out == null) { // enclosed, with what's been shut: the pen's own ground if nothing had to be
                List<int[]> ground = new ArrayList<>();
                for (int[] c : seen.values()) ground.add(new int[]{c[0], c[1], c[2]});
                ground.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[2], b[2]));
                return new Pen(ground, gaps, !gaps.isEmpty());
            }
            List<int[]> gap = look == LOOKS ? List.of() : gap(world, seen, out);
            if (gap.isEmpty()) return new Pen(List.of(), gaps, true);
            for (int[] g : gap) {
                gaps.add(g);
                shut.add(key(g[0], g[2]));
            }
        }
        return new Pen(List.of(), gaps, true);
    }

    /**
     * The gap a way out goes through: the last place on it (a narrow pen squeezes all along) that it squeezes
     * between two things in the way no more than {@link #GAP} apart, a fence at least one of them.
     * Empty: it doesn't squeeze anywhere.
     */
    private static List<int[]> gap(World world, Map<Long, int[]> seen, int[] out) {
        List<int[]> way = new ArrayList<>();
        for (int[] c = out; ; c = seen.get(key(c[3], c[4]))) {
            way.add(0, c);
            if (c[0] == c[3] && c[2] == c[4]) break;
        }
        for (int i = way.size() - 1; i >= 1; i--) {
            int[] c = way.get(i);
            int dx = c[0] - c[3], dz = c[2] - c[4]; // the way it was walked into; across it is (dz, dx)
            List<int[]> across = new ArrayList<>();
            across.add(new int[]{c[0], c[1], c[2]});
            boolean fence = false, closed = true;
            for (int side = -1; side <= 1 && closed; side += 2) {
                int y = c[1];
                for (int n = 1; ; n++) {
                    int x = c[0] + dz * side * n, z = c[2] + dx * side * n;
                    int g = world.ground(x, y, z);
                    if (g == FENCE) {
                        fence = true;
                        break;
                    }
                    if (g == BLOCKED) break;
                    if (across.size() >= GAP) {
                        closed = false;
                        break;
                    }
                    across.add(new int[]{x, g, z});
                    y = g;
                }
            }
            if (closed && fence) return across;
        }
        return List.of();
    }
}
