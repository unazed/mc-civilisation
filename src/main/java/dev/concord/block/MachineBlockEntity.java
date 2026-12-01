package dev.concord.block;

import dev.concord.data.ConcordData;
import dev.concord.settlement.Bakehouses;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A Quern or an Oven: a block that holds what it's working on, a slot a kind of thing. On its own
 * it's whoever uses it's machine, like a furnace. Inside a Bakehouse's working space (or lining
 * it) it's one of that bakehouse's stations: its bakers fill and empty it, and its screen is for
 * looking only. It isn't a Container itself, so hoppers leave it alone.
 */
public abstract class MachineBlockEntity extends BlockEntity {
    /** The most a slot holds. */
    public static final int HOLDS = 64;
    private static final long LOOK_EVERY = 40;

    protected final NonNullList<ItemStack> items;
    private BlockPos bakehouse;
    /** When it last looked; -1: not yet. */
    private long looked = -1;
    /** Whether it was a bakehouse's station when last looked up (saved, so a reload isn't taken for a change). */
    private boolean station;

    private final Container slots = new Container() {
        @Override
        public int getContainerSize() {
            return items.size();
        }

        @Override
        public boolean isEmpty() {
            for (ItemStack s : items) if (!s.isEmpty()) return false;
            return true;
        }

        @Override
        public ItemStack getItem(int slot) {
            return items.get(slot);
        }

        @Override
        public ItemStack removeItem(int slot, int amount) {
            ItemStack out = ContainerHelper.removeItem(items, slot, amount);
            if (!out.isEmpty()) setChanged();
            return out;
        }

        @Override
        public ItemStack removeItemNoUpdate(int slot) {
            return ContainerHelper.takeItem(items, slot);
        }

        @Override
        public void setItem(int slot, ItemStack stack) {
            items.set(slot, stack);
            setChanged();
        }

        @Override
        public void setChanged() {
            MachineBlockEntity.this.setChanged();
        }

        @Override
        public boolean stillValid(Player player) {
            return Container.stillValidBlockEntity(MachineBlockEntity.this, player);
        }

        @Override
        public void clearContent() {
            items.clear();
            setChanged();
        }
    };

    protected MachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state, int size) {
        super(type, pos, state);
        items = NonNullList.withSize(size, ItemStack.EMPTY);
    }

    /** The slots as a menu sees them. */
    public Container slots() {
        return slots;
    }

    /** What its screen's bars show. */
    public abstract ContainerData data();

    /** Everything in it, for dropping when it's broken. */
    public NonNullList<ItemStack> contents() {
        return items;
    }

    /** The bakehouse this is a station of, or null: its user's own machine. Looked up every two seconds. */
    public BlockPos bakehouse() {
        if (!(level instanceof ServerLevel sl)) return null;
        long now = sl.getGameTime();
        if (looked < 0 || now < looked || now - looked >= LOOK_EVERY) {
            looked = now;
            bakehouse = Bakehouses.stationOf(sl, ConcordData.get(sl.getServer()), worldPosition).orElse(null);
            if (station != (bakehouse != null)) {
                station = bakehouse != null;
                moved();
                setChanged();
            }
        }
        return bakehouse;
    }

    public boolean attached() {
        return bakehouse() != null;
    }

    /** It became a bakehouse's station, or stopped being one. */
    protected void moved() {
    }

    public int count(int slot) {
        return items.get(slot).getCount();
    }

    /** What's in a slot: to look at, not to change. */
    public ItemStack stack(int slot) {
        return items.get(slot);
    }

    /** Room a slot has for an item: none if it holds something else. */
    public int room(int slot, ItemStack stack) {
        ItemStack in = items.get(slot);
        if (stack.isEmpty() || !in.isEmpty() && !ItemStack.isSameItemSameComponents(in, stack)) return 0;
        return Math.max(0, Math.min(HOLDS, stack.getMaxStackSize()) - in.getCount());
    }

    /** Puts as much of a stack into a slot as fits (the stack is left as it was); how many went in. */
    public int put(int slot, ItemStack stack) {
        int n = Math.min(stack.getCount(), room(slot, stack));
        if (n <= 0) return 0;
        ItemStack in = items.get(slot);
        if (in.isEmpty()) items.set(slot, stack.copyWithCount(n));
        else in.grow(n);
        setChanged();
        return n;
    }

    /** Takes up to n out of a slot. */
    public ItemStack take(int slot, int n) {
        if (n <= 0) return ItemStack.EMPTY;
        ItemStack out = ContainerHelper.removeItem(items, slot, n);
        if (!out.isEmpty()) setChanged();
        return out;
    }

    /** Sets how many of an item a slot holds (the machine's own work). */
    protected void hold(int slot, Item item, int n) {
        ItemStack in = items.get(slot);
        if (n <= 0) items.set(slot, ItemStack.EMPTY);
        else if (in.is(item)) in.setCount(n);
        else items.set(slot, new ItemStack(item, n));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ContainerHelper.saveAllItems(tag, items, registries);
        tag.putBoolean("station", station);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(ContainerHelper.TAG_ITEMS)) {
            items.clear();
            ContainerHelper.loadAllItems(tag, items, registries);
        }
        if (tag.contains("station")) station = tag.getBoolean("station");
    }
}
