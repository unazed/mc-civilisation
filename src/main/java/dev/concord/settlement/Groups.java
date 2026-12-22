package dev.concord.settlement;

import dev.concord.data.ConcordData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Grouped imports (the owner's design): a machine's recipes whose input is one of a group's members
 * show as one import, and the chief picks which members may come, in priority order: workers
 * fetch the first allowed one the stores have. Fuel is every furnace fuel; the others are item tags
 * (`#concord:crushables`). A group's id is its import's name in the flow ("concord:fuel").
 */
public final class Groups {
    private Groups() {
    }

    public static final String FUEL = "concord:fuel", CRUSHABLES = "concord:crushables";
    /** Groups that are item tags of the same id. */
    public static final List<String> TAGGED = List.of(CRUSHABLES);
    /** What most fires burn till the chief says otherwise (a kind's own: Freight.fuels). */
    static final List<String> STANDARD_FUELS = List.of("minecraft:coal", "minecraft:charcoal", "concord:bituminous_coal");

    public static boolean isGroup(String id) {
        return id.equals(FUEL) || TAGGED.contains(id);
    }

    private static TagKey<Item> tag(String group) {
        return TagKey.create(Registries.ITEM, ResourceLocation.parse(group));
    }

    /** A tagged group's members (item ids), in the tag's order. */
    public static List<String> tagMembers(String group) {
        List<String> out = new ArrayList<>();
        BuiltInRegistries.ITEM.getTag(tag(group)).ifPresent(set -> set.forEach(h -> out.add(BuiltInRegistries.ITEM.getKey(h.value()).toString())));
        return out;
    }

    /** The tagged group an item belongs to, or null (fuel isn't one: any recipe may burn it). */
    public static String groupOf(String item) {
        Item it = Planting.item(item);
        if (it == null) return null;
        for (String g : TAGGED) if (it.builtInRegistryHolder().is(tag(g))) return g;
        return null;
    }

    public static boolean member(String group, String item) {
        if (group.equals(FUEL)) return Fuels.burn(Planting.item(item)) > 0;
        return group.equals(groupOf(item));
    }

    /** The members allowed, in priority order: the chief's list, else every member (fuel: what its kind burns to begin with). */
    public static List<String> allowed(ServerLevel level, ConcordData data, BlockPos controller, String group) {
        List<String> chosen = data.allowed(SettlementService.dimensionId(level), controller, group);
        if (chosen != null) return chosen;
        if (!group.equals(FUEL)) return tagMembers(group);
        List<String> own = Freight.at(level, controller).fuels();
        return own.isEmpty() ? STANDARD_FUELS : own;
    }

    /** The first allowed member that passes (one the stores have, say), or null. */
    public static String pick(ServerLevel level, ConcordData data, BlockPos controller, String group, Predicate<String> has) {
        for (String m : allowed(level, data, controller, group)) if (has.test(m)) return m;
        return null;
    }

    /**
     * Every member the chief can choose from, allowed ones first in their order: a tagged group's
     * members; or for fuel, what burns in the stockpiles the structure draws from (held there, or a
     * container kept for it), and nothing else: a fuel allowed that no stockpile has isn't listed
     * till one does.
     */
    public static List<String> choices(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String group) {
        List<String> allowed = allowed(level, data, controller, group);
        if (!group.equals(FUEL)) {
            List<String> out = new ArrayList<>(allowed);
            for (String m : tagMembers(group)) if (!out.contains(m)) out.add(m);
            return out;
        }
        List<String> kept = new ArrayList<>();
        if (s != null) for (BlockPos c : Logistics.sourcePlaces(level, data, s, controller)) {
            Stockpile.open(level, c).ifPresent(sp -> {
                for (var e : sp.view().entries()) {
                    String id = Planting.id(e.item().getItem());
                    if (Fuels.burn(e.item().getItem()) > 0 && !kept.contains(id)) kept.add(id);
                }
            });
        }
        kept.sort(null);
        List<String> out = new ArrayList<>();
        for (String m : allowed) if (kept.contains(m)) out.add(m);
        for (String m : kept) if (!out.contains(m)) out.add(m);
        return out;
    }

    /** Those choices as a screen shows them: how many are stored, whether it's allowed, what it burns for. */
    static List<dev.concord.network.StaffView.Member> members(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String group) {
        List<String> allowed = allowed(level, data, controller, group);
        List<dev.concord.network.StaffView.Member> out = new ArrayList<>();
        for (String m : choices(level, data, s, controller, group)) {
            out.add(new dev.concord.network.StaffView.Member(m, Workshops.stored(level, data, s, controller, m), allowed.contains(m),
                    group.equals(FUEL) ? Fuels.burn(Planting.item(m)) : 0));
        }
        return out;
    }

    /** What a structure may burn and what else could be, for its screen's Fuel tab. */
    public static List<dev.concord.network.StaffView.Member> fuels(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller) {
        return members(level, data, s, controller, FUEL);
    }

    /** A member ticked, unticked or moved up or down the priority list, in a workshop's screen or a Fuel tab. */
    public static void act(ServerPlayer player, dev.concord.network.GroupPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.structure().getCenter()) > 16 * 16) return;
        if (p.group().equals(Logistics.TOOLS)) {
            Toolkits.act(player, level, p);
            return;
        }
        boolean workshop = Workshops.isWorkshop(level, p.structure());
        if (!workshop && (!p.group().equals(FUEL) || Freight.at(level, p.structure()).fuels().isEmpty()) || !isGroup(p.group()) || !member(p.group(), p.item())) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.structure()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        List<String> next = new ArrayList<>(allowed(level, data, p.structure(), p.group()));
        int i = next.indexOf(p.item());
        switch (p.action()) {
            case "allow" -> {
                if (i < 0) next.add(p.item());
            }
            case "deny" -> next.remove(p.item());
            // Up and down are past the next one listed: an allowed fuel no stockpile has isn't.
            case "up", "down" -> {
                List<String> listed = choices(level, data, s.get(), p.structure(), p.group());
                int step = p.action().equals("up") ? -1 : 1;
                for (int j = i + step; i >= 0 && j >= 0 && j < next.size(); j += step) {
                    if (!listed.contains(next.get(j))) continue;
                    java.util.Collections.swap(next, i, j);
                    break;
                }
            }
            default -> {
                return;
            }
        }
        data.setAllowed(dim, p.structure(), p.group(), next);
        if (!workshop) return; // its screen asks again itself
        Workshops.changed();
        Workshops.sendView(player, level, p.structure());
    }
}
