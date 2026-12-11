package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.settlement.Barrels;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A barrel stand: a barrel on a cradle with a tap, between the pipes and a store (a stockpile's
 * container, or any container) it's set against. Filling, it takes an empty barrel from the store,
 * fills it from the pipes (a sink of whatever liquid they carry) and puts the full one back; emptying,
 * it takes a full barrel (of what it last emptied, else the first it finds), lets it into the pipes
 * (a source, at the foot of what's in it) and puts the empty back. It runs by itself: no one's work.
 */
public class BarrelStandBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /**
     * At most (kg/s): filling through its bung from a pumped line, 4 (a barrel in about 40 s, if the
     * pipes push that hard); emptying through its tap, 2, driven by what's in the barrel standing over
     * it, so it slows as it empties (faster only with a pump drawing).
     */
    public static final double FILLS = 4, EMPTIES = 2;
    /** A barrel's footprint (m²): what it holds stands this much over its tap. */
    private static final double AREA = 0.28;
    /** How often it looks to its store when it's waiting on one (ticks). */
    private static final long WAIT = 100;

    private boolean barrel;
    /** What's in its barrel ("" for nothing yet), how much (kg), and what it last emptied. */
    private String fluid = "", last = "";
    private double kg;
    /** Its network's fluid, as last seen. */
    private String network = "";
    /** Why it's waiting, as a key ("" for not). */
    private String waiting = "";
    private long next;

    public BarrelStandBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BARREL_STAND_ENTITY.get(), pos, state);
    }

    public boolean filling() {
        return BarrelStandBlock.filling(getBlockState());
    }

    public boolean hasBarrel() {
        return barrel;
    }

    public String fluid() {
        return fluid;
    }

    public double kg() {
        return kg;
    }

    public String waiting() {
        return waiting;
    }

    /** Before a network's step: what it carries. */
    public void network(String fluid) {
        network = fluid;
    }

    /** What it'll take this tick at most (kg/s): filling, a barrel with room, of what the pipes carry. */
    public double takes(String netFluid) {
        if (!filling() || !barrel || !Barrels.LIQUIDS.contains(netFluid) || !(fluid.isEmpty() || fluid.equals(netFluid))) return 0;
        return Math.min(FILLS, Math.max(0, Barrels.kg(netFluid) - kg) / 0.05);
    }

    /** Emptying, a barrel of what the pipes carry with something in it. */
    public boolean gives(String netFluid) {
        return !filling() && barrel && fluid.equals(netFluid) && kg > 0.01;
    }

    /** Pascals over its tap: what's in its barrel standing over it. */
    public double head() {
        return kg * dev.concord.sim.flows.Fluid.G / AREA;
    }

    /** After a network's step: what went through its tap this tick (kg/s), in or out. */
    public void flowed(String netFluid, double kgPerSecond) {
        double d = Math.max(0, kgPerSecond) * 0.05;
        if (d <= 0) return;
        if (filling()) {
            if (fluid.isEmpty()) fluid = netFluid;
            kg = Math.min(Barrels.kg(fluid), kg + d);
        } else {
            kg = Math.max(0, kg - d);
        }
        setChanged();
    }

    /** A barrel put on by hand (full, part-filled or empty): false if it has one. */
    public boolean load(ItemStack stack) {
        if (barrel) return false;
        String item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String f = Barrels.fluidOf(item);
        if (f == null && !item.equals(Barrels.EMPTY)) return false;
        barrel = true;
        fluid = f == null ? "" : f;
        kg = f == null ? 0 : Barrels.kgIn(stack, f);
        if (f != null) last = f;
        next = 0;
        changed();
        return true;
    }

    /** What to give back if it's broken: its barrel with what's in it (part-filled, it says how much). */
    public ItemStack dropped() {
        if (!barrel) return ItemStack.EMPTY;
        if (fluid.isEmpty() || kg <= 0.01) return new ItemStack(Barrels.item(Barrels.EMPTY));
        return Barrels.stack(fluid, kg);
    }

    /** Once a second: a full barrel off (filling) or an empty one (emptying), and the next one on, from its store. */
    public void serverTick() {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() < next) return;
        next = sl.getGameTime() + 20;
        boolean fill = filling();
        // Set to filling with a barrel just emptied on it: an empty one again, to fill with whatever comes.
        if (barrel && fill && kg <= 0.01 && !fluid.isEmpty()) {
            fluid = "";
            changed();
        }
        Barrels.Store store = null;
        if (barrel) {
            boolean done = fill ? !fluid.isEmpty() && kg >= Barrels.kg(fluid) - 0.01 : kg <= 0.01;
            if (!done) {
                waiting = "";
                return;
            }
            store = store(sl);
            if (store == null) return;
            ItemStack left = store.put(new ItemStack(Barrels.item(fill ? Barrels.id(fluid) : Barrels.EMPTY)));
            if (!left.isEmpty()) {
                wait("full", sl);
                return;
            }
            barrel = false;
            fluid = "";
            kg = 0;
            changed();
        }
        if (store == null) store = store(sl);
        if (store == null) return;
        if (fill) {
            if (store.take(Barrels.EMPTY).isEmpty()) {
                wait("no_empty", sl);
                return;
            }
            barrel = true;
        } else {
            String got = null;
            double gotKg = 0;
            java.util.List<String> order = new java.util.ArrayList<>();
            // What it last emptied, then what its pipes carry; any at all only while they carry nothing yet
            // (a barrel of something else would sit on it shut).
            if (!last.isEmpty()) order.add(last);
            if (Barrels.LIQUIDS.contains(network)) {
                if (!order.contains(network)) order.add(network);
            } else if (last.isEmpty()) order.addAll(Barrels.LIQUIDS);
            for (String f : order) {
                ItemStack taken = store.take(Barrels.id(f));
                if (!taken.isEmpty()) {
                    got = f;
                    gotKg = Barrels.kgIn(taken, f); // a part-filled one from a plain chest holds what it says
                    break;
                }
            }
            if (got == null) {
                wait("no_full", sl);
                return;
            }
            barrel = true;
            fluid = got;
            last = got;
            kg = gotKg;
        }
        waiting = "";
        changed();
    }

    /** The stockpile its store lines (its controller, or null for a plain container), looked for every so often, and when. */
    private BlockPos pile, piledFor;
    private long piledAt = Long.MIN_VALUE / 2;
    private static final long PILE_FRESH = 20 * 60;

    private Barrels.Store store(ServerLevel sl) {
        BlockPos container = worldPosition.relative(getBlockState().getValue(BarrelStandBlock.FACING));
        long now = sl.getGameTime();
        if (now - piledAt > PILE_FRESH || now < piledAt || !container.equals(piledFor)) { // turned: its store's another
            pile = Barrels.stockpileOf(sl, container);
            piledAt = now;
            piledFor = container;
        }
        Barrels.Store s = Barrels.store(sl, container, pile);
        if (s == null) wait("no_store", sl);
        return s;
    }

    private void wait(String why, ServerLevel sl) {
        waiting = why;
        next = sl.getGameTime() + WAIT;
        setChanged();
    }

    /** Its barrel came or went, or changed what it holds: the pipes see it afresh (emptying, it's a source of what's in it). */
    private void changed() {
        setChanged();
        if (level != null && !level.isClientSide) {
            dev.concord.liquid.Liquids.changed(level, worldPosition);
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    // ---- in the pipes ----

    @Override
    public PipeFlood.At at() {
        int sides = Cells.ALL & ~(1 << getBlockState().getValue(BarrelStandBlock.FACING).ordinal());
        return PipeFlood.At.feed(!filling() && barrel ? fluid : "", sides);
    }

    @Override
    public Feed feed() {
        return new Feed(!filling(), filling() ? FILLS : EMPTIES, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("barrel", barrel);
        tag.putString("fluid", fluid);
        tag.putString("last", last);
        tag.putDouble("kg", kg);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        barrel = tag.getBoolean("barrel");
        fluid = tag.getString("fluid");
        last = tag.getString("last");
        kg = tag.getDouble("kg");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    /** Emptying: its barrel's liquid at the foot of what's in it, no more than there is. */
    @Override
    public Offer offers(String netFluid) {
        network(netFluid);
        if (!gives(netFluid)) return null;
        double most = Math.min(EMPTIES * dev.concord.liquid.FluidPort.TICK, kg());
        return Offer.at(dev.concord.sim.flows.Parcel.of(netFluid, most, dev.concord.sim.flows.Fluid.AMBIENT), head());
    }

    /** Filling: what the pipes carry, while its barrel has room. */
    @Override
    public Take takes(String netFluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        network(netFluid);
        return Take.of(takes(netFluid));
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel out) {
        flowed(out.fluid(), out.kg() / dev.concord.liquid.FluidPort.TICK);
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel in) {
        flowed(in.fluid(), in.kg() / dev.concord.liquid.FluidPort.TICK);
    }
}
