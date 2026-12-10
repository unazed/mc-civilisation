package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.network.StockpileViewPayload;
import dev.concord.room.Amounts;
import dev.concord.room.Box;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A stockpile's storage: every container lining its working boundary, each holding one item
 * type. A container's type (its filter) sticks until it's removed on purpose, even when empty.
 * A container whose contents don't match its filter, or that holds several types with no
 * filter, is "mixed" and left out until it's sorted out.
 */
public final class Stockpile {

    /** One container in the stockpile. filter is empty for a free container. */
    public static final class Slot {
        final BlockPos pos;
        final IItemHandler handler;
        ItemStack filter;
        long count;
        boolean mixed;

        Slot(BlockPos pos, IItemHandler handler) {
            this.pos = pos;
            this.handler = handler;
        }

        boolean free() {
            return filter.isEmpty() && !mixed;
        }

        boolean holds(ItemStack item) {
            return !mixed && !filter.isEmpty() && ItemStack.isSameItemSameComponents(filter, item);
        }

        long capacity(ItemStack item) {
            long c = 0;
            for (int i = 0; i < handler.getSlots(); i++) {
                c += Amounts.slotCapacity(handler.getSlotLimit(i), item.getMaxStackSize());
            }
            return c;
        }
    }

    private final ServerLevel level;
    private final String dim;
    private final List<Slot> slots;

    private Stockpile(ServerLevel level, List<Slot> slots) {
        this.level = level;
        this.dim = SettlementService.dimensionId(level);
        this.slots = slots;
    }

    // ---- a settlement's stockpiles: the one lookup ----

    /**
     * A settlement's working stockpiles' controllers, in position order: placed on its claim
     * ({@link Structures#of}) and usable ({@link #problem} empty). Every taker of "this
     * settlement's stockpiles" starts here; a structure's own links narrow it (Logistics).
     */
    public static List<BlockPos> places(ServerLevel level, ConcordData data, dev.concord.data.Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos c : Structures.of(level, data, s, dev.concord.structure.StructureKinds.STOCKPILE)) {
            if (problem(level, c).isEmpty()) out.add(c);
        }
        return out;
    }

    /** The same stockpiles opened, in the same order (each room scanned once). */
    public static List<Stockpile> of(ServerLevel level, ConcordData data, dev.concord.data.Settlement s) {
        List<Stockpile> out = new ArrayList<>();
        for (BlockPos c : Structures.of(level, data, s, dev.concord.structure.StructureKinds.STOCKPILE)) open(level, c).ifPresent(out::add);
        return out;
    }

    /** Whether c is one of the settlement's working stockpiles (one of {@link #places}). */
    public static boolean working(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos c) {
        return Structures.isOf(level, data, s, c, dev.concord.structure.StructureKinds.STOCKPILE) && problem(level, c).isEmpty();
    }

    /**
     * Scans a stockpile controller's containers. Empty if its room isn't enclosed or it has no
     * working boundary; the reason is left to the caller (see {@link #problem}).
     */
    public static Optional<Stockpile> open(ServerLevel level, BlockPos controller) {
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        return problem(level, controller, room).isPresent() ? Optional.empty() : Optional.of(scan(level, controller, room));
    }

    /** Why a stockpile can't be used right now, as a translation key, or empty if it can. */
    public static Optional<String> problem(ServerLevel level, BlockPos controller) {
        return problem(level, controller, RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get()));
    }

    /** As above, with its room already scanned: the scan is the dear part, so it's done once and handed on. */
    private static Optional<String> problem(ServerLevel level, BlockPos controller, RoomScanner.Result room) {
        if (!room.ok()) {
            return Optional.of("concord.stockpile.broken");
        }
        if (Accessories.isHallRoom(level, ConcordData.get(level.getServer()), room)) return Optional.of("concord.structure.in_hall");
        if (ConcordData.get(level.getServer()).marks(SettlementService.dimensionId(level), controller).isEmpty()) {
            return Optional.of("concord.stockpile.no_space");
        }
        return Optional.empty();
    }

    /** The stockpile's working space and the blocks lining it (where its containers and accessories go); empty if it can't be used. */
    public static Set<Long> reach(ServerLevel level, BlockPos controller) {
        RoomScanner.Result room = RoomCheck.around(level, controller, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (problem(level, controller, room).isPresent()) return Set.of();
        ConcordData data = ConcordData.get(level.getServer());
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller));
        Set<Long> out = new java.util.HashSet<>(working);
        out.addAll(RoomBoxes.lining(working));
        return out;
    }

    private static Stockpile scan(ServerLevel level, BlockPos controller, RoomScanner.Result room) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        List<Box> boxes = data.marks(dim, controller);
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), boxes);

        // Containers inside the working space (furniture is part of it) or lining its edge.
        Set<Long> candidates = new java.util.HashSet<>(working);
        candidates.addAll(RoomBoxes.lining(working));
        List<Slot> slots = new ArrayList<>();
        for (long p : candidates) {
            BlockPos pos = new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
            IItemHandler handler = handlerAt(level, pos);
            if (handler == null || handler.getSlots() == 0) {
                if (!data.filter(dim, pos).isEmpty()) {
                    data.setFilter(dim, pos, ItemStack.EMPTY); // the container was removed
                }
                continue;
            }
            slots.add(new Slot(pos, handler));
        }
        // A fixed order (by position) so taking items always drains containers the same way.
        slots.sort(Comparator.comparingInt((Slot s) -> s.pos.getY()).thenComparingInt(s -> s.pos.getZ())
                .thenComparingInt(s -> s.pos.getX()));

        Stockpile sp = new Stockpile(level, slots);
        for (Slot s : slots) {
            sp.refresh(s);
        }
        return sp;
    }

    /**
     * A chest half is read on its own (27 slots), since the capability would give the whole
     * double chest for each half and count it twice.
     */
    private static IItemHandler handlerAt(ServerLevel level, BlockPos pos) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            return null;
        }
        if (be instanceof ChestBlockEntity chest) {
            return new InvWrapper(chest);
        }
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
    }

    /** Re-reads a container: its count, whether it's mixed, and claims a type for it if it has one. */
    private void refresh(Slot s) {
        ConcordData data = ConcordData.get(level.getServer());
        s.filter = data.filter(dim, s.pos);
        s.count = 0;
        s.mixed = false;
        ItemStack seen = ItemStack.EMPTY;
        for (int i = 0; i < s.handler.getSlots(); i++) {
            ItemStack st = s.handler.getStackInSlot(i);
            if (st.isEmpty()) continue;
            if (seen.isEmpty()) {
                seen = st;
            } else if (!ItemStack.isSameItemSameComponents(seen, st)) {
                s.mixed = true;
            }
            s.count += st.getCount();
        }
        if (!seen.isEmpty() && !s.filter.isEmpty() && !ItemStack.isSameItemSameComponents(seen, s.filter)) {
            s.mixed = true;
        }
        if (!s.mixed && s.filter.isEmpty() && !seen.isEmpty()) {
            // Someone put items straight into a free container: it now holds that type.
            s.filter = seen.copyWithCount(1);
            data.setFilter(dim, s.pos, s.filter);
        }
    }

    // ---- view ----

    public StockpileViewPayload view() {
        List<StockpileViewPayload.Entry> entries = new ArrayList<>();
        List<StockpileViewPayload.Mixed> mixed = new ArrayList<>();
        List<BlockPos> free = new ArrayList<>();
        for (Slot s : slots) {
            if (s.mixed) {
                mixed.add(new StockpileViewPayload.Mixed(s.pos, contents(s)));
                continue;
            }
            if (s.filter.isEmpty()) {
                free.add(s.pos);
                continue;
            }
            int found = -1;
            for (int i = 0; i < entries.size(); i++) {
                if (ItemStack.isSameItemSameComponents(entries.get(i).item(), s.filter)) {
                    found = i;
                    break;
                }
            }
            long cap = s.capacity(s.filter);
            if (found < 0) {
                entries.add(new StockpileViewPayload.Entry(s.filter.copyWithCount(1), s.count, cap, List.of(s.pos)));
            } else {
                StockpileViewPayload.Entry e = entries.get(found);
                List<BlockPos> where = new ArrayList<>(e.containers());
                where.add(s.pos);
                entries.set(found, new StockpileViewPayload.Entry(e.item(), e.count() + s.count, e.capacity() + cap, where));
            }
        }
        entries.sort(Comparator.comparing(e -> e.item().getHoverName().getString()));
        return new StockpileViewPayload(entries, mixed, free, new dev.concord.network.FarmViewPayload.Place("", ""));
    }

    /** Each item type in a container, with its total count. */
    private static List<StockpileViewPayload.Content> contents(Slot s) {
        List<ItemStack> types = new ArrayList<>();
        List<Long> counts = new ArrayList<>();
        for (int i = 0; i < s.handler.getSlots(); i++) {
            ItemStack st = s.handler.getStackInSlot(i);
            if (st.isEmpty()) continue;
            int found = -1;
            for (int j = 0; j < types.size(); j++) {
                if (ItemStack.isSameItemSameComponents(types.get(j), st)) {
                    found = j;
                    break;
                }
            }
            if (found < 0) {
                types.add(st.copyWithCount(1));
                counts.add((long) st.getCount());
            } else {
                counts.set(found, counts.get(found) + st.getCount());
            }
        }
        List<StockpileViewPayload.Content> out = new ArrayList<>();
        for (int j = 0; j < types.size(); j++) {
            out.add(new StockpileViewPayload.Content(types.get(j), counts.get(j)));
        }
        return out;
    }

    /** Room left for an item in the containers already holding it. */
    public long spare(ItemStack item) {
        long n = 0;
        for (Slot s : slots) {
            if (s.holds(item)) n += Math.max(0, s.capacity(item) - s.count);
        }
        return n;
    }

    /** Containers with no item assigned. */
    public List<Slot> freeSlots() {
        List<Slot> out = new ArrayList<>();
        for (Slot s : slots) {
            if (s.free()) out.add(s);
        }
        return out;
    }

    // ---- changes ----

    /** Stores as much of the stack as fits, in containers already holding it first, then free ones. Returns what's left. */
    /** Whether a container is one of its own. */
    public boolean contains(BlockPos container) {
        for (Slot s : slots) if (s.pos.equals(container)) return true;
        return false;
    }

    public ItemStack insert(ItemStack stack) {
        ItemStack left = stack.copy();
        for (Slot s : slots) {
            if (left.isEmpty()) break;
            if (s.holds(left)) left = fill(s, left);
        }
        for (Slot s : slots) {
            if (left.isEmpty()) break;
            if (s.free()) {
                assign(s, left);
                left = fill(s, left);
            }
        }
        return left;
    }

    /** Assigns the first free container to an item, without storing anything. False if none is free. */
    public boolean assignFree(ItemStack item) {
        for (Slot s : slots) {
            if (s.free()) {
                assign(s, item);
                return true;
            }
        }
        return false;
    }

    /** Takes up to amount of an item, draining containers in their fixed order. */
    public ItemStack extract(ItemStack item, int amount) {
        ItemStack out = ItemStack.EMPTY;
        for (Slot s : slots) {
            if (amount <= 0) break;
            if (!s.holds(item)) continue;
            for (int i = s.handler.getSlots() - 1; i >= 0 && amount > 0; i--) {
                ItemStack got = s.handler.extractItem(i, amount, false);
                if (got.isEmpty()) continue;
                if (out.isEmpty()) {
                    out = got;
                } else {
                    out.grow(got.getCount());
                }
                amount -= got.getCount();
            }
            refresh(s);
        }
        return out;
    }

    /** Frees every container assigned to an item, but only once none of it is left. */
    public boolean unassign(ItemStack item) {
        long total = 0;
        for (Slot s : slots) {
            if (s.holds(item)) total += s.count;
        }
        if (total > 0) {
            return false;
        }
        ConcordData data = ConcordData.get(level.getServer());
        for (Slot s : slots) {
            if (s.holds(item)) {
                data.setFilter(dim, s.pos, ItemStack.EMPTY);
                refresh(s);
            }
        }
        return true;
    }

    private void assign(Slot s, ItemStack item) {
        ConcordData.get(level.getServer()).setFilter(dim, s.pos, item);
        s.filter = item.copyWithCount(1);
    }

    private BlockPos lastFilled;

    /** The container the last insert put something into. */
    public BlockPos lastFilled() {
        return lastFilled;
    }

    private ItemStack fill(Slot s, ItemStack stack) {
        ItemStack left = stack;
        if (!stack.isEmpty()) lastFilled = s.pos;
        for (int i = 0; i < s.handler.getSlots() && !left.isEmpty(); i++) {
            left = s.handler.insertItem(i, left, false);
        }
        refresh(s);
        return left;
    }
}
