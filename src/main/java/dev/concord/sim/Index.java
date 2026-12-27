package dev.concord.sim;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The journal's index (the owner's ask and layout, 2026-12-27): every block and item that has a card
 * (item/Card), under a few headings, by the names their words are kept under; and what's worth looking at
 * beside each. The words are the cards' own and concord.card.&lt;key&gt;.more, under the journal's rule on
 * numbers (JournalFigures). CardTests fails on a card that's under no heading. Pure.
 */
public final class Index {
    /** Only shown to operators: things there's no way to make. */
    public static final String CREATIVE = "creative";
    /** The liquids and gases: by their ids, not a card's (client/Substances has their pages). Any more read from data come after. */
    public static final String FLUIDS = "fluids";
    /** Headings, in order, and what's under each. */
    public static final Map<String, List<String>> SECTIONS = new LinkedHashMap<>();
    private static final Map<String, List<String>> ALONGSIDE = new LinkedHashMap<>();

    static {
        SECTIONS.put("settlement", List.of("town_hall", "stockpile", "house", "granary", "workbench", "study_desk", "library", "market", "market_counter",
                "copper_coin", "marking_tool"));
        SECTIONS.put("land", List.of("farm", "channel", "soil_probe", "pen", "forester_lodge", "mine", "prospectors_pick"));
        SECTIONS.put("workshops", List.of("workshop", "quern", "kneading_trough", "oven", "stamp_battery", "washing_table", "forge", "smiths_anvil", "coining_bench", "tailors_bench"));
        SECTIONS.put("power", List.of("water_wheel", "paddle", "baffle", "windmill", "sail", "fantail", "shaft", "cogwheel", "gearbox", "step_up_gearbox", "clutch", "freewheel",
                "wall_bearing", "rope_pulley", "drive_rope", "take_up", "flywheel", "tachometer"));
        SECTIONS.put("heat", List.of("firebox", "blower", "flue", "flue_port", "shaft_furnace", "tuyere", "firebricks", "thermometer", "pressure_gauge"));
        SECTIONS.put("water", List.of("well", "intake", "pump", "tank", "solar_still", "check_valve", "stop_valve", "pipe_reducer", "pipe_port", "barrel_stand", "barrel", "wrench"));
        SECTIONS.put("pipes", List.of("pipe"));
        SECTIONS.put("steam", List.of("boiler", "boiler_shell", "boiler_feed", "steam_valve", "safety_valve", "blowdown_valve", "fusible_plug", "engine_bed", "cylinder",
                "crosshead_guide", "governor", "condenser", "condenser_water_box", "hotwell", "steam_trap"));
        SECTIONS.put("coal", List.of("clamp_stake", "kiln_crown", "kiln_vent", "beehive_oven", "beehive_door", "offtake", "heating_wall", "gas_outlet", "tar_tap", "gasholder", "gas_burner",
                "tar_still", "still_worm", "still_receiver", "pitch_bay"));
        SECTIONS.put(FLUIDS, List.of("water", "tar", "light_oil", "carbolic_oil", "creosote", "anthracene_oil", "air", "flue", "steam", "coal_gas", "wood_gas", "ammonia"));
        SECTIONS.put("tools", List.of("copper_pickaxe", "copper_axe", "copper_hoe", "bronze_pickaxe", "bronze_axe", "bronze_hoe"));
        SECTIONS.put("materials", List.of("flour", "dough", "salt", "ash", "coke", "pitch", "firebrick", "tin_concentrate", "copper_concentrate", "slag", "iron_bloom", "hot_iron_bloom",
                "wrought_iron", "pig_iron", "lead_ingot", "tin_ingot", "copper_billet", "bronze_ingot", "bronze_billet"));
        SECTIONS.put(CREATIVE, List.of("test_engine", "test_load", "liquid_source", "liquid_sink", "gas_source", "gas_sink", "heat_source", "debug_tool"));

        together("water", "well", "intake", "pump", "tank");
        together("air", "blower");
        together("flue", "firebox");
        together("steam", "boiler", "engine_bed", "condenser", "steam_trap");
        together("coal_gas", "offtake", "condenser", "gasholder", "heating_wall", "gas_burner");
        together("tar", "tar_tap", "tar_still", "pitch_bay");
        for (String cut : TarStill.CUTS) together(cut, "tar_still", "still_receiver");
        together("farm", "marking_tool", "channel", "soil_probe");
        together("forester_lodge", "marking_tool");
        together("stockpile", "granary", "barrel_stand");
        together("workbench", "study_desk", "library");
        together("market", "market_counter", "copper_coin", "coining_bench");
        together("mine", "prospectors_pick");
        together("quern", "kneading_trough", "oven", "workshop");
        together("stamp_battery", "washing_table", "shaft_furnace");
        together("forge", "smiths_anvil", "firebox");
        together("coining_bench", "forge");
        together("tailors_bench", "pen", "workshop");
        together("water_wheel", "paddle", "baffle");
        together("windmill", "sail", "fantail");
        together("shaft", "cogwheel", "wall_bearing", "gearbox");
        together("clutch", "freewheel");
        together("step_up_gearbox", "cogwheel");
        together("rope_pulley", "drive_rope", "take_up");
        together("tachometer", "shaft");
        together("firebox", "flue", "blower", "thermometer", "pressure_gauge");
        together("flue", "flue_port");
        together("shaft_furnace", "tuyere", "firebricks", "blower");
        together("pipe", "pipe_reducer", "pipe_port", "stop_valve", "wrench");
        together("well", "pump");
        together("pump", "check_valve");
        together("intake", "pump", "solar_still");
        together("tank", "barrel_stand", "barrel");
        together("boiler", "boiler_shell", "boiler_feed", "steam_valve", "safety_valve", "fusible_plug", "blowdown_valve");
        together("engine_bed", "cylinder", "crosshead_guide", "governor", "flywheel");
        together("condenser", "condenser_water_box", "hotwell");
        together("steam_trap", "steam_valve");
        together("kiln_crown", "kiln_vent", "flue");
        together("beehive_oven", "beehive_door", "firebricks");
        together("offtake", "heating_wall", "condenser", "gas_outlet", "tar_tap", "gasholder");
        together("gas_burner", "gasholder");
        together("tar_still", "still_worm", "still_receiver", "pitch_bay", "barrel_stand");
    }

    private Index() {
    }

    /** The first goes with each of the rest, and they with it. */
    private static void together(String key, String... others) {
        for (String o : others) {
            beside(key, o);
            beside(o, key);
        }
    }

    private static void beside(String key, String other) {
        List<String> of = ALONGSIDE.computeIfAbsent(key, k -> new java.util.ArrayList<>());
        if (!of.contains(other)) of.add(other);
    }

    /** What a card's words are kept under is what it's found by, but for a full barrel, which is found as a barrel. */
    public static String key(String card) {
        return card.equals("barrel_full") ? "barrel" : card;
    }

    /** The heading something's under, or null. */
    public static String section(String key) {
        for (var e : SECTIONS.entrySet()) if (e.getValue().contains(key)) return e.getKey();
        return null;
    }

    public static List<String> alongside(String key) {
        return ALONGSIDE.getOrDefault(key, List.of());
    }
}
