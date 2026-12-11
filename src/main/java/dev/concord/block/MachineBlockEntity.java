package dev.concord.block;

import dev.concord.data.ConcordData;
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
 * it's whoever uses it's machine, like a furnace. Inside a Workshop's working space (or lining
 * it) it's one of that workshop's machines: its workers fill and empty it, as its flow says. It
 * isn't a Container itself, so hoppers leave it alone.
 */
public abstract class MachineBlockEntity extends BlockEntity implements dev.concord.liquid.FluidPort {
    /** The most a slot holds. */
    public static final int HOLDS = 64;
    private static final long LOOK_EVERY = 40;

    protected final NonNullList<ItemStack> items;
    private BlockPos workshop;
    /** When it last looked; -1: not yet. */
    private long looked = -1;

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

    /** Who last tended it on its own (a player with its screen open), and when. */
    private String tender = "";
    private long tendedAt = Long.MIN_VALUE / 2;

    /**
     * A player stands at it with its screen open (MachineMenu, each tick): outside a workshop that's
     * what works a hand machine, as a worker stood at it does inside one. Nothing works by itself.
     */
    public void tend(String who) {
        tender = who;
        if (level != null) tendedAt = level.getGameTime();
    }

    /** Somebody's at it right now. */
    protected boolean tended() {
        return level != null && level.getGameTime() - tendedAt <= 2;
    }

    protected String tender() {
        return tender;
    }

    /** Water carried to its fluid slot by hand: what it wants, whether it has to be, and pouring it in. */
    public double thirst() {
        return fluidSlot() == null ? 0 : fluidSlot().thirst(this);
    }

    public boolean carried() {
        return fluidSlot() != null && !fluidSlot().plumbed(this);
    }

    public double pour(dev.concord.sim.flows.Parcel water) {
        FluidSlot slot = fluidSlot();
        if (slot == null) return 0;
        double in = slot.add(water);
        if (in > 0) setChanged();
        return in;
    }

    /** Its fluid slot, or null: a liquid its recipes take, filled from tanks or by a pipe run to it. */
    public FluidSlot fluidSlot() {
        return null;
    }

    /** One with a fluid slot anchors a liquid network, as any feed does. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide && fluidSlot() != null) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide && fluidSlot() != null) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }

    /** What its screen's bars show. */
    public abstract ContainerData data();

    /** Everything in it, for dropping when it's broken. */
    public NonNullList<ItemStack> contents() {
        return items;
    }

    /** The workshop this is one of the machines of, or null: its user's own machine. Looked up every two seconds. */
    public BlockPos workshop() {
        if (!(level instanceof ServerLevel sl)) return null;
        long now = sl.getGameTime();
        if (looked < 0 || now < looked || now - looked >= LOOK_EVERY) {
            looked = now;
            workshop = dev.concord.settlement.Workshops.stationOf(sl, worldPosition);
        }
        return workshop;
    }

    /** Whether a workshop's machines open look-only (as a bakehouse's stations did). Off: they stay open to players. */
    public static final boolean LOCKED_IN_WORKSHOP = false;

    /** Its screen is to look at only. */
    public boolean attached() {
        return LOCKED_IN_WORKSHOP && workshop() != null;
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
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(ContainerHelper.TAG_ITEMS)) {
            items.clear();
            ContainerHelper.loadAllItems(tag, items, registries);
        }
    }

    /** A pipe run to it fills its fluid slot: what the pipes carry while the slot has room, if that's its fluid (water: fresh only). */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        FluidSlot slot = fluidSlot();
        if (slot == null || !slot.fluid().equals(fluid)) return Take.SHUT;
        if (!dev.concord.liquid.LiquidStores.clean(line.get(), dev.concord.sim.Thirst.FRESH)) return Take.SHUT;
        dev.concord.sim.flows.Fluid f = dev.concord.liquid.Fluids.get(fluid);
        double density = f == null ? 1000 : f.density();
        return Take.of(Math.min(FluidSlot.PIPED, Math.max(0, slot.holds() - slot.held()) * density / 1000 / dev.concord.liquid.FluidPort.TICK));
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel came) {
        FluidSlot slot = fluidSlot();
        if (slot == null || came.empty() || !slot.fluid().equals(came.fluid())) return;
        slot.add(came);
        setChanged();
    }
}
