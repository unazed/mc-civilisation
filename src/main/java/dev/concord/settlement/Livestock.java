package dev.concord.settlement;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.concord.Concord;
import dev.concord.sim.Husbandry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.MushroomCow;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.common.IShearable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which animals a pen keeps (the owner's rule, 2026-12-26): any whose own loot has something to eat
 * in it, and any that's milked or shorn; any mod's. Not a monster (a hoglin) or the undead, nor what the
 * game breeds with nothing (a polar bear): there'd be nothing to feed it. What one eats is what it's bred with. Vanilla's four are as sim/Husbandry has them; the rest are
 * worked out from one of each made to be asked, once until the data packs are loaded again.
 */
public final class Livestock {
    private Livestock() {
    }

    /** Milked into a bucket. The game has no word for it (each does it in its own code), so they're listed. */
    public static final TagKey<EntityType<?>> MILKED = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(Concord.MODID, "milked"));

    /** Eats grass, though it isn't bred with wheat (what is, grazes). */
    public static final TagKey<EntityType<?>> GRAZERS = TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(Concord.MODID, "grazers"));

    /** The most things one kind's fed on, the farmed ones first. */
    private static final int FODDER = 6;

    /** A kind a pen keeps: whether it's milked or shorn, and what its slaughter can give. */
    public record Stock(Husbandry.Kind kind, boolean milked, boolean shorn, List<String> carcass) {
    }

    private static final Stock NONE = new Stock(null, false, false, List.of());
    private static final Map<EntityType<?>, Stock> KNOWN = new HashMap<>();
    /** The loot tables they were worked out from: others (a reload, another world) and it's done afresh. */
    private static Object from;

    /** What a pen makes of an animal, or null: it isn't kept. */
    public static Stock of(ServerLevel level, EntityType<?> type) {
        Object now = level.getServer().reloadableRegistries();
        if (from != now) {
            KNOWN.clear();
            from = now;
        }
        Stock known = KNOWN.get(type);
        if (known == null) KNOWN.put(type, known = look(level, type));
        return known == NONE ? null : known;
    }

    /** By a kind's id: one of Husbandry's four, or an entity's. */
    public static Stock byId(ServerLevel level, String id) {
        Husbandry.Kind kind = Husbandry.byId(id);
        ResourceLocation at = ResourceLocation.tryParse(kind == null ? id : kind.entity());
        return at == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(at).map(t -> of(level, t)).orElse(null);
    }

    private static Stock look(ServerLevel level, EntityType<?> type) {
        Entity made = type.create(level);
        if (!(made instanceof Animal a)) {
            if (made != null) made.discard();
            return NONE;
        }
        try {
            // Shears turn a mooshroom into a cow: that's not a fleece.
            boolean milked = type.is(MILKED), shorn = a instanceof IShearable && !(a instanceof MushroomCow);
            List<String> carcass = carcass(level, a);
            boolean food = false;
            for (String i : carcass) food |= new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(i))).has(DataComponents.FOOD);
            List<String> fodder = fodder(a);
            if (a instanceof Enemy || type.is(EntityTypeTags.UNDEAD) || fodder.isEmpty() || !food && !milked && !shorn) return NONE;
            String entity = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
            Husbandry.Kind kind = Husbandry.byEntity(entity);
            if (kind == null) kind = new Husbandry.Kind(entity, entity, Husbandry.appetite(type.getWidth(), type.getHeight()),
                    type.is(GRAZERS) || a.isFood(new ItemStack(Items.WHEAT)), fodder);
            return new Stock(kind, milked, shorn, carcass);
        } finally {
            a.discard();
        }
    }

    /** Too dear for a trough, whatever's bred with them. */
    private static final Set<Item> TREATS = Set.of(Items.GOLDEN_CARROT, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE);

    /** What it's bred with, what the four are fed first; empty: nothing. */
    private static List<String> fodder(Animal a) {
        Set<String> out = new LinkedHashSet<>();
        for (Husbandry.Kind k : Husbandry.KINDS) for (String f : k.fodder()) if (a.isFood(new ItemStack(Planting.item(f)))) out.add(f);
        for (Item i : BuiltInRegistries.ITEM) {
            if (out.size() >= FODDER) break;
            if (!TREATS.contains(i) && a.isFood(new ItemStack(i))) out.add(Planting.id(i));
        }
        return List.copyOf(out);
    }

    /** Every item its loot table names, whatever the odds, those of the tables it draws on too. */
    private static List<String> carcass(ServerLevel level, Animal a) {
        Set<String> out = new LinkedHashSet<>();
        table(level, a.getLootTable(), out, new HashSet<>());
        return new ArrayList<>(out);
    }

    private static void table(ServerLevel level, ResourceKey<LootTable> key, Set<String> out, Set<ResourceKey<LootTable>> seen) {
        if (!seen.add(key)) return;
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        LootTable.DIRECT_CODEC.encodeStart(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), table).result()
                .ifPresent(json -> entries(level, json, out, seen));
    }

    private static void entries(ServerLevel level, JsonElement json, Set<String> out, Set<ResourceKey<LootTable>> seen) {
        if (json.isJsonArray()) for (JsonElement e : json.getAsJsonArray()) entries(level, e, out, seen);
        if (!json.isJsonObject()) return;
        JsonObject o = json.getAsJsonObject();
        String type = o.has("type") && o.get("type").isJsonPrimitive() ? o.get("type").getAsString() : "";
        if (type.equals("minecraft:item") && o.has("name")) {
            ResourceLocation at = ResourceLocation.tryParse(o.get("name").getAsString());
            if (at != null && BuiltInRegistries.ITEM.containsKey(at)) out.add(at.toString());
        } else if (type.equals("minecraft:tag") && o.has("name")) {
            ResourceLocation at = ResourceLocation.tryParse(o.get("name").getAsString());
            if (at != null) BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, at)).forEach(h -> out.add(Planting.id(h.value())));
        } else if (type.equals("minecraft:loot_table") && o.has("value") && o.get("value").isJsonPrimitive()) {
            ResourceLocation at = ResourceLocation.tryParse(o.get("value").getAsString());
            if (at != null) table(level, ResourceKey.create(Registries.LOOT_TABLE, at), out, seen);
        }
        o.entrySet().forEach(e -> entries(level, e.getValue(), out, seen));
    }
}
