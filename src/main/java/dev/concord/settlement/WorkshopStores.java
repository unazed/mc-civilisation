package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.room.RoomScanner;
import dev.concord.sim.process.Box;
import dev.concord.sim.process.Exports;
import dev.concord.sim.process.Flow;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * A workshop's own stores (settlement/Stores): every storage block in its working space or lining it,
 * unless the marking tool left it out (the owner's ask, 2026-12-22), and what the lines on the flow
 * page let into and out of each ({@link Box}).
 */
public final class WorkshopStores {
    /** A container's part in ConcordData.stores: left alone by the workers. */
    static final String LEFT_OUT = "not";
    /** Fewer slots than this isn't storage by itself (a marked one is, whatever it is). */
    private static final int SLOTS = 9;

    private WorkshopStores() {
    }

    private record Known(List<BlockPos> stores, long at) {
    }

    private static final Map<String, Known> KNOWN = new HashMap<>();

    static void clear() {
        KNOWN.clear();
    }

    /** A chest's one place for both halves of a double one (both open the same slots): its lower-numbered half. */
    static BlockPos whole(Level level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof ChestBlock) || st.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return pos;
        BlockPos other = pos.relative(ChestBlock.getConnectedDirection(st));
        return other.asLong() < pos.asLong() ? other : pos;
    }

    /** Whether a block is for keeping things in: it holds items, of any sort in every slot, and does nothing with them. */
    private static boolean storage(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null || be instanceof Hopper || be instanceof DispenserBlockEntity || be instanceof CrafterBlockEntity
                || be instanceof AbstractFurnaceBlockEntity || be instanceof BrewingStandBlockEntity) return false;
        IItemHandler h = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (h == null || h.getSlots() < SLOTS) return false;
        ItemStack any = new ItemStack(Items.COBBLESTONE);
        for (int i = 0; i < h.getSlots(); i++) if (!h.isItemValid(i, any)) return false;
        return true;
    }

    /** A workshop's stores, in position order, looked for at most every five seconds. */
    static List<BlockPos> of(ServerLevel level, ConcordData data, BlockPos controller) {
        String key = level.dimension().location() + "@" + controller.asLong();
        long now = level.getGameTime();
        Known k = KNOWN.get(key);
        if (k != null && now >= k.at() && now - k.at() < 100) return k.stores();
        Map<Long, String> marked = data.stores(SettlementService.dimensionId(level), controller);
        Set<Long> found = new TreeSet<>();
        for (long c : Workshops.about(level, controller)) {
            BlockPos p = new BlockPos(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            if (!level.isLoaded(p) || !level.getBlockState(p).hasBlockEntity()) continue;
            BlockPos at = whole(level, p);
            if (found.contains(at.asLong())) continue;
            if (counts(level, marked, at)) found.add(at.asLong());
        }
        List<BlockPos> out = found.stream().map(BlockPos::of).toList();
        KNOWN.put(key, new Known(out, now));
        return out;
    }

    /** Whether a container here (its whole's place) is one of the stores: marked so, or storage nobody left out; never a machine nor a stockpile's. */
    private static boolean counts(ServerLevel level, Map<Long, String> marked, BlockPos at) {
        String part = marked.get(at.asLong());
        if (LEFT_OUT.equals(part) || !(Stores.OUT.equals(part) ? Stores.container(level, at) : storage(level, at))) return false;
        return !Workshops.isMachine(level.getBlockState(at).getBlock()) && Barrels.stockpileOf(level, at) == null;
    }

    /** The marking tool on a container: a store is left alone from now on, anything else is one again. Whether it is one now. */
    static boolean toggle(ServerLevel level, ConcordData data, BlockPos controller, BlockPos clicked) {
        String dim = SettlementService.dimensionId(level);
        BlockPos at = whole(level, clicked);
        boolean was = counts(level, data.stores(dim, controller), at);
        data.setStore(dim, controller, at, was ? LEFT_OUT : storage(level, at) ? null : Stores.OUT);
        Workshops.changed();
        return !was;
    }

    // ---- what the lines let through ----

    static String id(BlockPos store) {
        return Box.PREFIX + store.asLong();
    }

    static Box box(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store) {
        List<Flow.Line> lines = data.boxLines(SettlementService.dimensionId(level), controller);
        return lines.isEmpty() ? new Box(id(store), List.of(), List.of()) : Box.of(id(store), lines, Workshops.plan(level, controller).flow());
    }

    /** Whether the name on a line is this item, or a group it's an allowed member of. */
    static Predicate<String> is(ServerLevel level, ConcordData data, BlockPos controller, String item) {
        return name -> name.equals(item) || Groups.isGroup(name) && Groups.allowed(level, data, controller, name).contains(item);
    }

    static boolean accepts(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store, String item) {
        return box(level, data, controller, store).accepts(is(level, data, controller, item));
    }

    /** Whether something in a store stays there for the machines: they've a use for it, and it isn't set to be exported. */
    static boolean keeps(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store, String item) {
        return wanted(level, data, controller, store, item) && !exports(level, data, controller, store, item);
    }

    /** Whether the machines have a use for something in a store. */
    static boolean wanted(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store, String item) {
        Box b = box(level, data, controller, store);
        Predicate<String> is = is(level, data, controller, item);
        // Linked here and taken by a machine here (blooms on their way to the anvil): as good as an import.
        boolean used = Workshops.FREIGHT.uses(level, data, controller, item) || b.asks(is) && Workshops.plan(level, controller).flow().groups().stream()
                .anyMatch(g -> g.recipe() != null && g.recipe().inputs().stream().anyMatch(in -> is.test(in.item())));
        return b.keeps(is, used);
    }

    /** The stores a line brings something to from a group. */
    static List<BlockPos> linkedFrom(ServerLevel level, ConcordData data, BlockPos controller, String group, String item) {
        if (data.boxLines(SettlementService.dimensionId(level), controller).isEmpty()) return List.of();
        return of(level, data, controller).stream().filter(p -> box(level, data, controller, p).from(group, item)).toList();
    }

    /** Whether a group sends what it makes away with nothing said: no store and no machine here is linked for it. */
    static boolean byItself(ServerLevel level, ConcordData data, BlockPos controller, String group, String item) {
        return Workshops.plan(level, controller).flow().edges().stream().noneMatch(e -> e.from().equals(group) && e.item().equals(item) && !e.to().startsWith("out:"))
                && linkedFrom(level, data, controller, group, item).isEmpty();
    }

    /** Whether a group sends what it makes away itself. */
    static boolean exports(ServerLevel level, ConcordData data, BlockPos controller, String group, String item) {
        return Exports.from(data.exportLines(SettlementService.dimensionId(level), controller), group, item, byItself(level, data, controller, group, item));
    }

    /** Whether something stays in a store with nothing said: it's linked there, or the machines have a use for it. */
    static boolean stays(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store, String item) {
        return box(level, data, controller, store).asks(is(level, data, controller, item)) || wanted(level, data, controller, store, item);
    }

    /** Whether something in a store is carted away: unless said otherwise, what isn't linked there and the machines have no use for. */
    static boolean exports(ServerLevel level, ConcordData data, BlockPos controller, BlockPos store, String item) {
        return Exports.from(data.exportLines(SettlementService.dimensionId(level), controller), id(store), item, !stays(level, data, controller, store, item));
    }

    /** How many of something a group makes may be carried out of its machines now: any number if it's exported, else what the stores linked for it have room for. */
    static int outlet(ServerLevel level, ConcordData data, BlockPos controller, String group, String item, int most) {
        if (exports(level, data, controller, group, item)) return most;
        int room = 0;
        for (BlockPos p : linkedFrom(level, data, controller, group, item)) {
            if (Stores.by(level, p) != null) room += Stores.room(level, p, new ItemStack(Planting.item(item), most));
        }
        return Math.min(most, room);
    }

    /** The stores something may be put in: those a line brings it to first, then those that keep it, then the rest. */
    static List<BlockPos> into(ServerLevel level, ConcordData data, BlockPos controller, String item) {
        Predicate<String> is = is(level, data, controller, item);
        List<BlockPos> linked = new ArrayList<>(), keeping = new ArrayList<>(), rest = new ArrayList<>();
        for (BlockPos p : of(level, data, controller)) {
            Box b = box(level, data, controller, p);
            if (!b.accepts(is)) continue;
            (b.asks(is) ? linked : keeps(level, data, controller, p, item) ? keeping : rest).add(p);
        }
        linked.addAll(keeping);
        linked.addAll(rest);
        return linked;
    }

    /** The stores a group's machines may be filled with something from: those a line takes it from first, then the open ones. */
    static List<BlockPos> outOf(ServerLevel level, ConcordData data, BlockPos controller, String item, String group) {
        Predicate<String> is = is(level, data, controller, item);
        List<BlockPos> linked = new ArrayList<>(), open = new ArrayList<>();
        for (BlockPos p : of(level, data, controller)) {
            Box b = box(level, data, controller, p);
            if (b.feeds(group, is)) linked.add(p);
            else if (b.gives(group, is)) open.add(p);
        }
        linked.addAll(open);
        return linked;
    }

    /** How many of an item a group's machines could have from the stores. */
    static long held(ServerLevel level, ConcordData data, BlockPos controller, String item, String group) {
        long n = 0;
        for (BlockPos p : outOf(level, data, controller, item, group)) n += Stores.held(level, p, x -> Planting.id(x.getItem()).equals(item));
        return n;
    }

    /** How many of an item the stores a line brings it to hold. */
    static long asked(ServerLevel level, ConcordData data, BlockPos controller, String item) {
        Predicate<String> is = is(level, data, controller, item);
        long n = 0;
        for (BlockPos p : of(level, data, controller)) if (box(level, data, controller, p).asks(is)) n += Stores.contents(level, p).getOrDefault(item, 0L);
        return n;
    }

    /** Whether some store may fill a group's machines with something (a flow's name for it). */
    static boolean feeds(ServerLevel level, ConcordData data, BlockPos controller, String name, String group) {
        return of(level, data, controller).stream().anyMatch(p -> box(level, data, controller, p).gives(group, name::equals));
    }

    /** What the lines bring into the stores from the stockpiles (the flow's names). */
    static List<String> imports(ServerLevel level, ConcordData data, BlockPos controller) {
        List<String> out = new ArrayList<>();
        if (data.boxLines(SettlementService.dimensionId(level), controller).isEmpty()) return out;
        for (BlockPos p : of(level, data, controller)) {
            for (Flow.Line l : box(level, data, controller, p).in()) if (l.from().startsWith("in:") && !out.contains(l.item())) out.add(l.item());
        }
        return out;
    }
}
