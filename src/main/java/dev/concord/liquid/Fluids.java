package dev.concord.liquid;

import dev.concord.sim.flows.Fluid;

import java.util.List;
import java.util.Map;

/**
 * The fluids there are (slice 4 of heat, gas and liquids): the built-in water, air and flue gas, and
 * any more from `data/<ns>/concord/fluid/*.json` on reload ({"id", "gas", "density" or
 * "gas_constant", "viscosity", "specific_heat", "bulk_modulus", "carries": [...], "boils", "freezes"};
 * temperatures in °C). A data file with a built-in's id replaces it.
 */
public final class Fluids {
    private Fluids() {
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final String DIR = "concord/fluid";
    private static final Map<String, Fluid> BUILT_IN = Map.ofEntries(Map.entry("water", Fluid.WATER), Map.entry("air", Fluid.AIR),
            Map.entry("flue", Fluid.FLUE), Map.entry("steam", Fluid.STEAM), Map.entry("coal_gas", Fluid.COAL_GAS), Map.entry("tar", Fluid.TAR),
            Map.entry("light_oil", Fluid.LIGHT_OIL), Map.entry("carbolic_oil", Fluid.CARBOLIC_OIL), Map.entry("creosote", Fluid.CREOSOTE),
            Map.entry("anthracene_oil", Fluid.ANTHRACENE_OIL));
    /** The gases pipes carry (the rest go in flues). */
    private static final java.util.Set<String> PIPED_GASES = java.util.Set.of(Fluid.STEAM.name(), Fluid.COAL_GAS.name());
    private static Map<String, Fluid> byId = BUILT_IN;

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.AddReloadListenerEvent.class,
                e -> e.addListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) Fluids::reload));
    }

    private static void reload(net.minecraft.server.packs.resources.ResourceManager rm) {
        Map<String, Fluid> out = new java.util.HashMap<>(BUILT_IN);
        rm.listResources(DIR, p -> p.getPath().endsWith(".json")).forEach((loc, res) -> {
            try (java.io.Reader r = res.openAsReader()) {
                StringBuilder b = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = r.read(buf)) > 0; ) b.append(buf, 0, n);
                if (!(dev.concord.sim.econ.Json.parse(b.toString()) instanceof Map<?, ?> m)) throw new IllegalArgumentException("not an object");
                String id = (String) m.get("id");
                List<String> carries = new java.util.ArrayList<>();
                if (m.get("carries") instanceof List<?> l) for (Object o : l) carries.add(String.valueOf(o));
                boolean gas = Boolean.TRUE.equals(m.get("gas"));
                Fluid f = gas ? Fluid.gas(id, num(m, "gas_constant"), num(m, "viscosity"), num(m, "specific_heat"), carries)
                        : Fluid.liquid(id, num(m, "density"), num(m, "viscosity"), num(m, "specific_heat"), num(m, "bulk_modulus"), carries,
                        opt(m, "boils") + 273.15, opt(m, "freezes") + 273.15);
                // How it boils (sim/flows/Phase): what into, by which curve, the heat it takes, and what goes over with the vapour.
                if (m.get("boils_into") instanceof String vapour) {
                    List<String> off = new java.util.ArrayList<>();
                    if (m.get("boils_off") instanceof List<?> l) for (Object o : l) off.add(String.valueOf(o));
                    f = f.with(new dev.concord.sim.flows.Phase(id, vapour, m.get("boiling_curve") instanceof String c ? c : "", num(m, "latent"), off,
                            m.get("volatility") instanceof Number v ? v.doubleValue() : 1));
                }
                out.put(id, f);
            } catch (Exception ex) {
                LOGGER.warn("Concord: fluid {} can't be read: {}", loc, ex.getMessage());
            }
        });
        byId = Map.copyOf(out);
        Fluid.know(byId.values());
    }

    private static double num(Map<?, ?> m, String key) {
        if (!(m.get(key) instanceof Number n)) throw new IllegalArgumentException("no " + key);
        return n.doubleValue();
    }

    private static double opt(Map<?, ?> m, String key) {
        return m.get(key) instanceof Number n ? n.doubleValue() : Double.NaN;
    }

    /** Every liquid's id (water first, the rest by name): what a liquid source can give. */
    public static List<String> liquids() {
        List<String> out = new java.util.ArrayList<>();
        for (var e : byId.entrySet()) if (!e.getValue().gas() && !e.getKey().equals("water")) out.add(e.getKey());
        java.util.Collections.sort(out);
        out.add(0, "water");
        return out;
    }

    /** What pipes carry (water first, the other liquids by name, then steam and coal gas): what a liquid source can give. */
    public static List<String> piped() {
        List<String> out = liquids();
        for (String g : List.of(Fluid.STEAM.name(), Fluid.COAL_GAS.name())) if (byId.containsKey(g)) out.add(g);
        return out;
    }

    /** Whether pipes carry a fluid: any liquid, and steam and coal gas of the gases. */
    public static boolean piped(String id) {
        Fluid f = get(id);
        return f != null && (!f.gas() || PIPED_GASES.contains(id));
    }

    /** Every fluid's id. */
    public static java.util.Set<String> ids() {
        return byId.keySet();
    }

    /** A fluid by id, or null. */
    public static Fluid get(String id) {
        return id == null || id.isEmpty() ? null : byId.get(id);
    }
}
