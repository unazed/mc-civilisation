package dev.concord.visuals;

/**
 * What the sky's colours are, worked out apart from the game: ramps written by hand for five heights of the
 * sun and blended between, a sunset's family of colours (the usual one, and four after the owner's
 * photographs), and each sunrise's and sunset's own roll of the dice. Nothing here follows the weather model:
 * it's quiet variety, most evenings ordinary and a few something.
 */
final class SkyLook {
    private SkyLook() {
    }

    /** The ramps at one height of the sun (degrees): seven of sky (overhead to horizon), seven of cloud (dark to lit), three of high streak. */
    record Key(float at, float[][] sky, float[][] cloud, float[][] high) {
    }

    /** One sunrise's or sunset's dice: how hazy, how much cloud, how much high streak, and which colours. */
    record Roll(float haze, float amount, float high, int family, int second, float share) {
    }

    /** What the shader's handed: the ramps flat (r, g, b after one another), and the sun's own colour. */
    record Colours(float[] sky, float[] cloud, float[] far, float[] high, float[] sun) {
    }

    private static final Key[] KEYS = {
            new Key(-12, hex("0a0d18", "0c1020", "0f1426", "12182c", "161c33", "1a2139", "202740"),
                    hex("0d111c", "121726", "182033", "1f283e", "263048", "2f3a54", "3a4662"), hex("182033", "263048", "3a4662")),
            new Key(-5, hex("141a2b", "1b2238", "272b47", "3a3355", "5a3f5f", "8a5263", "c0705f"),
                    hex("161b2a", "212638", "30304a", "4a3a57", "6e4660", "9a5866", "c97a6a"), hex("3a3355", "6e4660", "a8616a")),
            new Key(4, hex("2f4556", "3a5263", "4a6170", "627079", "8d7f80", "cf9a72", "f4c57e"),
                    hex("3b475a", "55627a", "857688", "d98a86", "eea06c", "f8c66f", "ffe9ad"), hex("8f6c85", "d98a86", "f3a989")),
            new Key(14, hex("35557a", "426589", "557796", "6f8aa0", "94a0a6", "c4b49b", "ecd29c"),
                    hex("56617a", "707a90", "9690a0", "c9a59a", "e8bf94", "f7dca6", "fff3d0"), hex("a9a3b0", "e0b9a6", "f8dcb4")),
            new Key(35, hex("3f6fa8", "4a7db3", "5a8cbd", "6f9cc7", "8bb0d2", "a9c6de", "c6dbe8"),
                    hex("7d8ea3", "94a3b5", "abb8c7", "c3cdd8", "dbe2e8", "eef1f3", "ffffff"), hex("b9cbdc", "d6e1ea", "f2f5f7")),
    };
    /** The key that is the sunset: what a family swaps. */
    private static final int SUNSET = 2;

    /** A sunset's family: ember (the usual: the sunset key itself), peach, gold, violet, crimson. */
    private static final Key[] FAMILIES = {
            KEYS[SUNSET],
            new Key(4, hex("4a4560", "5a4f6c", "74607a", "96778a", "c39a96", "ecc4a4", "fbe6c6"),
                    hex("3d3550", "5b4563", "86546c", "bd6a6c", "e8845f", "f8a870", "ffd9a8"), hex("a06a7c", "e58a72", "ffc09a")),
            new Key(4, hex("1a2030", "232a3c", "34384a", "5a5048", "a07a38", "e8b040", "fff0b0"),
                    hex("0e0e14", "1a181c", "2e2620", "5a4220", "a87420", "e8a830", "ffe080"), hex("5a5048", "c89030", "ffd870")),
            new Key(4, hex("2b2f6e", "3b3d8c", "5550a6", "7a62b4", "a878b8", "d98fb4", "f2b0c0"),
                    hex("1c1b3a", "33285a", "5a3380", "8e3f96", "c9509a", "f070a0", "ffa8c0"), hex("6a55b0", "c060b0", "ff90c0")),
            new Key(4, hex("14103a", "1e1450", "3a1860", "6e1a58", "b02848", "f08a50", "ffe9b0"),
                    hex("120e2a", "241040", "4a1248", "8a1440", "d01c38", "f04a40", "ff9a60"), hex("6e1a58", "d01c38", "ff6a50")),
    };

    private static final String[] NAMES = {"ember", "peach", "gold", "violet", "crimson"};

    /** A roll in words, for looking through them. */
    static String describe(Roll r) {
        String colours = NAMES[r.family()] + (r.share() > 0.02f ? " + " + Math.round(r.share() * 100) + "% " + NAMES[r.second()] : "");
        return String.format(java.util.Locale.ROOT, "%s, haze %.2f, cloud %.2f, streaks %.2f", colours, r.haze(), r.amount(), r.high());
    }

    private static float[][] hex(String... colours) {
        float[][] out = new float[colours.length][3];
        for (int i = 0; i < colours.length; i++) {
            int c = Integer.parseInt(colours[i], 16);
            out[i] = new float[] {(c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f};
        }
        return out;
    }

    /**
     * The dice of the nth sunrise or sunset. One number says how special it is (mostly low) and the haze follows
     * it; cloud and streaks are their own rolls. Most are the usual family or the soft one, the strange ones
     * rare; and it's never quite one family: some of another is mixed in, usually a little.
     */
    static Roll roll(long nth) {
        int[] n = {(int) ((nth + 1) * 2654435761L)};
        if (n[0] == 0) n[0] = 1;
        java.util.function.DoubleSupplier rnd = () -> {
            n[0] ^= n[0] << 13;
            n[0] ^= n[0] >>> 17;
            n[0] ^= n[0] << 5;
            return (n[0] & 0xffffffffL) / 4294967296.0;
        };
        rnd.getAsDouble();
        double special = Math.pow(rnd.getAsDouble(), 3);
        float haze = (float) (0.28 + 0.62 * special + 0.1 * (rnd.getAsDouble() - 0.5));
        float amount = (float) (0.25 + 0.11 * rnd.getAsDouble());
        float high = (float) (0.25 + 0.75 * rnd.getAsDouble());
        double f = rnd.getAsDouble();
        int family = f < 0.55 ? 0 : f < 0.8 ? 1 : f < 0.88 ? 2 : f < 0.95 ? 3 : 4;
        int second = (family + 1 + (int) (rnd.getAsDouble() * (FAMILIES.length - 1))) % FAMILIES.length;
        float share = (float) (0.5 * Math.pow(rnd.getAsDouble(), 1.5));
        return new Roll(haze, amount, high, family, second, share);
    }

    /**
     * The colours with the sun this high (degrees), this hazy, in this roll's family; rain (0 to 1) greys and
     * dims them. Haze brings the low-sun colours on sooner and redder, and greys the day.
     */
    static Colours colours(float sunEl, float hazeNow, Roll roll, float rain) {
        Key[] keys = keysFor(roll.family(), roll.second(), roll.share());
        float haze = hazeNow - 0.5f;
        float el = Math.max(-12, Math.min(35, sunEl - haze * 10));
        int k = 0;
        while (k < keys.length - 2 && el > keys[k + 1].at()) k++;
        Key a = keys[k], b = keys[k + 1];
        float f = (el - a.at()) / (b.at() - a.at());
        float low = Math.max(0, 1 - Math.abs(sunEl - 3) / 14);   // how much of a sunset it is
        float[][] sky = ramp(a.sky(), b.sky(), f, haze, low, rain);
        float[][] cloud = ramp(a.cloud(), b.cloud(), f, haze, low, rain);
        float[][] high = ramp(a.high(), b.high(), f, haze, low, rain);
        // Far clouds take some of the sky's colour.
        float[][] far = new float[cloud.length][];
        for (int i = 0; i < cloud.length; i++) far[i] = mix(cloud[i], sky[3], 0.3f * (1 - i / 8f));
        return new Colours(flat(sky), flat(cloud), flat(far), flat(high), mix(cloud[6], new float[] {1, 1, 1}, 0.35f));
    }

    /**
     * The sky's colour at the horizon (what far land fades into), looking this much toward the sun (-1 to 1)
     * with the sun this high: the shader's own rule for a ray lying flat.
     */
    static float[] horizon(Colours c, float toward, float sunEl) {
        float warm = (float) Math.pow(clamp((toward - 0.55f) / 0.45f), 1.5);
        float low = clamp(1 - (float) Math.toRadians(sunEl) / 0.5f);
        float t = Math.min(0.999f, (0.70f + 0.30f * warm) * (0.45f + 0.55f * low) + 0.06f * warm * low) * 6;
        int i = (int) t;
        float f = t - i;
        int j = Math.min(i + 1, 6);
        return new float[] {c.sky()[i * 3] + (c.sky()[j * 3] - c.sky()[i * 3]) * f,
                c.sky()[i * 3 + 1] + (c.sky()[j * 3 + 1] - c.sky()[i * 3 + 1]) * f,
                c.sky()[i * 3 + 2] + (c.sky()[j * 3 + 2] - c.sky()[i * 3 + 2]) * f};
    }

    /**
     * What these colours do to light from the sky: the hue of lit cloud and low sky, with its brightness taken
     * out (the three average 1), and kept from going far.
     */
    static float[] light(Colours c) {
        float[] hue = new float[3];
        float mean = 0;
        for (int i = 0; i < 3; i++) {
            hue[i] = c.cloud()[5 * 3 + i] * 0.6f + c.sky()[4 * 3 + i] * 0.4f;
            mean += hue[i] / 3;
        }
        for (int i = 0; i < 3; i++) hue[i] = Math.max(0.55f, Math.min(1.5f, hue[i] / Math.max(mean, 0.01f)));
        return hue;
    }

    /** The keys for a sunset that's part one family and part another: the sunset swapped, dusk and the golden hour leaning its way. */
    private static Key[] keysFor(int first, int second, float share) {
        // How much of it isn't the usual family.
        float strange = (first == 0 ? 0 : 1 - share) + (second == 0 ? 0 : share);
        if (strange <= 0) return KEYS;
        Key a = FAMILIES[first], b = FAMILIES[second];
        Key fam = new Key(KEYS[SUNSET].at(), blend(a.sky(), b.sky(), share), blend(a.cloud(), b.cloud(), share), blend(a.high(), b.high(), share));
        Key[] out = KEYS.clone();
        out[SUNSET] = fam;
        out[1] = new Key(KEYS[1].at(), pull(KEYS[1].sky(), fam.sky(), 0.55f, 0.65f * strange),
                pull(KEYS[1].cloud(), fam.cloud(), 0.55f, 0.65f * strange), pull(KEYS[1].high(), fam.high(), 0.7f, 0.65f * strange));
        out[3] = new Key(KEYS[3].at(), pull(KEYS[3].sky(), fam.sky(), 1, 0.2f * strange),
                pull(KEYS[3].cloud(), fam.cloud(), 1, 0.2f * strange), pull(KEYS[3].high(), fam.high(), 1, 0.2f * strange));
        return out;
    }

    private static float[][] blend(float[][] a, float[][] b, float t) {
        return pull(a, b, 1, t);
    }

    /** Each colour of a ramp, t of the way toward the other ramp's (dimmed). */
    private static float[][] pull(float[][] list, float[][] toward, float dim, float t) {
        float[][] out = new float[list.length][3];
        for (int i = 0; i < list.length; i++)
            for (int j = 0; j < 3; j++) out[i][j] = list[i][j] + (toward[i][j] * dim - list[i][j]) * t;
        return out;
    }

    private static float[][] ramp(float[][] a, float[][] b, float f, float haze, float low, float rain) {
        float[][] out = new float[a.length][];
        for (int i = 0; i < a.length; i++) out[i] = tint(mix(a[i], b[i], f), haze, low, rain);
        return out;
    }

    /** Hazy: redder while the sun's low, greyer by day. Clear: cleaner and yellower. Rain: grey and dim. */
    private static float[] tint(float[] c, float haze, float low, float rain) {
        float grey = (c[0] + c[1] + c[2]) / 3;
        float[] red = {c[0] * (1 + 0.20f * haze * low), c[1] * (1 - 0.20f * haze * low), c[2] * (1 - 0.32f * haze * low)};
        float toGrey = Math.max(0, haze) * 0.5f * (1 - low);
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            float v = clamp(red[i] + (grey - red[i]) * toGrey);
            out[i] = (v + (grey - v) * 0.7f * rain) * (1 - 0.3f * rain);
        }
        return out;
    }

    private static float[] mix(float[] x, float[] y, float t) {
        return new float[] {x[0] + (y[0] - x[0]) * t, x[1] + (y[1] - x[1]) * t, x[2] + (y[2] - x[2]) * t};
    }

    private static float[] flat(float[][] ramp) {
        float[] out = new float[ramp.length * 3];
        for (int i = 0; i < ramp.length; i++) System.arraycopy(ramp[i], 0, out, i * 3, 3);
        return out;
    }

    private static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }
}
