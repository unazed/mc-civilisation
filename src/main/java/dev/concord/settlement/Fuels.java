package dev.concord.settlement;

import dev.concord.data.ConcordData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;

import java.util.Set;

/**
 * Fuels: what an item burns for in a furnace, each structure's allow-list, and each fuel's
 * properties for a firebox (sim/flows/Fuel), read from `data/<ns>/concord/fuel/*.json` on reload
 * (an "item" or a "#tag"); a fuel without data is worked out from its vanilla burn time.
 */
public final class Fuels {
    private Fuels() {
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final String DIR = "concord/fuel";
    private static java.util.Map<String, dev.concord.sim.flows.Fuel> byItem = java.util.Map.of();
    private static java.util.List<java.util.Map.Entry<net.minecraft.tags.TagKey<Item>, dev.concord.sim.flows.Fuel>> byTag = java.util.List.of();

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.AddReloadListenerEvent.class,
                e -> e.addListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) Fuels::reload));
    }

    private static void reload(net.minecraft.server.packs.resources.ResourceManager rm) {
        java.util.Map<String, dev.concord.sim.flows.Fuel> items = new java.util.HashMap<>();
        java.util.List<java.util.Map.Entry<net.minecraft.tags.TagKey<Item>, dev.concord.sim.flows.Fuel>> tags = new java.util.ArrayList<>();
        rm.listResources(DIR, p -> p.getPath().endsWith(".json")).forEach((loc, res) -> {
            try (java.io.Reader r = res.openAsReader()) {
                StringBuilder b = new StringBuilder();
                char[] buf = new char[4096];
                for (int n; (n = r.read(buf)) > 0; ) b.append(buf, 0, n);
                if (!(dev.concord.sim.econ.Json.parse(b.toString()) instanceof java.util.Map<?, ?> m)) throw new IllegalArgumentException("not an object");
                String what = (String) m.get("item");
                dev.concord.sim.flows.Fuel f = new dev.concord.sim.flows.Fuel(what, num(m, "mj_per_kg"), num(m, "mass"), num(m, "moisture"),
                        num(m, "volatiles"), num(m, "ash"), num(m, "sulphur"), num(m, "air"), num(m, "ignition"));
                if (what.startsWith("#")) tags.add(java.util.Map.entry(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                        net.minecraft.resources.ResourceLocation.parse(what.substring(1))), f));
                else items.put(what, f);
            } catch (Exception ex) {
                LOGGER.warn("Concord: fuel {} can't be read: {}", loc, ex.getMessage());
            }
        });
        byItem = java.util.Map.copyOf(items);
        byTag = java.util.List.copyOf(tags);
    }

    private static double num(java.util.Map<?, ?> m, String key) {
        if (!(m.get(key) instanceof Number n)) throw new IllegalArgumentException("no " + key);
        return n.doubleValue();
    }

    /** A fuel's properties from the table alone (the item's own, else a tag it's in); null if it isn't in it. */
    public static dev.concord.sim.flows.Fuel listed(Item item) {
        dev.concord.sim.flows.Fuel f = byItem.get(Planting.id(item));
        if (f != null) return f;
        for (var e : byTag) if (item.builtInRegistryHolder().is(e.getKey())) return e.getValue();
        return null;
    }

    /** Every item the table names, by id: its own entries, then its tags' members. */
    public static java.util.List<String> listed() {
        java.util.List<String> out = new java.util.ArrayList<>(new java.util.TreeSet<>(byItem.keySet()));
        for (var e : byTag) {
            net.minecraft.core.registries.BuiltInRegistries.ITEM.getTagOrEmpty(e.getKey()).forEach(h -> {
                String id = Planting.id(h.value());
                if (!out.contains(id)) out.add(id);
            });
        }
        return out;
    }

    /** A fuel's properties: its data (the item's own, else a tag it's in), else from its burn time; null if it doesn't burn. */
    public static dev.concord.sim.flows.Fuel spec(Item item) {
        String id = Planting.id(item);
        dev.concord.sim.flows.Fuel f = byItem.get(id);
        if (f != null) return f;
        for (var e : byTag) if (item.builtInRegistryHolder().is(e.getKey())) return e.getValue();
        int ticks = burn(item);
        return ticks > 0 ? dev.concord.sim.flows.Fuel.fromBurnTicks(id, ticks) : null;
    }
    /** The fuels a structure may burn (item ids, in priority order): its fuel group's allowed members. */
    public static Set<String> allowed(ServerLevel level, ConcordData data, BlockPos controller) {
        return new java.util.LinkedHashSet<>(Groups.allowed(level, data, controller, Groups.FUEL));
    }

    /** Whether an item lights from cold. */
    static boolean kindles(String id) {
        Item item = Planting.item(id);
        dev.concord.sim.flows.Fuel f = item == null ? null : spec(item);
        return f != null && f.kindles();
    }

    /**
     * What a firebox takes next of the fuels allowed (in order) that there are any of: kindling, under
     * fuel that won't catch; more of what's in it; or, empty, the first of them (one that won't light
     * from cold only if there's kindling to follow it, or it's still alight). Null: nothing to be had.
     */
    static Item next(java.util.Collection<String> allowed, java.util.function.Predicate<String> has, dev.concord.block.FireboxBlockEntity f) {
        ItemStack in = f.stack(dev.concord.block.FireboxBlockEntity.FUEL);
        java.util.List<String> had = allowed.stream().filter(id -> Planting.item(id) != null && has.test(id)).toList();
        for (String id : had) {
            Item item = Planting.item(id);
            if (f.wantsKindling() ? kindles(id) : !in.isEmpty() ? in.is(item)
                    : f.lit() || kindles(id) || had.stream().anyMatch(Fuels::kindles)) return item;
        }
        return null;
    }

    /** What an item burns for in a furnace (ticks), or 0: not a fuel, or one that leaves something behind (a lava bucket). */
    public static int burn(Item item) {
        ItemStack one = new ItemStack(item);
        return one.hasCraftingRemainingItem() ? 0 : Math.max(0, one.getBurnTime(RecipeType.SMELTING));
    }
}
