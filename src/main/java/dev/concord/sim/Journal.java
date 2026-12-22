package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The journal (the owner's ask, 2026-12-11, after GTNH's quest book): what each stepping stone is for.
 * Topics by system, each a run of entries in the order they're met. An entry opens with a tech (none:
 * from the start), and is done when its tasks are: a tech researched, a thing held or made, a structure
 * standing. A topic shows once its first entry is open; the entries past it are greyed until theirs
 * are. The words are in the lang file (`concord.journal.*`); the checks are the game's (settlement/Journals). Pure.
 */
public final class Journal {
    private Journal() {
    }

    /** What a task asks: a tech researched, an item in hand, an item made, or a structure (an Examples id) standing near. */
    public enum Kind { RESEARCH, HOLD, MAKE, FORM }

    public record Task(Kind kind, String what) {
    }

    /** An entry: its name, the tech that opens it ("" from the start), the structure it shows ("" none), its tasks. */
    public record Entry(String id, String tech, String structure, List<Task> tasks) {
    }

    /** A topic: its name and its entries, first met first. Its age is its first entry's tech's. */
    public record Topic(String id, List<Entry> entries) {
        public String tech() {
            return entries.get(0).tech();
        }
    }

    /** How an entry stands: not open yet, open and unread, read and underway, done. */
    public enum Mark { LOCKED, NEW, UNDERWAY, DONE }

    private static Task research(String tech) {
        return new Task(Kind.RESEARCH, tech);
    }

    private static Task hold(String item) {
        return new Task(Kind.HOLD, item);
    }

    private static Task make(String item) {
        return new Task(Kind.MAKE, item);
    }

    private static Task form(String structure) {
        return new Task(Kind.FORM, structure);
    }

    private static Entry entry(String id, String tech, String structure, Task... tasks) {
        return new Entry(id, tech, structure, List.of(tasks));
    }

    public static final List<Topic> TOPICS = List.of(
            new Topic("settling", List.of(
                    entry("founding", "", "", hold("concord:town_hall")),
                    entry("workbench", "workbench", "", research("workbench"), hold("concord:workbench")))),
            new Topic("food", List.of(
                    entry("farm", "agriculture", "", research("agriculture"), hold("concord:farm")),
                    entry("granary", "granary", "", research("granary"), hold("concord:granary")),
                    entry("irrigation", "irrigation", "", research("irrigation"), hold("concord:channel")),
                    entry("pen", "husbandry", "pen", research("husbandry"), form("pen")),
                    entry("baking", "baking", "", research("baking"), hold("concord:quern"), hold("concord:kneading_trough"), hold("concord:oven"), hold("concord:firebox"), hold("minecraft:bread")),
                    entry("logistics", "logistics", "", research("logistics")))),
            new Topic("wood", List.of(
                    entry("lodge", "forestry", "", research("forestry"), hold("concord:forester_lodge")),
                    entry("clamp", "charcoal_burning", "clamp", research("charcoal_burning"), form("clamp"), hold("minecraft:charcoal")),
                    entry("kiln", "charcoal_kilns", "kiln", research("charcoal_kilns"), form("kiln")))),
            new Topic("fire", List.of(
                    entry("firebox", "fire", "grate", research("fire"), hold("concord:firebox")),
                    entry("draught", "forced_draught", "", research("forced_draught"), hold("concord:blower")))),
            new Topic("power", List.of(
                    entry("shafts", "millwrighting", "", research("millwrighting"), hold("concord:shaft"), hold("concord:cogwheel"), hold("concord:large_cogwheel")),
                    entry("water_wheel", "millwrighting", "water_wheel", research("millwrighting"), form("water_wheel")),
                    entry("tachometer", "millwrighting", "", hold("concord:tachometer")),
                    entry("gearing", "gearing", "", research("gearing"), hold("concord:gearbox"), hold("concord:step_up_gearbox")),
                    entry("couplings", "gearing", "", hold("concord:clutch"), hold("concord:freewheel")),
                    entry("windmill", "windmills", "windmill", research("windmills"), form("windmill")),
                    entry("rope_drive", "rope_drives", "rope_drive", research("rope_drives"), hold("concord:rope_pulley")),
                    entry("joinery", "joinery", "", research("joinery"), hold("concord:joinery_shaft")))),
            new Topic("mining", List.of(
                    entry("prospecting", "mining", "", research("mining"), hold("concord:prospectors_pick"), hold("concord:mine")),
                    entry("furnace", "smelting", "furnace", research("smelting"), form("furnace"), hold("minecraft:copper_ingot")),
                    entry("smithy", "smelting", "", hold("concord:forge"), hold("concord:smiths_anvil"), hold("concord:copper_pickaxe")),
                    entry("tools", "smelting", "", hold("concord:copper_axe"), hold("concord:copper_hoe")),
                    entry("bronze", "smelting", "", hold("concord:bronze_ingot"), hold("concord:bronze_pickaxe")),
                    entry("stamping", "stamping", "", research("stamping"), hold("concord:stamp_battery")))),
            new Topic("water", List.of(
                    entry("pipes", "plumbing", "tank", research("plumbing"), make("concord:pipe_medium"), hold("concord:tank")),
                    entry("pump", "pumps", "", research("pumps"), hold("concord:pump")),
                    entry("well", "well_sinking", "", research("well_sinking"), hold("concord:well")))),
            new Topic("steam", List.of(
                    entry("boiler", "steam", "boiler", research("steam"), form("boiler")),
                    entry("engine", "steam_engines", "engine", research("steam_engines"), form("engine")),
                    entry("condenser", "condensing", "condenser", research("condensing"), form("condenser")))),
            new Topic("coke", List.of(
                    entry("beehive", "coke_ovens", "beehive", research("coke_ovens"), form("beehive"), hold("concord:coke")),
                    entry("by_product", "by_product_coking", "by_product_oven", research("by_product_coking"), form("by_product_oven")),
                    entry("tar_still", "tar_distilling", "tar_still", research("tar_distilling"), form("tar_still")))));

    /** A task's name in what's kept of a player's progress: its entry and its place in it. */
    public static String key(Entry e, int task) {
        return e.id() + "#" + task;
    }

    public static boolean open(Entry e, Set<String> researched) {
        return e.tech().isEmpty() || researched.contains(e.tech());
    }

    /** Whether a topic shows: its first entry is open. */
    public static boolean shown(Topic t, Set<String> researched) {
        return open(t.entries().get(0), researched);
    }

    public static boolean done(Entry e, Set<String> done) {
        for (int i = 0; i < e.tasks().size(); i++) if (!done.contains(key(e, i))) return false;
        return true;
    }

    /** How an entry stands: done once its tasks are (read or not), else unread or underway. */
    public static Mark mark(Entry e, Set<String> researched, Set<String> read, Set<String> done) {
        if (!open(e, researched)) return Mark.LOCKED;
        if (done(e, done) && (!e.tasks().isEmpty() || read.contains(e.id()))) return Mark.DONE;
        return read.contains(e.id()) ? Mark.UNDERWAY : Mark.NEW;
    }

    /** How a topic stands: something unread in it first, then something underway, done when all of it is. */
    public static Mark mark(Topic t, Set<String> researched, Set<String> read, Set<String> done) {
        boolean underway = false, all = true;
        for (Entry e : t.entries()) {
            Mark m = mark(e, researched, read, done);
            if (m == Mark.NEW) return Mark.NEW;
            if (m == Mark.UNDERWAY) underway = true;
            if (m != Mark.DONE) all = false;
        }
        return all ? Mark.DONE : underway ? Mark.UNDERWAY : shown(t, researched) ? Mark.UNDERWAY : Mark.LOCKED;
    }

    /** Every entry, a topic's together. */
    public static List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        for (Topic t : TOPICS) out.addAll(t.entries());
        return out;
    }
}
