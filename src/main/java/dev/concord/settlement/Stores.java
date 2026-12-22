package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * A structure's own stores (the owner's design, 2026-12-13): containers in its range (a chest, a
 * barrel: anything that holds items) marked with the marking tool, for a kind that can have them
 * ({@link KindRules#stores}). An out store is where its workers put what they've made instead of
 * walking each load to a stockpile; they cart it on a load at a time once it holds a load, and one
 * more as they leave work (settlement/WorkPlan: the same for every job). A workshop's is where it
 * keeps materials too: those stay, and are fetched before any stockpile's; and it has every storage
 * block in its room without marking ({@link WorkshopStores}). What's in a store isn't the
 * settlement's stock until it's carted. Nothing here is a screen: a store is an ordinary container.
 */
public final class Stores {
    /** A store's part: where workers put what's made. (An in store, what's fetched waiting to be used, is to come.) */
    public static final String OUT = "out";

    private Stores() {
    }

    private static IItemHandler open(Level level, BlockPos pos) {
        return level.isLoaded(pos) ? level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null) : null;
    }

    /** Whether a block holds items. */
    public static boolean container(Level level, BlockPos pos) {
        return open(level, pos) != null;
    }

    /** Whether a place is where a structure's store may stand: in its range, on its claim; a workshop's, in its working space or lining it. */
    public static boolean within(ServerLevel level, BlockPos controller, BlockPos pos) {
        if (Workshops.isWorkshop(level, controller)) return Workshops.about(level, controller).contains(RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ()));
        return Farms.range(controller).contains(pos.getX(), pos.getY(), pos.getZ()) && Farms.claim(level, controller).test(ChunkPos.asLong(pos));
    }

    /** A structure's out stores that still hold items and are loaded, in position order. */
    public static List<BlockPos> out(ServerLevel level, ConcordData data, BlockPos controller) {
        if (Workshops.isWorkshop(level, controller)) return WorkshopStores.of(level, data, controller).stream().filter(p -> container(level, p)).toList();
        Map<Long, String> marked = data.stores(SettlementService.dimensionId(level), controller);
        if (marked.isEmpty()) return List.of();
        List<BlockPos> out = new ArrayList<>();
        marked.forEach((pos, part) -> {
            BlockPos p = BlockPos.of(pos);
            if (OUT.equals(part) && container(level, p)) out.add(p);
        });
        out.sort(null);
        return out;
    }

    /** How many items a store holds. */
    public static int held(Level level, BlockPos store) {
        return held(level, store, x -> true);
    }

    /** How many items of those that pass a store holds. */
    public static int held(Level level, BlockPos store, Predicate<ItemStack> which) {
        IItemHandler h = open(level, store);
        int n = 0;
        if (h != null) for (int i = 0; i < h.getSlots(); i++) {
            ItemStack in = h.getStackInSlot(i);
            if (!in.isEmpty() && which.test(in)) n += in.getCount();
        }
        return n;
    }

    /** Whether every slot of a store has something in it (27 pickaxes fill a barrel long before they're a load). */
    public static boolean crowded(Level level, BlockPos store) {
        IItemHandler h = open(level, store);
        if (h == null) return false;
        for (int i = 0; i < h.getSlots(); i++) if (h.getStackInSlot(i).isEmpty()) return false;
        return true;
    }

    /** What a structure's stores hold together, by item id. */
    public static Map<String, Long> contents(ServerLevel level, ConcordData data, BlockPos controller) {
        Map<String, Long> out = new HashMap<>();
        for (BlockPos store : out(level, data, controller)) contents(level, store).forEach((item, n) -> out.merge(item, n, Long::sum));
        return out;
    }

    /** What one store holds, by item id. */
    public static Map<String, Long> contents(Level level, BlockPos store) {
        Map<String, Long> out = new HashMap<>();
        IItemHandler h = open(level, store);
        if (h != null) for (int i = 0; i < h.getSlots(); i++) {
            ItemStack in = h.getStackInSlot(i);
            if (!in.isEmpty()) out.merge(Planting.id(in.getItem()), (long) in.getCount(), Long::sum);
        }
        return out;
    }

    /** What in one of a structure's stores is carted on: all but what's kept there for its own use. */
    public static Predicate<ItemStack> going(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store) {
        boolean shop = Workshops.isWorkshop(level, controller);
        Freight freight = Freight.at(level, controller);
        Map<String, Boolean> asked = new HashMap<>();
        return in -> !asked.computeIfAbsent(Planting.id(in.getItem()), id -> shop ? WorkshopStores.keeps(level, data, controller, store, id) || !WorkshopStores.exports(level, data, controller, store, id)
                : freight.uses(level, data, controller, id));
    }

    /** The stores something of a structure's may be put in, the best first. */
    public static List<BlockPos> into(ServerLevel level, ConcordData data, BlockPos controller, String item) {
        return Workshops.isWorkshop(level, controller) ? WorkshopStores.into(level, data, controller, item) : out(level, data, controller);
    }

    /** What {@link #take} would take, left where it is. */
    public static List<ItemStack> peek(Level level, BlockPos store, int most, Predicate<ItemStack> which) {
        return take(level, store, most, which, true);
    }

    /** How many of a stack a store has room for. */
    public static int room(Level level, BlockPos store, ItemStack stack) {
        IItemHandler h = open(level, store);
        return h == null || stack.isEmpty() ? 0 : stack.getCount() - ItemHandlerHelper.insertItemStacked(h, stack.copy(), true).getCount();
    }

    /** Puts a stack in; what didn't fit. */
    public static ItemStack put(Level level, BlockPos store, ItemStack stack) {
        IItemHandler h = open(level, store);
        return h == null ? stack : ItemHandlerHelper.insertItemStacked(h, stack, false);
    }

    /** Takes up to so many items out, of those that pass. */
    public static List<ItemStack> take(Level level, BlockPos store, int most, Predicate<ItemStack> which) {
        return take(level, store, most, which, false);
    }

    private static List<ItemStack> take(Level level, BlockPos store, int most, Predicate<ItemStack> which, boolean only) {
        IItemHandler h = open(level, store);
        List<ItemStack> out = new ArrayList<>();
        if (h == null) return out;
        for (int i = 0; i < h.getSlots() && most > 0; i++) {
            ItemStack in = h.getStackInSlot(i);
            if (in.isEmpty() || !which.test(in)) continue;
            ItemStack got = h.extractItem(i, most, only);
            if (got.isEmpty()) continue;
            most -= got.getCount();
            out.add(got);
        }
        return out;
    }

    /** Where to stand to use a store: beside it, a step up or down, or on it; null if nowhere. */
    public static Access.Destination by(Level level, BlockPos store) {
        Set<Long> near = new HashSet<>();
        near.add(RoomScanner.pack(store.getX(), store.getY() + 1, store.getZ()));
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos c = store.relative(d);
            for (int dy = -1; dy <= 1; dy++) near.add(RoomScanner.pack(c.getX(), c.getY() + dy, c.getZ()));
        }
        return Access.destination(level, store, List.of(store), near);
    }
}
