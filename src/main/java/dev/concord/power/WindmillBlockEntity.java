package dev.concord.power;

import dev.concord.ConcordRegistry;
import dev.concord.sim.wind.Wind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Optional;

/**
 * A windmill's hub: four arms of sails in the plane square to its axle, turning in the wind that
 * comes at its front. Every second the wind at the hub is read; only the part of it blowing
 * straight at the front turns the sails (a sail's torque goes with that squared, so a mill built
 * side-on to the wind gets little). Its stall torque is ½ρv²·Σr over the sails (a sail 1 m², its
 * thrust's lever its distance from the hub), and it freewheels at a tip-speed ratio of
 * {@link #TIP_RATIO}, the drag making the line between. Blocks upwind shelter it, and its sails
 * spill what a storm adds over the strongest fair wind ({@link Wind#taken}). Sails turn
 * clockwise seen from the front.
 */
public class WindmillBlockEntity extends KineticBlockEntity {
    /** Air (kg/m³), the sails' tip-speed ratio at freewheeling, a sail's mass (kg), arm lengths. */
    public static final double RHO = 1.225, TIP_RATIO = 3, SAIL_MASS = 15, HUB_MASS = 20;
    public static final int MIN = 2, MAX = 16;
    /** How far upwind blocks shelter it (m), and how much one right by it takes off the wind. */
    public static final int SHELTER = 24;
    public static final double SHELTERED = 0.4;
    private static final int SAMPLE = 20;
    /** With a fantail: how fast it turns the cap (rad/s at most, the wind side-on at 5 m/s or more). */
    public static final double YAW = 0.1;
    private static final int[][] ARMS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private int arms;
    private double drive, drag;
    private boolean obstructed;
    private BlockPos blocker;
    /** From the last reading, for the tachometer: the wind at the hub after shelter (m/s). */
    private double felt;
    /** With a fantail, the compass bearing its front points to (radians); synced. */
    private double yaw, sentYaw;

    public WindmillBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WINDMILL_ENTITY.get(), pos, state);
    }

    /** Sails on each arm, 0 while it's only a hub. */
    public int length() {
        return arms;
    }

    public boolean assembled() {
        return arms > 0;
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

    public BlockPos blocker() {
        return obstructed ? blocker : null;
    }

    /** Σ r over every sail (m): four arms of 1..L. */
    public static double leverSum(int length) {
        return 4 * length * (length + 1) / 2.0;
    }

    public double inertia() {
        double i = 2;
        for (int k = 1; k <= arms; k++) i += 4 * SAIL_MASS * k * k;
        return i;
    }

    public static double massOf(int length) {
        return HUB_MASS + 4 * length * SAIL_MASS;
    }

    public double mass() {
        return massOf(arms);
    }

    public double friction() {
        return WheelBlockEntity.frictionOf(mass());
    }

    private Direction front() {
        return getBlockState().getValue(WindmillBlock.FACING);
    }

    public boolean fantail() {
        return getBlockState().getValue(WindmillBlock.FANTAIL);
    }

    public double yaw() {
        return yaw;
    }

    /** A compass bearing for a block direction: north 0, east π/2. */
    public static double bearing(Direction d) {
        return Math.toRadians((d.toYRot() + 180) % 360);
    }

    /** The cap back square with the block (a fantail added or taken off). */
    public void faceBlock() {
        yaw = bearing(front());
        sync();
    }

    /**
     * Where the sails turn round, square with the block: the hub itself, or with a fantail the
     * block in front of it (the windshaft carries the sails out in front of the cap, clear of the
     * upright shaft under it).
     */
    private BlockPos centre() {
        return fantail() ? getBlockPos().relative(front()) : getBlockPos();
    }

    /** The sails' plane: a step a across (horizontal) and c up or across, square to the front, turned with the cap. */
    private BlockPos cell(BlockPos hub, Direction.Axis axis, int a, int c) {
        if (!fantail()) return Wheel.at(hub, axis, a, c);
        BlockPos o = hub.offset((int) Math.round(Math.sin(yaw)), 0, (int) Math.round(-Math.cos(yaw)));
        return o.offset((int) Math.round(a * Math.cos(yaw)), c, (int) Math.round(a * Math.sin(yaw)));
    }

    private Direction.Axis axis() {
        return front().getAxis();
    }

    // ---- assembly ----

    public Optional<WheelBlockEntity.Refusal> assemble(ServerLevel level) {
        Direction.Axis axis = axis();
        BlockPos hub = centre();
        int[] len = new int[4];
        for (int i = 0; i < 4; i++) {
            int k = 0;
            while (k < MAX && sail(level, Wheel.at(hub, axis, ARMS[i][0] * (k + 1), ARMS[i][1] * (k + 1)))) k++;
            len[i] = k;
        }
        int longest = Math.max(Math.max(len[0], len[1]), Math.max(len[2], len[3]));
        if (longest == 0) return refuse("none", null);
        for (int i = 0; i < 4; i++) {
            if (len[i] < longest) {
                BlockPos p = Wheel.at(hub, axis, ARMS[i][0] * (len[i] + 1), ARMS[i][1] * (len[i] + 1));
                return refuse("uneven", p);
            }
        }
        if (longest < MIN) return refuse("short", null);
        if (fantail() && level.isLoaded(hub) && Wheel.solid(level, hub)) return refuse("inside", hub);
        int l = longest;
        for (int a = -l - 1; a <= l + 1; a++) {
            for (int c = -l - 1; c <= l + 1; c++) {
                if (a == 0 && c == 0) continue;
                BlockPos p = Wheel.at(hub, axis, a, c);
                boolean onArm = (a == 0 || c == 0) && Math.abs(a + c) <= l;
                if (!onArm && sail(level, p)) return refuse("stray", p);
                if (!onArm && Math.sqrt(a * a + c * c) <= l + 0.5 && level.isLoaded(p) && Wheel.solid(level, p)) return refuse("inside", p);
            }
        }
        for (int i = 0; i < 4; i++) {
            for (int k = 1; k <= l; k++) level.setBlock(Wheel.at(hub, axis, ARMS[i][0] * k, ARMS[i][1] * k), Blocks.AIR.defaultBlockState(), 3);
        }
        arms = l;
        yaw = bearing(front());
        sample(level);
        sync();
        Power.changed(level, getBlockPos());
        return Optional.empty();
    }

    private static boolean sail(ServerLevel level, BlockPos p) {
        return level.isLoaded(p) && level.getBlockState(p).is(ConcordRegistry.SAIL.get());
    }

    private static Optional<WheelBlockEntity.Refusal> refuse(String why, BlockPos at) {
        Component reason = at == null ? Component.translatable("concord.windmill." + why, MIN, MAX)
                : Component.translatable("concord.windmill." + why, at.toShortString());
        return Optional.of(new WheelBlockEntity.Refusal(reason, at));
    }

    public void disassemble(ServerLevel level, boolean drop) {
        if (!assembled()) return;
        Direction.Axis axis = axis();
        int count = 0;
        for (int[] d : ARMS) {
            for (int k = 1; k <= arms; k++) {
                BlockPos p = Wheel.at(centre(), axis, d[0] * k, d[1] * k);
                if (!drop && level.isLoaded(p) && level.getBlockState(p).canBeReplaced()) level.setBlock(p, ConcordRegistry.SAIL.get().defaultBlockState(), 3);
                else count++;
            }
        }
        if (count > 0) Block.popResource(level, getBlockPos(), new ItemStack(ConcordRegistry.SAIL_ITEM.get(), count));
        arms = 0;
        drive = drag = 0;
        obstructed = false;
        sync();
        if (!drop) Power.changed(level, getBlockPos());
    }

    private void sync() {
        setChanged();
        if (level != null) level.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 2);
    }

    // ---- the wind ----

    public void serverTick() {
        if (!(level instanceof ServerLevel sl) || !assembled() || sl.getGameTime() % SAMPLE != 0) return;
        double d = drive, g = drag;
        boolean o = obstructed;
        sample(sl);
        if (d != drive || g != drag || o != obstructed) {
            Power.update(sl, getBlockPos(), ((WindmillBlock) getBlockState().getBlock()).part(sl, getBlockPos(), getBlockState()));
        }
    }

    private void sample(ServerLevel level) {
        BlockPos hub = getBlockPos();
        Direction.Axis axis = axis();
        BlockPos block = null;
        for (int a = -arms; a <= arms && block == null; a++) {
            for (int c = -arms; c <= arms; c++) {
                if (a == 0 && c == 0 && !fantail() || Math.sqrt(a * a + c * c) > arms + 0.5) continue;
                BlockPos p = cell(hub, axis, a, c);
                if (level.isLoaded(p) && Wheel.solid(level, p)) {
                    block = p.immutable();
                    break;
                }
            }
        }
        obstructed = block != null;
        blocker = block;
        double x = hub.getX() + 0.5, y = hub.getY() + 0.5, z = hub.getZ() + 0.5;
        double from = Winds.from(level, x, z);
        double v = Winds.at(level, x, y, z) * shelter(level, hub, axis, from);
        felt = v;
        Direction f = front();
        double fx = f.getStepX(), fz = f.getStepZ();
        if (fantail()) {
            // The fantail turns the cap round to the wind, fastest when it's side-on.
            double off = Math.IEEEremainder(from - yaw, Math.PI * 2);
            double turn = YAW * Math.sin(off) * Math.min(1, v / 5);
            yaw = Wind.norm(yaw + Math.max(-YAW, Math.min(YAW, turn)) * SAMPLE / 20.0);
            if (Math.abs(Math.IEEEremainder(yaw - sentYaw, Math.PI * 2)) > 0.01) {
                sentYaw = yaw;
                sync();
            }
            fx = Math.sin(yaw);
            fz = -Math.cos(yaw);
        }
        // Only what blows straight at the front turns the sails.
        double[] t = Wind.toward(from);
        double facing = -(t[0] * fx + t[1] * fz);
        // Sails spill what a storm adds over the strongest fair wind here: weather doesn't shear a working mill.
        double head = Wind.taken(v * Math.max(0, facing), y - level.getSeaLevel());
        double sum = leverSum(arms), tip = arms + 0.5;
        double stall = 0.5 * RHO * head * head * sum;
        // Clockwise seen from the front: about the front's own direction, backwards.
        // With a fantail the drive goes down the upright shaft (turning positively about up).
        double sense = fantail() ? 1 : -f.getAxisDirection().getStep();
        drive = sense * stall;
        drag = head > 0 ? stall / (TIP_RATIO * head / tip) : 0;
    }

    /**
     * How much of the wind reaches the sails (0 to 1): looking upwind from the hub and the four
     * sail tips, the nearest solid block on each line takes off up to SHELTERED, less the further it is.
     */
    private double shelter(ServerLevel level, BlockPos hub, Direction.Axis axis, double from) {
        double[] t = Wind.toward(from);
        double ux = -t[0], uz = -t[1];
        double sum = 0;
        int[][] starts = {{0, 0}, {arms, 0}, {-arms, 0}, {0, arms}, {0, -arms}};
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int[] s : starts) {
            BlockPos o = cell(hub, axis, s[0], s[1]);
            double ray = 1;
            for (int d = 1; d <= SHELTER; d++) {
                p.set(Math.floor(o.getX() + 0.5 + ux * d), o.getY(), Math.floor(o.getZ() + 0.5 + uz * d));
                if (p.equals(hub) || !level.isLoaded(p)) continue;
                if (Wheel.solid(level, p)) {
                    ray = 1 - SHELTERED * (1 - (d - 1) / (double) SHELTER);
                    break;
                }
            }
            sum += ray;
        }
        return sum / starts.length;
    }

    /** The tachometer's lines about the wind. */
    public void reading(Readout out) {
        if (!assembled()) {
            out.note(Component.translatable("concord.windmill.read.hub"), net.minecraft.ChatFormatting.GRAY);
            return;
        }
        if (obstructed) {
            out.note(Component.translatable("concord.windmill.read.blocked", blocker.toShortString()), net.minecraft.ChatFormatting.RED);
            return;
        }
        double free = drag > 0 ? Math.abs(drive) / drag * 60 / (2 * Math.PI) : 0;
        dev.concord.sim.kinetics.Network n = Power.networkAt(level, getBlockPos());
        double w = n == null ? 0 : n.speed(getBlockPos().asLong());
        out.line("concord.windmill.label.wind", Readout.value(Component.literal(String.format(java.util.Locale.ROOT, "%.1f m/s", felt))))
                .line("concord.wheel.label.held", Readout.value(Component.translatable("concord.power.nm", Math.round(Math.abs(drive)))))
                .line("concord.wheel.label.now", Readout.value(Component.translatable("concord.power.nm", Math.round(Math.abs(drive - drag * w)))))
                .line("concord.wheel.label.free", Readout.value(Component.translatable("concord.power.rpm", Math.round(free))));
    }

    // ---- saving ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("arms", arms);
        tag.putDouble("drive", drive);
        tag.putDouble("drag", drag);
        tag.putBoolean("obstructed", obstructed);
        tag.putDouble("yaw", yaw);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        arms = tag.getInt("arms");
        drive = tag.getDouble("drive");
        drag = tag.getDouble("drag");
        obstructed = tag.getBoolean("obstructed");
        yaw = sentYaw = tag.getDouble("yaw");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.putInt("arms", arms);
        tag.putDouble("yaw", yaw);
        return tag;
    }
}
