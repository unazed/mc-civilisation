package dev.concord.sim;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The numbers a journal entry quotes (the owner's rule, 2026-12-11: nothing in the journal runs out of
 * date). An entry's words never hold a number of the game's: they name a figure, "{kiln.yield.cool}",
 * and it's worked out here from the rule it comes from, each time it's shown. A number that's a name
 * and not a measure (a "50 mm" pipe, "350 °C" as an example) is written "{=50}". JournalTest holds
 * every entry to that: no bare digit, no figure that isn't here. Pure.
 */
public final class JournalFigures {
    private JournalFigures() {
    }

    private static final Map<String, Supplier<String>> FIGURES = new LinkedHashMap<>();

    private static String whole(double v) {
        return String.valueOf(Math.round(v));
    }

    private static String percent(double share) {
        return Math.round(share * 100) + "%";
    }

    private static String celsius(double kelvin) {
        return Math.round(kelvin - 273.15) + " °C";
    }

    /** The standard working days a villager's tool with so many uses lasts (the config's day; an hour is 1000 ticks). */
    private static String workingDays(int uses) {
        return whole(Tools.life(uses) / (dev.concord.ConcordConfig.FATIGUE_BASELINE.get() * 1000));
    }

    /** What one of the mod's keys is bound to, by its name (admin, map, journal): the client says (ConcordClient). */
    public static volatile java.util.function.UnaryOperator<String> keys = name -> "?";

    static {
        // Keys, as the player has them bound.
        for (String key : new String[]{"admin", "map", "journal"}) FIGURES.put("key." + key, () -> keys.apply(key));
        // Charcoal: logs to the charcoal in a clamp, watched and not; a kiln's yield cool and hot.
        FIGURES.put("clamp.logs.tended", () -> whole(1 / Charring.TENDED));
        FIGURES.put("clamp.logs.untended", () -> whole(1 / Charring.UNTENDED));
        FIGURES.put("kiln.yield.cool", () -> percent(Kiln.yield(350 + 273.15)));
        FIGURES.put("kiln.yield.hot", () -> percent(Kiln.yield(550 + 273.15)));
        // Measured by the game tests: a small kiln's burn and a small oven's, and what the oven's coal left as coke.
        FIGURES.put("kiln.burn", () -> days(measured("kiln.burn.seconds")));
        FIGURES.put("beehive.burn", () -> days(measured("beehive.burn.seconds")));
        FIGURES.put("beehive.yield", () -> Double.isNaN(measured("beehive.coke")) ? "?" : percent(measured("beehive.coke") / measured("beehive.coal")));
        // Measured: a small by-product oven's charge, the charges whose tar fills a barrel and how long they take; a barrel of tar through a still.
        FIGURES.put("byproduct.burn", () -> days(measured("byproduct.burn.seconds")));
        FIGURES.put("tar.barrel.charges", () -> Double.isNaN(barrelCharges()) ? "?" : whole(barrelCharges()));
        FIGURES.put("tar.barrel.time", () -> days(barrelCharges() * measured("byproduct.burn.seconds")));
        FIGURES.put("still.barrel.time", () -> days(measured("still.barrel.seconds")));
        // Coke: the coal in a full bed; the heat pitch runs at.
        FIGURES.put("coke.bed", () -> whole(Coking.FULL));
        FIGURES.put("pitch.runs", () -> celsius(TarStill.PITCH_RUNS));
        // The index: a solar still's day (half of it lit, by the sun's height), the safety valve as it's made, how strong a boiler's water gets before it fouls.
        FIGURES.put("solar.day", () -> whole(dev.concord.sim.flows.SolarStill.PEAK * 1200 / Math.PI));
        FIGURES.put("safety.set", () -> whole(dev.concord.sim.flows.Boiler.VALVE_SET / 1000));
        FIGURES.put("boiler.fouls", () -> percent(dev.concord.sim.flows.Boiler.FOULS));
        // Water: how far a channel waters; a pump's suction (full flow to, none past) and the lift its relief valve allows.
        FIGURES.put("channel.range", () -> whole(dev.concord.block.ChannelBlock.RANGE));
        FIGURES.put("pump.lift.full", () -> whole(dev.concord.sim.flows.Pumping.LIFT_FULL));
        FIGURES.put("pump.lift.none", () -> whole(dev.concord.sim.flows.Pumping.LIFT_NONE));
        FIGURES.put("pump.lift.most", () -> whole(dev.concord.sim.flows.Pumping.RELIEF / (1000 * 9.81)));
        // A furnace: how tall its shaft can be, what a three-high one holds, where copper melts and runs freely, what raw and washed ore give on its own draught and run hot.
        FIGURES.put("furnace.lowest", () -> whole(Smelting.LOWEST));
        FIGURES.put("furnace.highest", () -> whole(Smelting.HIGHEST));
        FIGURES.put("furnace.holds", () -> whole(Smelting.holds(3)));
        FIGURES.put("furnace.melts", () -> celsius(Smelting.MELTS));
        FIGURES.put("furnace.runs", () -> celsius(Smelting.RUNS_FREE));
        FIGURES.put("furnace.draught", () -> whole(Smelting.gives(Smelting.MALACHITE, Smelting.holds(3) * Smelting.ORE_KG, Smelting.ON_DRAUGHT)[0] / Smelting.INGOT_KG));
        FIGURES.put("furnace.hot", () -> whole(Smelting.gives(Smelting.MALACHITE, Smelting.holds(3) * Smelting.ORE_KG, Smelting.RUNS_FREE)[0] / Smelting.INGOT_KG));
        FIGURES.put("furnace.washed", () -> whole(Smelting.gives(Smelting.CONCENTRATE, Smelting.holds(3) * Smelting.ORE_KG, Smelting.RUNS_FREE)[0] / Smelting.INGOT_KG));
        // Villagers' tools: how much quicker work goes with one and how long it lasts, by its metal; tin ore in a three-high furnace's charge for bronze.
        FIGURES.put("tools.copper.quicker", () -> percent(Tools.speed(dev.concord.ConcordRegistry.COPPER_TIER.getSpeed()) - 1));
        FIGURES.put("tools.copper.days", () -> workingDays(dev.concord.ConcordRegistry.COPPER_TIER.getUses()));
        FIGURES.put("tools.bronze.quicker", () -> percent(Tools.speed(dev.concord.ConcordRegistry.BRONZE_TIER.getSpeed()) - 1));
        FIGURES.put("tools.bronze.days", () -> workingDays(dev.concord.ConcordRegistry.BRONZE_TIER.getUses()));
        FIGURES.put("bronze.tin", () -> whole(Alloys.added(Alloys.BRONZE, Smelting.holds(3), Smelting.MALACHITE.copper(), Smelting.CASSITERITE.copper())));
        // A pen: how far its ground's followed, what each kind eats a day, how often a sheep's shorn.
        FIGURES.put("pen.range", () -> whole(Husbandry.RANGE));
        FIGURES.put("pen.feeds.cow", () -> whole(Husbandry.COW.appetite()));
        FIGURES.put("pen.feeds.sheep", () -> whole(Husbandry.SHEEP.appetite()));
        FIGURES.put("pen.feeds.pig", () -> whole(Husbandry.PIG.appetite()));
        FIGURES.put("pen.feeds.chicken", () -> whole(Husbandry.CHICKEN.appetite()));
        FIGURES.put("pen.shear.days", () -> whole(Husbandry.SHEAR_EVERY / 24000.0));
        // A well's headings: how far out one counts, and the wet blocks into a chunk that reach all its ground.
        FIGURES.put("heading.reach", () -> whole(dev.concord.sim.flows.Headings.REACH));
        FIGURES.put("heading.full", () -> whole(dev.concord.sim.flows.Headings.FULL));
        // Forestry: a stand every so many blocks, and the stands a forester keeps.
        FIGURES.put("forest.spacing", () -> whole(Forestry.SPACING));
        FIGURES.put("forest.stands", () -> whole(Forestry.STANDS_PER_WORKER));
        // A rope drive: its longest span, and the span a rope item strings.
        FIGURES.put("rope.span", () -> whole(dev.concord.sim.kinetics.Rope.MAX_SPAN));
        FIGURES.put("rope.item", () -> whole(dev.concord.sim.kinetics.Rope.PER_ITEM));
    }

    /** A barrel of tar (kg): 150 l of it (block/Barrels.LITRES). */
    public static final double BARREL_OF_TAR = 0.150 * dev.concord.sim.flows.Fluid.TAR.density();

    /** The charges of a small by-product oven whose tar fills a barrel, as measured. */
    private static double barrelCharges() {
        return Math.ceil(BARREL_OF_TAR * 1000 / measured("byproduct.tar.grams"));
    }

    /** What the game tests last measured (gametest/Measured), read once. */
    private static java.util.Properties measured;

    private static double measured(String key) {
        if (measured == null) {
            java.util.Properties p = new java.util.Properties();
            try (var in = JournalFigures.class.getResourceAsStream("/assets/concord/journal/measured.properties")) {
                if (in != null) p.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException | RuntimeException e) {
                // none to quote
            }
            measured = p;
        }
        try {
            return Double.parseDouble(measured.getProperty(key, "NaN"));
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** A length of time in the game's days (1200 s), to the half day: "half a day", "a day", "1.5 days", "2 days". */
    static String days(double seconds) {
        if (Double.isNaN(seconds)) return "?";
        double halves = Math.max(1, Math.round(seconds / 600));
        if (halves == 1) return "half a day";
        if (halves == 2) return "a day";
        return (halves % 2 == 0 ? String.valueOf((long) (halves / 2)) : String.valueOf(halves / 2)) + " days";
    }

    public static boolean has(String name) {
        return FIGURES.containsKey(name);
    }

    private static final Pattern MARK = Pattern.compile("\\{([^{}]*)}");

    /** An entry's words with its figures worked out ("{=50}" as written; a figure not known as "?"). */
    public static String fill(String text) {
        Matcher m = MARK.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            Supplier<String> f = FIGURES.get(name);
            m.appendReplacement(out, Matcher.quoteReplacement(name.startsWith("=") ? name.substring(1) : f == null ? "?" : f.get()));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** What's wrong with an entry's words, or null: a number of the game's written out, or a figure there isn't. */
    public static String problem(String text) {
        Matcher m = MARK.matcher(text);
        while (m.find()) {
            String name = m.group(1);
            if (!name.startsWith("=") && !FIGURES.containsKey(name)) return "no figure \"" + name + "\"";
        }
        String bare = MARK.matcher(text).replaceAll("");
        for (int i = 0; i < bare.length(); i++) {
            if (Character.isDigit(bare.charAt(i))) return "a number written out: \"" + bare.substring(Math.max(0, i - 20), Math.min(bare.length(), i + 12)).toLowerCase(Locale.ROOT) + "\"";
        }
        return null;
    }
}
