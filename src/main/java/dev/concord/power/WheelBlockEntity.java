package dev.concord.power;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A water wheel's hub: its assembled ring (radius 0 while it's only a hub) and what the water does
 * to it. Every second each paddle cell is read: water flowing past pushes the paddle along the
 * wheel's turn by its speed along the tangent (falling water hard, down), so the wheel's stall
 * torque is Σ k·r·v and its drag Σ k·r² over the wet paddles, and it freewheels where the paddles
 * keep pace with the water. Still water does nothing, but a river's carries a weak current.
 * Anything solid in the wheel's disc stops it.
 */
public class WheelBlockEntity extends KineticBlockEntity {
    /** N·s/m: a wet paddle's push for each m/s the water outruns it. Paddle mass (kg), placeholder. */
    public static final double K = 100, FLOW = 2, FALL = 4, RIVER = 0.4;
    /**
     * kg of a paddle with its share of rim and spoke, and of the bare hub; the bearings' friction
     * (μ) and the journal's radius (m): turning the wheel costs μ·m·g·r whatever its speed, so a
     * big wheel costs more to keep turning. Placeholders.
     */
    public static final double PADDLE_MASS = 25, HUB_MASS = 20, BEARING = 0.05, JOURNAL = 0.15;
    /** kg of falling water a paddle catches and carries down (an overshot wheel's buckets), and g. */
    public static final double CAUGHT = 40, G = 9.81;
    private static final int SAMPLE = 20;

    private int radius;
    private double drive, drag;
    private boolean obstructed;
    /** From the last reading, for the tachometer: what's in the way, wet paddles, and the water's push each way (N·m). */
    private BlockPos blocker;
    private int wet;
    private double forward, backward;

    public WheelBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WHEEL_ENTITY.get(), pos, state);
    }

    public int radius() {
        return radius;
    }

    public boolean assembled() {
        return radius > 0;
    }

    public double drive() {
        return obstructed ? 0 : drive;
    }

    public double drag() {
        return drag;
    }

    public boolean obstructed() {
        return obstructed;
    }

    public double inertia() {
        return 2 + Wheel.ring(radius).size() * PADDLE_MASS * radius * radius;
    }

    /** The wheel's mass (kg): the hub, and its paddles once assembled. */
    public double mass() {
        return HUB_MASS + (assembled() ? Wheel.ring(radius).size() * PADDLE_MASS : 0);
    }

    /** What its bearings take to keep it turning (N·m): heavier wheels, more. */
    public double friction() {
        return frictionOf(mass());
    }

    /** An assembled wheel's mass (kg) at this radius. */
    public static double massOf(int radius) {
        return HUB_MASS + Wheel.ring(radius).size() * PADDLE_MASS;
    }

    /** Bearing friction (N·m) for a wheel of this mass. */
    public static double frictionOf(double mass) {
        return BEARING * mass * G * JOURNAL;
    }

    private Direction.Axis axis() {
        return getBlockState().getValue(WaterWheelBlock.AXIS);
    }

    // ---- assembly ----

    /** Why a wheel won't assemble, and the block at fault (null when it's no one place). */
    public record Refusal(Component reason, BlockPos at) {
    }

    /** Takes the ring of paddles round the hub into the wheel, or says why it can't. */
    public Optional<Refusal> assemble(ServerLevel level) {
        Direction.Axis axis = axis();
        BlockPos hub = getBlockPos();
        int best = 0, found = 0;
        for (int r = Wheel.MIN; r <= Wheel.MAX; r++) {
            int n = 0;
            for (int[] d : Wheel.ring(r)) if (paddle(level, Wheel.at(hub, axis, d[0], d[1]))) n++;
            if (n > found) {
                found = n;
                best = r;
            }
        }
        if (best == 0) return Optional.of(new Refusal(Component.translatable("concord.wheel.none"), null));
        for (int[] d : Wheel.ring(best)) {
            BlockPos p = Wheel.at(hub, axis, d[0], d[1]);
            if (!paddle(level, p)) return Optional.of(new Refusal(Component.translatable("concord.wheel.gap", p.toShortString()), p));
        }
        for (int a = -best - 1; a <= best + 1; a++) {
            for (int c = -best - 1; c <= best + 1; c++) {
                BlockPos p = Wheel.at(hub, axis, a, c);
                if (!level.isLoaded(p)) continue;
                if (!Wheel.onRing(a, c, best) && paddle(level, p)) {
                    return Optional.of(new Refusal(Component.translatable("concord.wheel.stray", p.toShortString()), p));
                }
                if (Wheel.inside(a, c, best) && Wheel.solid(level, p)) {
                    return Optional.of(new Refusal(Component.translatable("concord.wheel.inside", p.toShortString()), p));
                }
            }
        }
        for (int[] d : Wheel.ring(best)) level.setBlock(Wheel.at(hub, axis, d[0], d[1]), Blocks.AIR.defaultBlockState(), 3);
        radius = best;
        sample(level);
        sync();
        Power.changed(level, hub); // its inertia has grown: rebuild
        return Optional.empty();
    }

    private static boolean paddle(ServerLevel level, BlockPos p) {
        return level.isLoaded(p) && level.getBlockState(p).is(ConcordRegistry.PADDLE.get());
    }

    /** Puts the paddles back where they fit and drops the rest. */
    public void disassemble(ServerLevel level, boolean drop) {
        if (!assembled()) return;
        Direction.Axis axis = axis();
        int count = 0;
        for (int[] d : Wheel.ring(radius)) {
            BlockPos p = Wheel.at(getBlockPos(), axis, d[0], d[1]);
            if (!drop && level.isLoaded(p) && level.getBlockState(p).canBeReplaced()) level.setBlock(p, ConcordRegistry.PADDLE.get().defaultBlockState(), 3);
            else count++;
        }
        if (count > 0) Block.popResource(level, getBlockPos(), new ItemStack(ConcordRegistry.PADDLE_ITEM.get(), count));
        radius = 0;
        drive = drag = 0;
        obstructed = false;
        sync();
        if (!drop) Power.changed(level, getBlockPos());
    }

    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 2);
    }

    // ---- the water ----

    public void serverTick() {
        if (!(level instanceof ServerLevel sl) || !assembled() || sl.getGameTime() % SAMPLE != 0) return;
        double d = drive, g = drag;
        boolean o = obstructed;
        sample(sl);
        if (d != drive || g != drag || o != obstructed) {
            Power.update(sl, getBlockPos(), ((WaterWheelBlock) getBlockState().getBlock()).part(sl, getBlockPos(), getBlockState()));
        }
    }

    /** The river's current here (m/s), found once: along its longer stretch of water. */
    private Vec3 current;

    /**
     * One current for every paddle, as a river has: so a wheel dipped in it turns, while one sunk
     * whole, lying flat or set with its axle along the stream feels it cancel. The game's rivers
     * have no flow, so it runs along the longer way the water reaches from here, and which way
     * along it is fixed by where the wheel stands.
     */
    private Vec3 current(ServerLevel level, BlockPos at) {
        if (current == null) {
            int x = reach(level, at, Direction.EAST) + reach(level, at, Direction.WEST);
            int z = reach(level, at, Direction.SOUTH) + reach(level, at, Direction.NORTH);
            BlockPos h = getBlockPos();
            int sign = (((h.getX() >> 6) * 31 + (h.getZ() >> 6)) & 1) == 0 ? 1 : -1;
            current = x >= z ? new Vec3(sign * RIVER, 0, 0) : new Vec3(0, 0, sign * RIVER);
        }
        return current;
    }

    private static int reach(ServerLevel level, BlockPos from, Direction d) {
        int n = 0;
        BlockPos.MutableBlockPos p = from.mutable();
        while (n < 32) {
            p.move(d);
            if (!level.isLoaded(p) || !level.getFluidState(p).is(FluidTags.WATER)) break;
            n++;
        }
        return n;
    }

    private void sample(ServerLevel level) {
        Direction.Axis axis = axis();
        BlockPos hub = getBlockPos();
        Vec3 e = Vec3.atLowerCornerOf(Direction.get(Direction.AxisDirection.POSITIVE, axis).getNormal());
        double push = 0, hold = 0, ahead = 0, back = 0;
        int n = 0;
        BlockPos block = null;
        for (int a = -radius; a <= radius && block == null; a++) {
            for (int c = -radius; c <= radius; c++) {
                if (a == 0 && c == 0) continue;
                if (Math.sqrt(a * a + c * c) > radius + 0.5) continue;
                BlockPos p = Wheel.at(hub, axis, a, c);
                if (level.isLoaded(p) && Wheel.solid(level, p)) {
                    block = p.immutable();
                    break;
                }
            }
        }
        for (int[] d : Wheel.ring(radius)) {
            BlockPos p = Wheel.at(hub, axis, d[0], d[1]);
            // A paddle in an unloaded chunk counts as dry (its flow reads its neighbours too).
            if (!level.hasChunksAt(p.offset(-1, 0, -1), p.offset(1, 0, 1))) continue;
            FluidState fs = level.getFluidState(p);
            if (!fs.is(FluidTags.WATER)) continue;
            Vec3 rel = Vec3.atLowerCornerOf(p.subtract(hub));
            double r = rel.length();
            Vec3 t = e.cross(rel).normalize(); // the way a paddle here moves when the wheel turns positively
            Vec3 v = Vec3.ZERO;
            boolean falling = false;
            if (!fs.isSource()) {
                Vec3 flow = fs.getFlow(level, p);
                v = new Vec3(flow.x, 0, flow.z).scale(FLOW);
                falling = fs.hasProperty(FlowingFluid.FALLING) && fs.getValue(FlowingFluid.FALLING);
                if (falling) v = v.add(0, -FALL, 0);
            } else if (level.getBiome(p).is(BiomeTags.IS_RIVER)) {
                v = current(level, p); // rivers are still water in the game: a weak current past the paddles
            }
            double tq = K * r * v.dot(t);
            // Falling water is caught and carried down: its weight turns the wheel. That's most of an
            // overshot wheel's power (water in a pool floats, so only falling water counts). Buckets fill
            // less the faster the rim passes the falling water, none at its speed, so the weight's push
            // fades with speed: it adds drag as well, and the wheel can't run away past its water.
            double weightDrag = 0;
            if (falling) {
                double s = -t.y;
                tq += CAUGHT * G * r * s;
                weightDrag = CAUGHT * G * r * Math.abs(s) * r / FALL;
            }
            push += tq;
            if (tq > 0) ahead += tq;
            else back -= tq;
            hold += K * r * r + weightDrag;
            n++;
        }
        drive = push;
        drag = hold;
        obstructed = block != null;
        blocker = block;
        wet = n;
        forward = ahead;
        backward = back;
    }

    /** The tachometer's lines about the water (adding to the part's own readout). */
    public void reading(Readout out) {
        if (!assembled()) {
            out.note(Component.translatable("concord.wheel.read.hub"), net.minecraft.ChatFormatting.GRAY);
            return;
        }
        if (obstructed) {
            out.note(Component.translatable("concord.wheel.read.blocked", blocker.toShortString()), net.minecraft.ChatFormatting.RED);
            return;
        }
        if (wet == 0) {
            out.note(Component.translatable("concord.wheel.read.dry"), net.minecraft.ChatFormatting.GRAY);
            return;
        }
        double free = drag > 0 ? Math.abs(drive) / drag * 60 / (2 * Math.PI) : 0;
        dev.concord.sim.kinetics.Network n = Power.networkAt(level, getBlockPos());
        double w = n == null ? 0 : n.speed(getBlockPos().asLong());
        out.line("concord.wheel.label.water", Readout.value(Component.translatable("concord.wheel.read.wet", wet)))
                .line("concord.wheel.label.push", Readout.value(Component.translatable("concord.wheel.read.push", Math.round(forward), Math.round(backward))))
                .line("concord.wheel.label.held", Readout.value(Component.translatable("concord.power.nm", Math.round(drive))))
                .line("concord.wheel.label.now", Readout.value(Component.translatable("concord.power.nm", Math.round(drive - drag * w))))
                .line("concord.wheel.label.free", Readout.value(Component.translatable("concord.power.rpm", Math.round(free))));
    }

    public BlockPos blocker() {
        return obstructed ? blocker : null;
    }

    // ---- saving ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("radius", radius);
        tag.putDouble("drive", drive);
        tag.putDouble("drag", drag);
        tag.putBoolean("obstructed", obstructed);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        radius = tag.getInt("radius");
        drive = tag.getDouble("drive");
        drag = tag.getDouble("drag");
        obstructed = tag.getBoolean("obstructed");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("radius", radius);
        return tag;
    }

    /** The paddles' places for drawing, as (a, c) steps in the plane. */
    public List<int[]> paddles() {
        return assembled() ? Wheel.ring(radius) : new ArrayList<>();
    }
}
