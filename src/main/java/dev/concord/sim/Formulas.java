package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Chemical formulas (the owner's ask, 2026-12-11, as GregTech labels its materials): what a fluid, a
 * thing carried in one, or an item is made of. A mixture (tar, coal, a rock) gets the most of what's in
 * it and a "?" for the rest, as GregTech marks what it doesn't spell out. Plain Java, unit tested.
 */
public final class Formulas {
    private Formulas() {
    }

    /** Tar is naphthalene more than anything; creosote cresols; the oils are named for their chief part. */
    private static final Map<String, String> FLUIDS = Map.of(
            "water", "H₂O", "steam", "H₂O", "air", "N₂ + O₂", "flue", "N₂ + CO₂ + H₂O", "coal_gas", "H₂ + CH₄ + CO",
            "tar", "C₁₀H₈?", "light_oil", "C₆H₆?", "carbolic_oil", "C₆H₅OH?", "creosote", "C₇H₈O?", "anthracene_oil", "C₁₄H₁₀?");

    /** Silt is ground gangue, the rock an ore sat in: quartz mostly. Smoke is soot. */
    private static final Map<String, String> CARRIED = Map.of(
            "salt", "NaCl", "ammonia", "NH₃", "silt", "SiO₂?", "smoke", "C?", "water", "H₂O", "tar", "C₁₀H₈?",
            "volatiles", "H₂ + CH₄ + CO?",
            "wood_gas", "CO + H₂ + CH₄ + CO₂?");

    private static final Map<String, String> ITEMS = Map.ofEntries(
            Map.entry("concord:hematite", "Fe₂O₃"), Map.entry("concord:magnetite", "Fe₃O₄"), Map.entry("concord:limonite", "FeO(OH)·nH₂O"),
            Map.entry("concord:siderite", "FeCO₃"), Map.entry("concord:pyrite", "FeS₂"), Map.entry("concord:chalcopyrite", "CuFeS₂"),
            Map.entry("concord:malachite", "Cu₂CO₃(OH)₂"), Map.entry("concord:galena", "PbS"), Map.entry("concord:sphalerite", "ZnS"),
            Map.entry("concord:cassiterite", "SnO₂"), Map.entry("concord:wolframite", "(Fe,Mn)WO₄"), Map.entry("concord:chromite", "FeCr₂O₄"),
            Map.entry("concord:pentlandite", "(Fe,Ni)₉S₈"), Map.entry("concord:bauxite", "Al(OH)₃?"), Map.entry("concord:pyrolusite", "MnO₂"),
            Map.entry("concord:gold", "Au"), Map.entry("concord:placer_gold", "Au"), Map.entry("concord:cinnabar", "HgS"),
            Map.entry("concord:graphite", "C"), Map.entry("concord:sulfur", "S"), Map.entry("concord:anthracite", "C"),
            Map.entry("concord:halite", "NaCl"), Map.entry("concord:sylvite", "KCl"), Map.entry("concord:gypsum", "CaSO₄·2H₂O"),
            Map.entry("concord:borax", "Na₂B₄O₇·10H₂O"), Map.entry("concord:nitre", "KNO₃"), Map.entry("concord:fluorite", "CaF₂"),
            Map.entry("concord:limestone", "CaCO₃"), Map.entry("concord:dolomite", "CaMg(CO₃)₂"), Map.entry("concord:marble", "CaCO₃"),
            Map.entry("concord:fireclay", "Al₂Si₂O₅(OH)₄?"), Map.entry("concord:kaolin", "Al₂Si₂O₅(OH)₄"),
            Map.entry("concord:mica", "KAl₂(AlSi₃O₁₀)(OH)₂"), Map.entry("concord:quartz", "SiO₂"), Map.entry("concord:amethyst", "SiO₂"),
            Map.entry("concord:beryl", "Be₃Al₂Si₆O₁₈"), Map.entry("concord:garnet", "Fe₃Al₂(SiO₄)₃"), Map.entry("concord:jade", "NaAlSi₂O₆"),
            Map.entry("concord:lazurite", "Na₃Ca(Al₃Si₃O₁₂)S"), Map.entry("concord:diamond", "C"),
            Map.entry("concord:crushed_cassiterite", "SnO₂"), Map.entry("concord:tin_concentrate", "SnO₂"),
            Map.entry("concord:crushed_malachite", "Cu₂CO₃(OH)₂"), Map.entry("concord:copper_concentrate", "Cu₂CO₃(OH)₂"),
            Map.entry("concord:crushed_gold_ore", "Au"), Map.entry("concord:quartz_sand", "SiO₂"),
            Map.entry("concord:garnet_abrasive", "Fe₃Al₂(SiO₄)₃"), Map.entry("concord:salt", "NaCl"), Map.entry("concord:coke", "C"),
            Map.entry("concord:peat", "C₂H₂O?"), Map.entry("concord:lignite", "C₃H₂O?"), Map.entry("concord:bituminous_coal", "C₅H₃?"),
            Map.entry("concord:basalt", "CaAl₂Si₂O₈ + (Mg,Fe)SiO₃?"), Map.entry("concord:obsidian", "SiO₂?"),
            Map.entry("concord:pumice", "SiO₂?"), Map.entry("concord:obsidian_grit", "SiO₂?"), Map.entry("concord:pumice_powder", "SiO₂?"),
            Map.entry("concord:pitch", "C?"), Map.entry("concord:ash", "CaCO₃ + K₂CO₃?"),
            Map.entry("minecraft:charcoal", "C"), Map.entry("minecraft:iron_ingot", "Fe"), Map.entry("minecraft:copper_ingot", "Cu"),
            Map.entry("minecraft:gold_ingot", "Au"));

    /** Every item with a formula, by full id. */
    public static java.util.Set<String> items() {
        return ITEMS.keySet();
    }

    /** A fluid's formula by its id, or null. */
    public static String fluid(String id) {
        return FLUIDS.get(id);
    }

    /** The formula of something a fluid carries (salt, silt), or null. */
    public static String carried(String what) {
        return CARRIED.get(what);
    }

    /** An item's formula by its full id ("concord:hematite"), or null. */
    public static String item(String id) {
        return ITEMS.get(id);
    }

    /**
     * A fluid with things in it: its own formula, then each thing's ("H₂O + NaCl" for salt water). A
     * thing with no formula is left out; a fluid with none gives null.
     */
    public static String mixed(String fluid, List<String> carrying) {
        String base = fluid(fluid);
        if (base == null) return null;
        List<String> parts = new ArrayList<>(List.of(base));
        for (String c : carrying) {
            String f = carried(c);
            if (f != null && !parts.contains(f)) parts.add(f);
        }
        return String.join(" + ", parts);
    }
}
