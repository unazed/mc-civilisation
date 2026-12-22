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
 * A stockpile's storage: every container lining its working boundary. A container takes anything
 * by default, mixed, in all its slots; one *kept* for an item (the owner's choice, on the
 * stockpile's Containers tab) takes only that from then on. What a kept container held before
 * stays, is still stock, and goes as it's used. Storing fills the containers kept for an item
 * first, then the free ones.
 */
public final class Stockpile {

    /** One container in the stockpile. filter is the item it's kept for; empty: it takes anything. */
    public static final class Slot {
        final BlockPos pos;
        final IItemHandler handler;
        ItemStack filter = ItemStack.EMPTY;

        Slot(BlockPos pos, IItemHandler handler) {
            this.pos = pos;
            this.handler = handler;
        }

        boolean free() {
            return filter.isEmpty();
        }

        /** Kept for this item. */
        boolean kept(ItemStack item) {
            return !filter.isEmpty() && ItemStack.isSameItemSameComponents(filter, item);
        }

        /** How many of an item it holds. */
        long count(ItemStack item) {
            long n = 0;
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack st = handler.getStackInSlot(i);
                if (!st.isEmpty() && ItemStack.isSameItemSameComponents(st, item)) n += st.getCount();
            }
            return n;
        }

        /** How many more of an item its slots would take: the empty ones, and those holding it already. */
        long room(ItemStack item) {
            long n = 0;
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack st = handler.getStackInSlot(i);
                long cap = Amounts.slotCapacity(handler.getSlotLimit(i), item.getMaxStackSize());
                if (st.isEmpty()) n += cap;
                else if (ItemStack.isSameItemSameComponents(st, item)) n += Math.max(0, cap - st.getCount());
            }
            return n;
        }

        /** Slots with something in them. */
        int used() {
            int n = 0;
            for (int i = 0; i < handler.getSlots(); i++) if (!handler.getStackInSlot(i).isEmpty()) n++;
            return n;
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

    /** Re-reads what a container is kept for. */
    private void refresh(Slot s) {
        s.filter = ConcordData.get(level.getServer()).filter(dim, s.pos);
    }

    // ---- view ----

    public StockpileViewPayload view() {
        List<ItemStack> types = new ArrayList<>();
        List<long[]> counts = new ArrayList<>();
        List<List<BlockPos>> where = new ArrayList<>();
        List<StockpileViewPayload.Container> containers = new ArrayList<>();
        for (Slot s : slots) {
            List<StockpileViewPayload.Content> in = contents(s);
            // What a container's kept for is listed even with none of it there.
            if (!s.filter.isEmpty() && in.stream().noneMatch(c -> ItemStack.isSameItemSameComponents(c.item(), s.filter))) {
                add(types, counts, where, s.filter, 0, s.pos);
            }
            for (StockpileViewPayload.Content c : in) add(types, counts, where, c.item(), c.count(), s.pos);
            containers.add(new StockpileViewPayload.Container(s.pos, new ItemStack(level.getBlockState(s.pos).getBlock()),
                    s.used(), s.handler.getSlots(), s.filter.copyWithCount(1), in));
        }
        List<StockpileViewPayload.Entry> entries = new ArrayList<>();
        for (int i = 0; i < types.size(); i++) {
            entries.add(new StockpileViewPayload.Entry(types.get(i), counts.get(i)[0], counts.get(i)[0] + spare(types.get(i)), where.get(i)));
        }
        entries.sort(Comparator.comparing(e -> e.item().getHoverName().getString()));
        return new StockpileViewPayload(entries, containers, new dev.concord.network.FarmViewPayload.Place("", ""));
    }

    private static void add(List<ItemStack> types, List<long[]> counts, List<List<BlockPos>> where, ItemStack item, long n, BlockPos at) {
        int found = -1;
        for (int i = 0; i < types.size() && found < 0; i++) if (ItemStack.isSameItemSameComponents(types.get(i), item)) found = i;
        if (found < 0) {
            types.add(item.copyWithCount(1));
            counts.add(new long[]{n});
            where.add(new ArrayList<>(List.of(at)));
        } else {
            counts.get(found)[0] += n;
            if (!where.get(found).contains(at)) where.get(found).add(at);
        }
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

    /** Room there is for an item: in the containers kept for it, and in the free ones. */
    public long spare(ItemStack item) {
        long n = 0;
        for (Slot s : slots) {
            if (s.free() || s.kept(item)) n += s.room(item);
        }
        return n;
    }

    /** Room for an item in the containers kept for it alone. */
    public long keptRoom(ItemStack item) {
        long n = 0;
        for (Slot s : slots) if (s.kept(item)) n += s.room(item);
        return n;
    }

    /** Free containers with nothing in them. */
    public List<Slot> emptySlots() {
        List<Slot> out = new ArrayList<>();
        for (Slot s : slots) {
            if (s.free() && s.used() == 0) out.add(s);
        }
        return out;
    }

    /**
     * Its containers as a stand-in to try a load against ({@link Haul#fits}): what each is kept
     * for and what's in each slot, changed by {@link Trial#put} without touching the world.
     */
    List<Trial> trials() {
        List<Trial> out = new ArrayList<>();
        for (Slot s : slots) out.add(new Trial(s));
        return out;
    }

    static final class Trial {
        private final Slot of;
        private final ItemStack[] kinds;
        private final int[] counts;

        Trial(Slot s) {
            of = s;
            kinds = new ItemStack[s.handler.getSlots()];
            counts = new int[kinds.length];
            for (int i = 0; i < kinds.length; i++) {
                kinds[i] = s.handler.getStackInSlot(i); // looked at, never changed
                counts[i] = kinds[i].getCount();
            }
        }

        boolean free() {
            return of.free();
        }

        boolean kept(ItemStack item) {
            return of.kept(item);
        }

        /** Puts up to n of an item in; how many are left over. */
        int put(ItemStack item, int n) {
            for (int i = 0; i < kinds.length && n > 0; i++) {
                if (counts[i] > 0 && !ItemStack.isSameItemSameComponents(kinds[i], item)) continue;
                int cap = (int) Math.min(Integer.MAX_VALUE, Amounts.slotCapacity(of.handler.getSlotLimit(i), item.getMaxStackSize()));
                int in = Math.min(n, Math.max(0, cap - counts[i]));
                if (in <= 0) continue;
                kinds[i] = item;
                counts[i] += in;
                n -= in;
            }
            return n;
        }
    }

    // ---- changes ----

    /** Whether a container is one of its own. */
    public boolean contains(BlockPos container) {
        for (Slot s : slots) if (s.pos.equals(container)) return true;
        return false;
    }

    /** Stores as much of the stack as fits, in containers kept for it first, then free ones. Returns what's left. */
    public ItemStack insert(ItemStack stack) {
        ItemStack left = stack.copy();
        for (Slot s : slots) {
            if (left.isEmpty()) break;
            if (s.kept(left)) left = fill(s, left);
        }
        for (Slot s : slots) {
            if (left.isEmpty()) break;
            if (s.free()) left = fill(s, left);
        }
        return left;
    }

    /** Keeps one of its containers for an item (it takes only that from now on), or for nothing (empty: it takes anything). */
    public boolean keep(BlockPos container, ItemStack item) {
        for (Slot s : slots) {
            if (!s.pos.equals(container)) continue;
            ConcordData.get(level.getServer()).setFilter(dim, s.pos, item);
            refresh(s);
            return true;
        }
        return false;
    }

    /** Takes one of an item whatever it carries (a tool, worn or new) that passes: out of the free containers first. */
    public ItemStack extractOne(net.minecraft.world.item.Item item, java.util.function.Predicate<ItemStack> passes) {
        for (int pass = 0; pass < 2; pass++) {
            for (Slot s : slots) {
                if (s.free() != (pass == 0)) continue;
                for (int i = s.handler.getSlots() - 1; i >= 0; i--) {
                    ItemStack in = s.handler.getStackInSlot(i);
                    if (!in.is(item) || !passes.test(in)) continue;
                    ItemStack got = s.handler.extractItem(i, 1, false);
                    if (!got.isEmpty()) return got;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    /** Takes up to amount of an item: out of the free containers first (their room is everyone's), then those kept for it or anything else. */
    public ItemStack extract(ItemStack item, int amount) {
        ItemStack out = ItemStack.EMPTY;
        for (int pass = 0; pass < 2; pass++) {
            for (Slot s : slots) {
                if (amount <= 0) break;
                if (s.free() != (pass == 0)) continue;
                for (int i = s.handler.getSlots() - 1; i >= 0 && amount > 0; i--) {
                    ItemStack in = s.handler.getStackInSlot(i);
                    if (in.isEmpty() || !ItemStack.isSameItemSameComponents(in, item)) continue;
                    ItemStack got = s.handler.extractItem(i, amount, false);
                    if (got.isEmpty()) continue;
                    if (out.isEmpty()) {
                        out = got;
                    } else {
                        out.grow(got.getCount());
                    }
                    amount -= got.getCount();
                }
            }
        }
        return out;
    }

    private BlockPos lastFilled;

    /** The container the last insert put something into. */
    public BlockPos lastFilled() {
        return lastFilled;
    }

    private ItemStack fill(Slot s, ItemStack stack) {
        ItemStack left = stack;
        for (int i = 0; i < s.handler.getSlots() && !left.isEmpty(); i++) {
            left = s.handler.insertItem(i, left, false);
        }
        if (left.getCount() < stack.getCount()) lastFilled = s.pos;
        return left;
    }
}
