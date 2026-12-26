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

    /**
     * An animal that's kept: its id (lang keys, saves), the entity it is, what a grown one eats in a
     * day (feeds: a block of grass grazed, or one of its fodder from the trough), whether it grazes
     * (the rest eat only from the trough), and its fodder, the first the likeliest (what it's bred
     * with in vanilla).
     */
    public record Kind(String id, String entity, double appetite, boolean grazes, List<String> fodder) {
    }

    public static final Kind COW = new Kind("cow", "minecraft:cow", 4, true, List.of("minecraft:wheat")),
            SHEEP = new Kind("sheep", "minecraft:sheep", 2, true, List.of("minecraft:wheat")),
            PIG = new Kind("pig", "minecraft:pig", 2, false, List.of("minecraft:carrot", "minecraft:potato", "minecraft:beetroot")),
            CHICKEN = new Kind("chicken", "minecraft:chicken", 1, false,
                    List.of("minecraft:wheat_seeds", "minecraft:beetroot_seeds", "minecraft:melon_seeds", "minecraft:pumpkin_seeds"));
    /** The four whose numbers are set here. Any other animal a pen keeps is worked out from the animal (settlement/Livestock), its entity its id. */
    public static final List<Kind> KINDS = List.of(COW, SHEEP, PIG, CHICKEN);

    /** The order kinds are gone through and shown in: the four, then the rest by id. */
    public static final java.util.Comparator<Kind> ORDER = java.util.Comparator.<Kind>comparingInt(k -> KINDS.contains(k) ? KINDS.indexOf(k) : KINDS.size())
            .thenComparing(Kind::id);

    /**
     * What a grown animal of a size (blocks) eats in a day, from a cow's 4 by how much bigger or
     * smaller it is: appetite goes as mass to the three quarters (Kleiber's law), here its bulk's.
     */
    public static double appetite(double width, double height) {
        return Math.max(1, Math.round(COW.appetite() * Math.pow(width * width * height / (0.9 * 0.9 * 1.4), 0.75)));
    }

    /** A young one eats this share of a grown one's feed. */
    public static final double YOUNG = 0.5;
    /** The trough is kept at this many days of what its animals take from it, and filled once it's under a day. */
    public static final double TROUGH_DAYS = 2, FILL_UNDER = 1;
    /** How fast "how well fed" follows what they're getting (days: a quarter-day of going short shows). */
    public static final double FED_OVER = 0.25;
    /** At or over this they're well fed; under the second, hungry (between: short). Under WELL they neither breed nor give. */
    public static final double WELL = 0.8, HUNGRY = 0.4;

    public static Kind byId(String id) {
        for (Kind k : KINDS) if (k.id().equals(id)) return k;
        return null;
    }

    /** What so many of a kind eat in a day (feeds). */
    public static double daily(Kind kind, int grown, int young) {
        return kind.appetite() * (grown + young * YOUNG);
    }

    /**
     * What a kind's animals ate over a while: so much grass (grazers first, of what there is), the
     * rest from the trough (of what it holds for them), and how well fed they are after it.
     */
    public record Meal(double grass, double fodder, double fed) {
    }

    public static Meal eat(Kind kind, int grown, int young, double days, double fed, double grass, double fodder) {
        double need = daily(kind, grown, young) * days;
        if (need <= 0) return new Meal(0, 0, fed);
        double grazed = kind.grazes() ? Math.min(need, Math.max(0, grass)) : 0;
        double fromTrough = Math.min(need - grazed, Math.max(0, fodder));
        double got = (grazed + fromTrough) / need;
        return new Meal(grazed, fromTrough, fed + (got - fed) * Math.min(1, days / FED_OVER));
    }

    /** "well", "short" or "hungry". */
    public static String fedness(double fed) {
        return fed >= WELL ? "well" : fed >= HUNGRY ? "short" : "hungry";
    }

    // ---- how many are kept ----

    /** No number's been set for a kind: it's left as it is, nothing bred and nothing culled. */
    public static final int AS_IS = -1;
    /** The most of a kind a pen can be told to keep. */
    public static final int MOST_KEPT = 64;

    /** Whether a kind is bred: under the number kept, counting its young, with a pair of grown ones. */
    public static boolean breeds(int grown, int young, int keep) {
        return keep != AS_IS && grown >= 2 && grown + young < keep;
    }

    /**
     * How many grown ones are culled: what's over the number kept, never the young, and never the
     * last pair (unless fewer than two are to be kept at all).
     */
    public static int culled(int grown, int young, int keep) {
        if (keep == AS_IS) return 0;
        return Math.max(0, Math.min(grown + young - keep, grown - Math.min(2, keep)));
    }

    // ---- what they give ----

    /** A grown cow is milked once in so long and a grown sheep shorn once in so long (ticks); a hen lays about so often (vanilla's 6000 to 12000). */
    public static final long MILK_EVERY = 24000, SHEAR_EVERY = 48000, LAY_EVERY = 9000;
    /** What a shearing gives on average (vanilla's 1 to 3). */
    public static final double WOOL = 2;

    /** Whether it's time again: never yet (null), so long since, or time's gone backwards (another world). */
    public static boolean again(Long last, long now, long every) {
        return last == null || now < last || now - last >= every;
    }

    /** What a kind gives ("milk", "wool", "eggs") and how much a day. */
    public record Gives(String what, double daily) {
    }

    /** What so many grown ones of a kind give while they're well fed, or null: nothing (a pig, the young). */
    public static Gives gives(Kind kind, int grown) {
        if (grown <= 0) return null;
        if (kind == COW) return new Gives("milk", grown * 24000.0 / MILK_EVERY);
        if (kind == SHEEP) return new Gives("wool", grown * WOOL * 24000.0 / SHEAR_EVERY);
        if (kind == CHICKEN) return new Gives("eggs", grown * 24000.0 / LAY_EVERY);
        return null;
    }

    /**
     * The trough's share for the animals that eat the same things (cows and sheep share their
     * wheat): what they eat in a day, and how much of it the trough holds.
     */
    public record Trough(List<String> fodder, double daily, double held) {
        /** How much more it takes: it's kept up to TROUGH_DAYS of what they eat, grazers too (it's what they fall back on). */
        public double room() {
            return Math.max(0, TROUGH_DAYS * daily - held);
        }

        /** Time to fill it: under FILL_UNDER days held. */
        public boolean low() {
            return daily > 0 && held < FILL_UNDER * daily;
        }
    }

    /** A herd ({grown, young} by kind) and what its trough holds (by item), as the trough's shares, in the kinds' order. */
    public static List<Trough> troughs(Map<Kind, int[]> herd, Map<String, Double> held) {
        Map<List<String>, Double> daily = new java.util.LinkedHashMap<>();
        herd.keySet().stream().sorted(ORDER).forEach(k -> {
            int[] n = herd.get(k);
            if (n[0] + n[1] > 0) daily.merge(k.fodder(), daily(k, n[0], n[1]), Double::sum);
        });
        // Shares can have a fodder in common (pigs and rabbits, carrots): what's kept for one isn't counted for the next too.
        Map<String, Double> left = new HashMap<>(held);
        List<Trough> out = new ArrayList<>();
        daily.forEach((fodder, d) -> {
            double has = 0, own = TROUGH_DAYS * d;
            for (String f : fodder) {
                double n = left.getOrDefault(f, 0.0), take = Math.min(n, own);
                has += n;
                own -= take;
                left.put(f, n - take);
            }
            out.add(new Trough(fodder, d, has));
        });
        return out;
    }

    /** Which of the four an entity is, or null. */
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
