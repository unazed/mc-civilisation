package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.settlement.Planting;
import dev.concord.sim.process.Recipe;
import dev.concord.sim.process.Yields;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A washing table's stock and work: a crushed ore and water in, its concentrate and a by-product
 * out, by its recipes (one for a worker's hours, one for a shaft's joules, by the ore in its input
 * slot). A batch gives part items (sim/process/Yields), kept until they make a whole one. The water
 * runs off with the waste: it keeps a few litres, filled from tanks (FluidSlot), and without a
 * batch's it can't start one. A shaft shakes it; without one it's raked by hand, by a worker in a
 * workshop or on its own by a player stood at its open screen.
 */
public class WashingTableBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine, dev.concord.liquid.PipeFeed {
    public static final int IN = 0, OUT = 1, BY = 2;
    /** How long a worker's name stays up after they last worked it (ticks). */
    private static final long IDLE = 20;
    /** The most water it keeps (L). */
    public static final double WATER_HOLDS = 20;

    private double progress;
    private final double[] part = new double[2];
    private final FluidSlot water = new FluidSlot("water", WATER_HOLDS);
    /** What runs off it: the water it used, with the ore's fine waste in it. It runs into a tank at its low end, else over the floor. */
    private final FluidSlot tailings = new FluidSlot("water", WATER_HOLDS);
    private long drainedAt = -1;
    /** The recipe the progress and the part items are on: another starts from nothing. */
    private String recipe = "";
    private String worker = "";
    private long workedAt;
    /** Taking its torque off the shaft right now (its load is on the network). */
    private boolean shaking;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            // 0 progress (‰), 1 the water it holds (mL), 2 a batch's (mL), 3 the most it holds (mL), 4 its tailings (mL), 5 the most of them (mL),
            // 6 its water's temperature and 7 its tailings' (tenths of a °C).
            Recipe r = current(powered());
            return switch (index) {
                case 1 -> (int) Math.round(water.held() * 1000);
                case 2 -> r == null ? 0 : (int) Math.round(r.litres("water") * 1000);
                case 3 -> (int) Math.round(WATER_HOLDS * 1000);
                case 4 -> (int) Math.round(tailings.held() * 1000);
                case 5 -> (int) Math.round(tailings.holds() * 1000);
                case 6 -> (int) Math.round((water.lot().kelvin() - 273.15) * 10);
                case 7 -> (int) Math.round((tailings.lot().kelvin() - 273.15) * 10);
                default -> r == null ? 0 : (int) Math.round(1000 * progress / Yields.Spec.of(r, "water").time());
            };
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 8;
        }
    };

    public WashingTableBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WASHING_TABLE_ENTITY.get(), pos, state, 3);
    }

    /** A kinetic part: Power learns when it loads or goes, so a network is cut at an unloaded edge. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    /** Its recipes for one kind of effort: one ore in, one or two things out. */
    private static List<Recipe> recipes(boolean shaft) {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (!r.machine().equals(WashingTableBlock.MACHINE) || r.inputs().size() != 1 || r.outputs().isEmpty() || r.outputs().size() > 2) continue;
            if (r.effort().kind() == (shaft ? Recipe.Kind.ROTATION : Recipe.Kind.WORKER)) out.add(r);
        }
        return out;
    }

    /** The item ids its input slot takes, by hand or off a shaft. */
    public static List<String> takes() {
        List<String> out = new ArrayList<>();
        for (boolean shaft : new boolean[]{false, true}) {
            for (Recipe r : recipes(shaft)) if (!out.contains(r.inputs().get(0).item())) out.add(r.inputs().get(0).item());
        }
        return out;
    }

    private static Recipe recipeFor(String item, boolean shaft) {
        for (Recipe r : recipes(shaft)) if (r.inputs().get(0).item().equals(item)) return r;
        return null;
    }

    /** The recipe for what's in its input slot, or null. */
    private Recipe current(boolean shaft) {
        ItemStack in = stack(IN);
        return in.isEmpty() ? null : recipeFor(Planting.id(in.getItem()), shaft);
    }

    /** Whether a shaft shakes it: joined to anything kinetic below. Then nobody works it by hand. */
    public boolean powered() {
        if (level == null || level.isClientSide) return false;
        dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
        return n != null && n.size() > 1;
    }

    /** Taking its washing torque off the shaft: powered, with a batch it can start. */
    public boolean shaking() {
        return shaking;
    }

    /** Short of a batch's water, even after filling up. */
    @Override
    public boolean dry() {
        Recipe r = current(powered());
        return r != null && water.shortOf(this, r.litres("water"));
    }

    /** Whether each thing a recipe makes can go in its slot: empty, or holding the same. */
    private boolean fits(Recipe r) {
        for (int i = 0; i < r.outputs().size(); i++) {
            ItemStack out = stack(OUT + i);
            if (!out.isEmpty() && !Planting.id(out.getItem()).equals(r.outputs().get(i).item())) return false;
        }
        return true;
    }

    private Yields.State state(Recipe r) {
        int[] out = new int[r.outputs().size()];
        double[] p = new double[out.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = count(OUT + i);
            p[i] = part[i];
        }
        return new Yields.State(count(IN), out, p, progress, water.held());
    }

    /** A batch can start on a recipe: the ore and the water there, room for what comes of it. */
    private boolean canStart(Recipe r) {
        if (r == null || !fits(r) || water.shortOf(this, r.litres("water"))) return false;
        return Yields.ready(state(r), Yields.Spec.of(r, "water"), HOLDS);
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        // Its tailings into the tank at its low end, once a second.
        long time = sl.getGameTime();
        if (drainedAt < 0 || time < drainedAt || time - drainedAt >= 20) {
            drainedAt = time;
            // Its water keeps the warmth it came with, less what an open table loses standing.
            water.settle(sl, worldPosition);
            tailings.settle(sl, worldPosition);
            BlockPos sump = worldPosition.relative(getBlockState().getValue(WashingTableBlock.FACING));
            if (tailings.held() > 0 && sl.getBlockEntity(sump) instanceof TankBlockEntity && tailings.drain(sl, sump) > 0) setChanged();
        }
        boolean powered = powered();
        Recipe r = current(powered);
        if (r == null ? !recipe.isEmpty() : !r.id().equals(recipe)) {
            recipe = r == null ? "" : r.id();
            progress = 0; // hand work and joules don't mix, nor one ore's part items with another's
            part[0] = part[1] = 0;
        }
        boolean s = powered && canStart(r);
        if (s != shaking) {
            shaking = s;
            dev.concord.power.Power.update(sl, worldPosition, ((WashingTableBlock) getBlockState().getBlock()).part(sl, worldPosition, getBlockState()));
        }
        if (powered) {
            dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
            double w = n == null ? 0 : Math.abs(n.speed(worldPosition.asLong()));
            if (shaking && w > 0) run(r, WashingTableBlock.WASH * w * dev.concord.power.Power.DT, false);
        } else if (workshop() == null && tended()) work(1, tender());
        else if (!worker.isEmpty() && sl.getGameTime() - workedAt > IDLE) name("");
    }

    /** So much work into the batch, in the recipe's unit; byHand: the work's credited to who did it. */
    private void run(Recipe r, double work, boolean byHand) {
        if (!canStart(r)) return;
        Yields.Spec spec = Yields.Spec.of(r, "water");
        Yields.State was = state(r), now = Yields.run(was, spec, HOLDS, work);
        if (now.progress() == was.progress() && now.in() == was.in()) return;
        String inId = r.inputs().get(0).item();
        int used = was.in() - now.in();
        dev.concord.sim.flows.Parcel spent = water.take(was.litres() - now.litres());
        if (spent.empty()) spent = water.lot(); // a batch's water was taken as it began: what runs off is like what's in the tray
        // What it gives off, a batch's worth each: the water it used, with what the washing put in it. Full, the rest runs over the floor.
        int batches = spec.in() <= 0 ? 0 : used / spec.in();
        for (Recipe.Outflow o : r.fluidsOut()) {
            if (batches <= 0 || !o.fluid().equals(tailings.fluid())) continue;
            dev.concord.sim.flows.Fluid f = dev.concord.liquid.Fluids.get(o.fluid());
            dev.concord.sim.flows.Parcel off = spent.weighing(o.litres() * batches * (f == null ? 1000 : f.density()) / 1000);
            if (f != null) for (var c : o.carries().entrySet()) {
                if (f.share(c.getKey()) >= 0) off = off.carrying(f.share(c.getKey()), c.getValue(), f.shares());
            }
            tailings.add(off);
        }
        hold(IN, Planting.item(inId), now.in());
        BlockPos shop = workshop();
        if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, inId, true, used);
        for (int i = 0; i < now.out().length; i++) {
            String outId = r.outputs().get(i).item();
            int made = now.out()[i] - was.out()[i];
            part[i] = now.part()[i];
            hold(OUT + i, Planting.item(outId), now.out()[i]);
            if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, outId, false, made);
            // The batch's work goes on its product; the by-product comes free with it. Off a shaft nobody's hours go in.
            if (shop != null && made > 0 && level instanceof ServerLevel sl) {
                dev.concord.settlement.Workshops.made(sl, shop, Planting.item(outId), made, byHand && i == 0 ? spec.time() / Math.max(1e-9, spec.out()[0]) : 0);
            }
        }
        progress = now.progress();
        setChanged();
    }

    // ---- in the pipes ----

    @Override
    public FluidSlot fluidSlot() {
        return water;
    }

    /** Pipes join it on any side but underneath (its shaft's) and its low end (its outlet): a sink of fresh water while its slot has room (liquid/MachinePorts). */
    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("water", dev.concord.sim.flows.Cells.ALL & ~(1 << net.minecraft.core.Direction.DOWN.ordinal())
                & ~(1 << getBlockState().getValue(WashingTableBlock.FACING).ordinal()));
    }

    @Override
    public dev.concord.sim.flows.Feed feed() {
        return new dev.concord.sim.flows.Feed(false, FluidSlot.PIPED, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    // ---- as a workshop machine ----

    @Override
    public Map<String, Integer> holds() {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (int slot = 0; slot < 3; slot++) {
            ItemStack s = stack(slot);
            if (!s.isEmpty()) out.merge(Planting.id(s.getItem()), s.getCount(), Integer::sum);
        }
        return out;
    }

    @Override
    public int room(String item) {
        return takes().contains(item) ? room(IN, new ItemStack(Planting.item(item))) : 0;
    }

    @Override
    public int put(ItemStack stack) {
        return takes().contains(Planting.id(stack.getItem())) ? put(IN, stack) : 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        for (int slot : new int[]{OUT, BY}) {
            ItemStack out = stack(slot);
            if (!out.isEmpty() && Planting.id(out.getItem()).equals(item)) return take(slot, n);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public int size() {
        return HOLDS;
    }

    @Override
    public boolean hand() {
        return !powered();
    }

    @Override
    public double shaftPower() {
        if (!powered()) return Double.NaN;
        dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
        return WashingTableBlock.WASH * (n == null ? 0 : Math.abs(n.speed(worldPosition.asLong())));
    }

    @Override
    public boolean ready() {
        return !powered() && canStart(current(false));
    }

    /** Worked for so many ticks: by a worker stood at it (who), or by itself. Not while a shaft shakes it. */
    @Override
    public void work(double ticks, String who) {
        if (powered()) return;
        if (level != null) workedAt = level.getGameTime();
        name(who);
        Recipe r = current(false);
        if (r != null) run(r, ticks, true);
    }

    private void name(String who) {
        if (worker.equals(who)) return;
        worker = who;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Who's washing at it right now, or nobody (empty). */
    public String worker() {
        return worker;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putDouble("part0", part[0]);
        tag.putDouble("part1", part[1]);
        tag.putString("recipe", recipe);
        water.save(tag, "water");
        tailings.save(tag, "tailings");
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("progress")) progress = tag.getDouble("progress");
        part[0] = tag.getDouble("part0");
        part[1] = tag.getDouble("part1");
        if (tag.contains("recipe")) recipe = tag.getString("recipe");
        water.load(tag, "water");
        tailings.load(tag, "tailings");
        if (tag.contains("worker")) worker = tag.getString("worker");
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** All a client needs of it outside its screen: who's at it. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("worker", worker);
        return tag;
    }
}
