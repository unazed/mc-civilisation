package dev.concord.sim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The research web: each tech, what it needs first, what it costs in points, its samples, and
 * the settlement blocks it unlocks at the Workbench. Plus how a day's points are split between
 * the techs being worked on. Plain Java, unit tested.
 */
public final class Techs {
    /** An item (registry id) and how many a tech's samples take. */
    public record Sample(String item, int count) {
    }

    /** manual: never researched with points, only granted (for now, by /concord research add). */
    public record Tech(String id, List<String> requires, double cost, List<Sample> samples, List<String> unlocks, boolean manual) {
        public Tech(String id, List<String> requires, double cost, List<Sample> samples, List<String> unlocks) {
            this(id, requires, cost, samples, unlocks, false);
        }
    }

    /** The root: everything else needs it. Unlocks the Workbench's menu, and Houses and Workshops in it (machines come with their techs). */
    public static final Tech WORKBENCH = new Tech("workbench", List.of(), 100,
            List.of(new Sample("minecraft:crafting_table", 1), new Sample("minecraft:stick", 8)),
            List.of("concord:house", "concord:workshop"));

    public static final Tech AGRICULTURE = new Tech("agriculture", List.of("workbench"), 200,
            List.of(new Sample("minecraft:wheat_seeds", 8), new Sample("minecraft:wheat", 4)),
            List.of("concord:farm"));

    /** The Granary: a Stockpile accessory that sets each food's portion and shows food demand, cover and value. */
    public static final Tech GRANARY = new Tech("granary", List.of("agriculture"), 150,
            List.of(new Sample("minecraft:bread", 4), new Sample("minecraft:hay_block", 1)),
            List.of("concord:granary"));

    /** Logistics: choosing which stockpiles each structure takes from and delivers to. Until then they all act as one. */
    public static final Tech LOGISTICS = new Tech("logistics", List.of("agriculture"), 200,
            List.of(new Sample("minecraft:chest", 2), new Sample("minecraft:barrel", 2)), List.of());

    /** Irrigation: ditches before pipes (by some five thousand years). The channel, and the soil probe to see what it does. */
    public static final Tech IRRIGATION = new Tech("irrigation", List.of("agriculture"), 150,
            List.of(new Sample("minecraft:clay_ball", 8), new Sample("minecraft:brick", 4)),
            List.of("concord:channel", "concord:soil_probe"));

    /** Millwrighting: shafts, cogs, the water wheel and its paddles, the wall bearing, the tachometer. */
    public static final Tech MILLWRIGHTING = new Tech("millwrighting", List.of("workbench"), 150,
            List.of(new Sample("minecraft:grindstone", 1), new Sample("minecraft:stick", 16)),
            List.of("concord:shaft", "concord:cogwheel", "concord:large_cogwheel", "concord:water_wheel", "concord:paddle",
                    "concord:wall_bearing", "concord:tachometer"));

    /** Windmills: the windmill, its sails, the fantail that turns it into the wind, baffles. */
    public static final Tech WINDMILLS = new Tech("windmills", List.of("millwrighting"), 200,
            List.of(new Sample("minecraft:white_wool", 4), new Sample("minecraft:stick", 8)),
            List.of("concord:windmill", "concord:sail", "concord:fantail", "concord:baffle"));

    /** Gearing: the gearbox, the step-up gearbox, the clutch and the freewheel. */
    public static final Tech GEARING = new Tech("gearing", List.of("millwrighting"), 200,
            List.of(new Sample("minecraft:iron_ingot", 4), new Sample("minecraft:lever", 2)),
            List.of("concord:gearbox", "concord:step_up_gearbox", "concord:clutch", "concord:freewheel"));

    /**
     * Joinery: the shaft, cogwheels and gearbox better made, before iron gearing (dark oak bound with
     * iron hoops, clasp-arm wheels, cherry teeth): half as strong again.
     */
    public static final Tech JOINERY = new Tech("joinery", List.of("gearing"), 250,
            List.of(new Sample("minecraft:cherry_planks", 8), new Sample("minecraft:dark_oak_log", 4)),
            List.of("concord:joinery_shaft", "concord:joinery_cogwheel", "concord:joinery_large_cogwheel", "concord:joinery_gearbox",
                    "concord:joinery_step_up_gearbox", "concord:joinery_rope_pulley", "concord:joinery_large_rope_pulley"));

    /** Rope drives: pulleys and the rope strung between them, so power crosses a gap. */
    public static final Tech ROPE_DRIVES = new Tech("rope_drives", List.of("millwrighting"), 200,
            List.of(new Sample("minecraft:string", 24), new Sample("minecraft:lead", 2)),
            List.of("concord:rope_pulley", "concord:large_rope_pulley", "concord:drive_rope", "concord:take_up"));

    /** Fire: the firebox, flues and their port, the thermometer. */
    public static final Tech FIRE = new Tech("fire", List.of("workbench"), 150,
            List.of(new Sample("minecraft:coal", 8), new Sample("minecraft:bricks", 4)),
            List.of("concord:firebox", "concord:flue_small", "concord:flue_medium", "concord:flue_large", "concord:flue_port",
                    "concord:thermometer"));

    /** Forced draught: a shaft driving air into a fire. The blower. */
    public static final Tech FORCED_DRAUGHT = new Tech("forced_draught", List.of("fire", "millwrighting"), 150,
            List.of(new Sample("minecraft:leather", 4)),
            List.of("concord:blower"));

    /** Baking: the Quern (wheat to flour, by hand or a shaft), the Kneading Trough (flour and water to dough) and the Oven (dough to bread, off a firebox), worked in a Workshop. */
    public static final Tech BAKING = new Tech("baking", List.of("agriculture", "fire"), 200,
            List.of(new Sample("minecraft:wheat", 8), new Sample("minecraft:bread", 2)),
            List.of("concord:quern", "concord:kneading_trough", "concord:oven"));

    /** Plumbing: liquid pipes in every material and bore, the reducer, pipe ports, tanks, intakes, wells, the pressure gauge. */
    public static final Tech PLUMBING = new Tech("plumbing", List.of("workbench"), 150,
            List.of(new Sample("minecraft:bucket", 2), new Sample("minecraft:iron_ingot", 4)),
            plumbing());

    private static List<String> plumbing() {
        List<String> out = new java.util.ArrayList<>(dev.concord.sim.flows.PipeMaterial.blocks());
        out.addAll(List.of("concord:pipe_reducer", "concord:pipe_port", "concord:tank", "concord:intake",
                "concord:check_valve", "concord:stop_valve", "concord:barrel", "concord:barrel_stand", "concord:solar_still", "concord:well", "concord:pressure_gauge"));
        return List.copyOf(out);
    }

    /** Pumps: a shaft driving water up a pipe. */
    public static final Tech PUMPS = new Tech("pumps", List.of("plumbing", "millwrighting"), 200,
            List.of(new Sample("minecraft:piston", 1), new Sample("minecraft:leather", 2)),
            List.of("concord:pump"));

    /** Well Sinking: headings, tunnels out from a well's foot that reach the neighbouring chunks' water (sim/flows/Headings). */
    public static final Tech WELL_SINKING = new Tech("well_sinking", List.of("pumps"), 150,
            List.of(new Sample("minecraft:iron_pickaxe", 1), new Sample("minecraft:ladder", 4)),
            List.of());

    /** Steam: the boiler (its front, plate, feed, steam and safety valves) and the fusible plug. */
    public static final Tech STEAM = new Tech("steam", List.of("pumps", "fire"), 300,
            List.of(new Sample("minecraft:iron_ingot", 8), new Sample("minecraft:copper_ingot", 4)),
            List.of("concord:boiler", "concord:boiler_shell", "concord:boiler_feed", "concord:steam_valve", "concord:safety_valve",
                    "concord:blowdown_valve", "concord:fusible_plug"));

    /** Steam engines: the bed, small and large cylinders, the crosshead guide, the governor and the flywheel. */
    public static final Tech STEAM_ENGINES = new Tech("steam_engines", List.of("steam", "gearing"), 300,
            List.of(new Sample("minecraft:iron_ingot", 12), new Sample("minecraft:copper_ingot", 4)),
            List.of("concord:engine_bed", "concord:small_cylinder", "concord:large_cylinder", "concord:crosshead_guide", "concord:governor", "concord:flywheel"));

    /** Condensing: the condenser (shell, water box, hotwell) and the steam trap. */
    public static final Tech CONDENSING = new Tech("condensing", List.of("steam_engines", "pumps"), 250,
            List.of(new Sample("minecraft:iron_ingot", 8), new Sample("minecraft:copper_ingot", 6)),
            List.of("concord:condenser", "concord:condenser_water_box", "concord:hotwell", "concord:steam_trap"));

    /**
     * Mining: the Mine, the prospector's pick, and reading what's in the ground (minerals are
     * deciphered once the colony has come across them). Beside farming, not after it.
     */
    public static final Tech MINING = new Tech("mining", List.of("workbench"), 200,
            List.of(new Sample("minecraft:cobblestone", 16), new Sample("minecraft:flint", 4)),
            List.of("concord:mine", "concord:prospectors_pick"));

    /** Stamping: the Stamp Battery, crushing ore off a shaft. */
    public static final Tech STAMPING = new Tech("stamping", List.of("mining", "millwrighting"), 200,
            List.of(new Sample("minecraft:raw_iron", 4), new Sample("minecraft:iron_ingot", 4)),
            List.of("concord:stamp_battery", "concord:washing_table"));

    /** Forestry: the Forester's Lodge, its stands, felling and coppicing (woodwards and coppice woods: medieval, beside farming). */
    public static final Tech FORESTRY = new Tech("forestry", List.of("workbench"), 150,
            List.of(new Sample("minecraft:oak_sapling", 4), new Sample("minecraft:oak_log", 8)),
            List.of("concord:forester_lodge"));

    /** Husbandry: the Pen, a fenced field of animals (as old as farming, and beside it), and the tailor's bench their leather goes to. */
    public static final Tech HUSBANDRY = new Tech("husbandry", List.of("agriculture"), 150,
            List.of(new Sample("minecraft:wheat", 8), new Sample("minecraft:leather", 2)),
            List.of("concord:pen", "concord:tailors_bench"));

    /** Charcoal burning: the clamp, logs smouldered under earth for two or three days (after Forestry and Fire). */
    public static final Tech CHARCOAL = new Tech("charcoal_burning", List.of("forestry", "fire"), 150,
            List.of(new Sample("minecraft:oak_log", 8), new Sample("minecraft:dirt", 8)),
            List.of("concord:clamp_stake"));

    /** Smelting: the shaft furnace, ore and charcoal burnt together in a brick shaft for their copper (after the clamp, and ore from Mining). */
    public static final Tech SMELTING = new Tech("smelting", List.of("charcoal_burning", "mining"), 200,
            List.of(new Sample("concord:malachite", 8), new Sample("minecraft:charcoal", 8)),
            List.of("concord:shaft_furnace", "concord:tuyere", "concord:forge", "concord:smiths_anvil"));

    /** Coinage: copper billets struck into a settlement's own coin (hammered coin, c. 600 BC: after Smelting), and the market it's spent at. */
    public static final Tech COINAGE = new Tech("coinage", List.of("smelting"), 150,
            List.of(new Sample("minecraft:copper_ingot", 16)), List.of("concord:coining_bench", "concord:market", "concord:market_counter"));

    /** Charcoal kilns: a brick chamber burnt through its vents, its heat held by its burner (beehive kilns, after the clamp). */
    public static final Tech KILNS = new Tech("charcoal_kilns", List.of("charcoal_burning"), 200,
            List.of(new Sample("minecraft:bricks", 16), new Sample("minecraft:charcoal", 8)),
            List.of("concord:kiln_crown", "concord:kiln_vent"));

    /** Coke ovens: the beehive oven, coal baked to coke in a brick dome (after the kiln, and coal from Mining). */
    public static final Tech COKE_OVENS = new Tech("coke_ovens", List.of("charcoal_kilns", "mining"), 250,
            List.of(new Sample("minecraft:bricks", 24), new Sample("concord:bituminous_coal", 16)),
            List.of("concord:beehive_oven", "concord:beehive_door"));

    /**
     * By-product coking: the oven sealed, its gas piped off through an offtake, cooled in a condenser
     * for its tar and liquor, and burnt in its heating walls (after Coke Ovens and Condensing).
     */
    public static final Tech BY_PRODUCT = new Tech("by_product_coking", List.of("coke_ovens", "condensing"), 300,
            List.of(new Sample("concord:firebricks", 16), new Sample("concord:coke", 32)),
            List.of("concord:offtake", "concord:heating_wall", "concord:gas_outlet", "concord:tar_tap", "concord:gas_burner", "concord:gasholder"));

    /**
     * Tar distilling: the tar from by-product coking run in batches through a pot still, its oils taken
     * off by cut into receivers, its pitch drawn hot into a bay (after By-product Coking).
     */
    public static final Tech TAR_DISTILLING = new Tech("tar_distilling", List.of("by_product_coking"), 300,
            List.of(new Sample("minecraft:copper_ingot", 16), new Sample("concord:coke", 16)),
            List.of("concord:tar_still", "concord:still_worm", "concord:still_receiver", "concord:pitch_bay"));

    /** Timekeeping: work timetables and overwork (the mechanical clock's escapement, c. 1300: after Gearing). */
    public static final Tech TIMEKEEPING = new Tech("timekeeping", List.of("gearing"), 200,
            List.of(new Sample("minecraft:clock", 1)), List.of());

    /**
     * Every tech, in the order the web lays them out: one needing two hangs from the first it lists,
     * and each other one it needs comes earlier here, so its column is known. Costs and samples are
     * placeholders.
     */
    public static final List<Tech> ALL = List.of(WORKBENCH, MILLWRIGHTING, WINDMILLS, GEARING, JOINERY, ROPE_DRIVES, FIRE, FORCED_DRAUGHT,
            AGRICULTURE, GRANARY, LOGISTICS, IRRIGATION, BAKING, PLUMBING, PUMPS, WELL_SINKING, STEAM, STEAM_ENGINES, CONDENSING, MINING, STAMPING, FORESTRY, HUSBANDRY, CHARCOAL, SMELTING, COINAGE, KILNS, COKE_OVENS, BY_PRODUCT, TAR_DISTILLING, TIMEKEEPING);

    /**
     * The ages the web is shown in, a tab each (the owner's call, 2026-12-06): labels by what does the
     * work, not gates. A tech is researchable whenever what it needs is, whatever its age.
     */
    public enum Age {
        HAND_AND_HEARTH, WATER_AND_WIND, STEAM;

        public String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static final Map<String, Age> AGE = new LinkedHashMap<>();

    static {
        for (String id : List.of("workbench", "agriculture", "granary", "logistics", "irrigation", "fire", "baking", "mining", "forestry", "charcoal_burning", "smelting", "coinage")) AGE.put(id, Age.HAND_AND_HEARTH);
        for (String id : List.of("millwrighting", "windmills", "gearing", "joinery", "forced_draught", "plumbing", "pumps", "stamping", "timekeeping"))
            AGE.put(id, Age.WATER_AND_WIND);
        for (String id : List.of("steam", "steam_engines", "condensing", "rope_drives", "well_sinking", "by_product_coking", "tar_distilling")) AGE.put(id, Age.STEAM);
    }

    /** A tech's age (the first for one not given one). */
    public static Age age(String id) {
        return AGE.getOrDefault(id, Age.HAND_AND_HEARTH);
    }

    /**
     * What an age's tab shows of some techs: the other ages' techs its own need (each once, as they're
     * first needed, standing alone: they need nothing here, so each starts a tree its techs hang from),
     * then its own, in ALL's order.
     */
    public static List<Tech> tab(Age age, Collection<Tech> shown) {
        Map<String, Tech> byId = new LinkedHashMap<>();
        for (Tech t : shown) byId.put(t.id(), t);
        List<Tech> own = new ArrayList<>();
        for (Tech t : ALL) if (byId.containsKey(t.id()) && age(t.id()) == age) own.add(t);
        Map<String, Tech> out = new LinkedHashMap<>();
        for (Tech t : own) {
            for (String r : t.requires()) {
                Tech q = byId.get(r);
                if (q != null && age(r) != age) out.putIfAbsent(r, new Tech(q.id(), List.of(), q.cost(), q.samples(), q.unlocks(), q.manual()));
            }
        }
        for (Tech t : own) out.put(t.id(), t);
        return new ArrayList<>(out.values());
    }

    private Techs() {
    }

    public static Optional<Tech> get(String id) {
        return ALL.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    /** Techs not researched yet whose prerequisites all are. */
    public static List<Tech> available(Set<String> done) {
        List<Tech> out = new ArrayList<>();
        for (Tech t : ALL) {
            if (!t.manual() && !done.contains(t.id()) && done.containsAll(t.requires())) out.add(t);
        }
        return out;
    }

    /** Most research points that can wait unspent (nothing to research, or every share at nothing). A placeholder. */
    public static final double POOL_CAP = 500;

    /** Where a tech sits when the web is drawn: its column is how many techs deep it is, rows run down. */
    public record Spot(int col, int row) {
    }

    /**
     * Lays the given techs out as a tree growing to the right: a tech one column after the deepest
     * tech it needs, the techs that end a branch one to a row, and every other tech level with the
     * middle of the techs that grow from it. A tech needing several hangs from the first it lists.
     * Techs that need nothing start a tree each, one under the other.
     */
    public static Map<String, Spot> web(Collection<Tech> shown) {
        Map<String, Tech> byId = new LinkedHashMap<>();
        for (Tech t : shown) byId.put(t.id(), t);
        Map<String, List<Tech>> children = new LinkedHashMap<>();
        List<Tech> roots = new ArrayList<>();
        for (Tech t : shown) {
            String parent = t.requires().stream().filter(byId::containsKey).findFirst().orElse(null);
            if (parent == null) roots.add(t);
            else children.computeIfAbsent(parent, k -> new ArrayList<>()).add(t);
        }
        Map<String, Spot> out = new LinkedHashMap<>();
        int[] next = {0};
        for (Tech r : roots) place(r, byId, children, out, next);
        return out;
    }

    private static int place(Tech t, Map<String, Tech> byId, Map<String, List<Tech>> children, Map<String, Spot> out, int[] next) {
        int col = 0;
        for (String r : t.requires()) {
            Spot s = out.get(r);
            if (s != null) col = Math.max(col, s.col() + 1);
        }
        // Its own spot first (a row to be settled), so its children know their column.
        out.put(t.id(), new Spot(col, 0));
        List<Tech> kids = children.getOrDefault(t.id(), List.of());
        int row;
        if (kids.isEmpty()) {
            row = next[0]++;
        } else {
            int first = Integer.MAX_VALUE, last = Integer.MIN_VALUE;
            for (Tech k : kids) {
                int r = place(k, byId, children, out, next);
                first = Math.min(first, r);
                last = Math.max(last, r);
            }
            row = (first + last) / 2;
        }
        out.put(t.id(), new Spot(col, row));
        return row;
    }

    /** The tech that unlocks a block at the Workbench, if any. */
    public static Optional<Tech> unlocking(String block) {
        return ALL.stream().filter(t -> t.unlocks().contains(block)).findFirst();
    }

    /**
     * Splits points between techs by share. Techs with share 0 get nothing; if every share is 0
     * the result is empty (the caller keeps the points).
     */
    public static Map<String, Double> split(double points, Collection<String> techs, Map<String, Integer> shares) {
        Map<String, Double> out = new LinkedHashMap<>();
        int total = 0;
        for (String t : techs) total += Math.max(0, shares.getOrDefault(t, 1));
        if (total == 0 || points <= 0) return out;
        for (String t : techs) {
            int s = Math.max(0, shares.getOrDefault(t, 1));
            if (s > 0) out.put(t, points * s / total);
        }
        return out;
    }

    /** Skill levels as in the design doc. Only novice and apprentice can be reached so far. */
    public enum Skill {
        NOVICE(1.0), APPRENTICE(1.25), JOURNEYMAN(1.5), EXPERT(1.8), MASTER(2.2);

        public final double multiplier;

        Skill(double multiplier) {
            this.multiplier = multiplier;
        }
    }

    /** Game ticks of work (24000 a day) that make a novice an apprentice: 3 days. */
    public static final long APPRENTICE_TICKS = 3 * 24000L;

    public static Skill skill(long ticksWorked) {
        return ticksWorked >= APPRENTICE_TICKS ? Skill.APPRENTICE : Skill.NOVICE;
    }
}
