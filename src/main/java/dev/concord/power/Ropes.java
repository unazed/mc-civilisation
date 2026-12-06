package dev.concord.power;

import dev.concord.ConcordRegistry;
import dev.concord.sim.kinetics.Rope;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Stringing rope between pulleys, and taking it down. The wrench on one pulley, then on another,
 * strings a rope from the first (which owns it) to the second, if they line up and the way is clear:
 * both turn on one axis, with nothing between them along it (the rope runs in the plane the wheels
 * turn in), at most {@link Rope#MAX_SPAN} apart, and each strand's line clear of anything solid as it
 * hangs at rest. It takes rope items by its length. Sneak-use takes it down and gives them back; a
 * pulley broken, or a block put in a strand's way, drops them.
 */
public final class Ropes {
    private Ropes() {
    }

    /** The pulley each player has started a rope from. */
    private record From(ResourceKey<Level> dim, BlockPos pos) {
    }

    private static final Map<UUID, From> PENDING = new HashMap<>();

    public static void clear() {
        PENDING.clear();
    }

    /** Drive rope used on a pulley: start a rope here, or finish one started elsewhere. */
    public static boolean use(ServerLevel level, BlockPos pos, Player player) {
        From from = PENDING.get(player.getUUID());
        if (from == null || !from.dim().equals(level.dimension()) || from.pos().equals(pos)
                || !(level.getBlockState(from.pos()).getBlock() instanceof PulleyBlock)) {
            if (from != null && from.pos().equals(pos)) {
                PENDING.remove(player.getUUID());
                tell(player, Component.translatable("concord.rope.cancelled"), ChatFormatting.GRAY);
                return true;
            }
            if (partner(level, pos) != null) {
                tell(player, Component.translatable("concord.rope.taken"), ChatFormatting.RED);
                return true;
            }
            PENDING.put(player.getUUID(), new From(level.dimension(), pos.immutable()));
            tell(player, Component.translatable("concord.rope.from"), ChatFormatting.GRAY);
            return true;
        }
        String why = why(level, from.pos(), pos);
        if (why != null) {
            tell(player, Component.translatable("concord.rope.cant." + why), ChatFormatting.RED);
            return true;
        }
        Vec3 a = Vec3.atCenterOf(from.pos()), b = Vec3.atCenterOf(pos);
        double ra = PulleyBlock.radius(level.getBlockState(from.pos())), rb = PulleyBlock.radius(level.getBlockState(pos));
        int need = Rope.items(Math.hypot(b.x - a.x, b.z - a.z), b.y - a.y, (ra + rb) / 2);
        if (!player.getAbilities().instabuild && !take(player, need)) {
            tell(player, Component.translatable("concord.rope.short", need), ChatFormatting.RED);
            return true;
        }
        PENDING.remove(player.getUUID());
        string(level, from.pos(), pos, need);
        level.playSound(null, pos, SoundEvents.LEASH_KNOT_PLACE, SoundSource.BLOCKS, 1f, 0.8f);
        tell(player, Component.translatable("concord.rope.strung", KineticBlock.num(a.distanceTo(b)), need,
                Math.round(Rope.capacity(ra, strung(level, pos)))), ChatFormatting.GRAY);
        return true;
    }

    /** Drive rope used sneaking: takes the rope down, its items to the player. */
    public static boolean unstring(ServerLevel level, BlockPos pos, Player player) {
        if (partner(level, pos) == null) return false;
        cut(level, pos, player);
        level.playSound(null, pos, SoundEvents.LEASH_KNOT_BREAK, SoundSource.BLOCKS, 1f, 0.8f);
        return true;
    }

    /** Why two pulleys can't be strung, as a lang key's last part, or null: they can. */
    static String why(ServerLevel level, BlockPos a, BlockPos b) {
        BlockState sa = level.getBlockState(a), sb = level.getBlockState(b);
        if (!(sa.getBlock() instanceof PulleyBlock) || !(sb.getBlock() instanceof PulleyBlock)) return "gone";
        if (partner(level, a) != null || partner(level, b) != null) return "taken";
        Direction.Axis axis = sa.getValue(PulleyBlock.AXIS);
        if (sb.getValue(PulleyBlock.AXIS) != axis) return "axis";
        if (axis.choose(a.getX(), a.getY(), a.getZ()) != axis.choose(b.getX(), b.getY(), b.getZ())) return "plane";
        double span = Math.sqrt(a.distSqr(b));
        if (span < 2) return "close";
        if (span > Rope.MAX_SPAN) return "far";
        return clear(level, a, b) ? null : "blocked";
    }

    /** Whether both strands, hanging at rest, pass through nothing solid (the pulleys aside). */
    static boolean clear(ServerLevel level, BlockPos a, BlockPos b) {
        for (Vec3[] strand : strands(level, a, b)) {
            Vec3 p = strand[0], q = strand[1];
            double span = Math.hypot(q.x - p.x, q.z - p.z), rise = q.y - p.y, len = p.distanceTo(q);
            int n = Math.max(2, (int) Math.ceil(len * 4));
            for (int i = 1; i < n; i++) {
                double t = i / (double) n;
                Vec3 at = p.lerp(q, t);
                // Straight up or down (pulleys stacked), it hangs straight: no catenary to sample.
                double y = span < 0.05 ? at.y : p.y + Rope.height(t * span, span, rise, Rope.STRUNG, Rope.WEIGHT);
                BlockPos c = BlockPos.containing(at.x, y, at.z);
                if (c.equals(a) || c.equals(b)) continue;
                if (!level.isLoaded(c)) return false;
                BlockState s = level.getBlockState(c);
                if (!s.getCollisionShape(level, c).isEmpty() && s.getCollisionShape(level, c).bounds().move(c)
                        .inflate(0.02).contains(at.x, y, at.z)) return false;
            }
        }
        return true;
    }

    /**
     * The two strands between pulleys at a and b turning about an axis: each from one rim to the
     * other, ±r along n = axis × (b − a) at each pulley's own r, the + strand first (see
     * {@link Rope#tensions}: it pulls when the far pulley's torque is positive).
     */
    public static Vec3[][] strands(BlockPos a, double ra, BlockPos b, double rb, Direction.Axis axis) {
        Vec3 pa = Vec3.atCenterOf(a), pb = Vec3.atCenterOf(b);
        Vec3 e = Vec3.atLowerCornerOf(Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE).getNormal());
        Vec3 n = e.cross(pb.subtract(pa)).normalize();
        return new Vec3[][]{{pa.add(n.scale(ra)), pb.add(n.scale(rb))}, {pa.subtract(n.scale(ra)), pb.subtract(n.scale(rb))}};
    }

    /** As above for the pulleys there now (a small one's size for anything else). */
    public static Vec3[][] strands(net.minecraft.world.level.BlockGetter level, BlockPos a, BlockPos b) {
        BlockState sa = level.getBlockState(a);
        return strands(a, PulleyBlock.radius(sa), b, PulleyBlock.radius(level.getBlockState(b)), sa.getValue(PulleyBlock.AXIS));
    }

    /**
     * What the rope at a pulley is strung at (N): set by a take-up bearing on either pulley's shaft
     * (next to it, along its axis; the tighter, if both have one), else as set on the rope with the
     * wrench (kept on its owning end).
     */
    public static double strung(Level level, BlockPos pos) {
        double t = 0;
        for (BlockPos b : takeUps(level, pos)) t = Math.max(t, TakeUpBlock.tension(level.getBlockState(b)));
        if (t > 0) return t;
        BlockPos owner = owner(level, pos);
        return owner != null && level.isLoaded(owner) && level.getBlockEntity(owner) instanceof PulleyBlockEntity p ? p.setting() : Rope.STRUNG;
    }

    /**
     * The wrench, sneaking, on a strung pulley: its rope a step tighter (by +1) or slacker (−1). Any
     * take-up bearing on it is screwed to match, so the two never disagree.
     */
    static boolean tension(ServerLevel level, BlockPos pos, int by, Player player) {
        BlockPos owner = owner(level, pos);
        if (owner == null || !(level.getBlockEntity(owner) instanceof PulleyBlockEntity p)) {
            tell(player, Component.translatable("concord.rope.unstrung"), ChatFormatting.RED);
            return true;
        }
        double now = Math.max(Rope.TAKE_UP_LEAST, Math.min(Rope.TAKE_UP_MOST, strung(level, pos) + by * Rope.TAKE_UP_STEP));
        p.setting(now);
        int screw = (int) Math.round(now / Rope.TAKE_UP_STEP);
        for (BlockPos b : takeUps(level, pos)) level.setBlock(b, level.getBlockState(b).setValue(TakeUpBlock.SCREW, screw), 3);
        Power.changed(level, owner);
        player.displayClientMessage(Component.translatable("concord.rope.take_up", Math.round(now),
                Math.round(Rope.capacity(PulleyBlock.radius(level.getBlockState(owner)), now))), true);
        return true;
    }

    /** The rope's owning end, from either end, or null: no rope. */
    private static BlockPos owner(Level level, BlockPos pos) {
        BlockPos q = partner(level, pos);
        if (q == null) return null;
        return PulleyBlock.owning(level.getBlockState(pos)) ? pos : q;
    }

    /** The take-up bearings on the shafts of the rope's pulleys (from either end). */
    private static java.util.List<BlockPos> takeUps(Level level, BlockPos pos) {
        java.util.List<BlockPos> out = new java.util.ArrayList<>();
        takeUps(level, pos, out);
        BlockPos q = partner(level, pos);
        if (q != null && level.isLoaded(q)) takeUps(level, q, out);
        return out;
    }

    private static void takeUps(Level level, BlockPos pos, java.util.List<BlockPos> out) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof PulleyBlock)) return;
        Direction.Axis axis = s.getValue(PulleyBlock.AXIS);
        for (Direction.AxisDirection d : Direction.AxisDirection.values()) {
            BlockPos b = pos.relative(Direction.fromAxisAndDirection(axis, d));
            BlockState n = level.getBlockState(b);
            if (n.getBlock() instanceof TakeUpBlock && n.getValue(TakeUpBlock.AXIS) == axis) out.add(b);
        }
    }

    /** The pulley a rope from pos runs to, or null. */
    public static BlockPos partner(Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof PulleyBlockEntity p ? p.partner() : null;
    }

    /** The pulley the rope joins pos to while it grips (the owning end's say), or null. */
    static BlockPos joinedTo(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(PulleyBlock.ROPE) == PulleyBlock.End.NONE) return null;
        BlockPos q = partner(level, pos);
        if (q == null || !level.isLoaded(q)) return null;
        BlockState qs = level.getBlockState(q);
        if (!(qs.getBlock() instanceof PulleyBlock) || !pos.equals(partner(level, q))) return null;
        BlockState owner = PulleyBlock.owning(state) ? state : qs;
        return PulleyBlock.owning(owner) && owner.getValue(PulleyBlock.JOINED) ? q : null;
    }

    /** Strings a rope from a to b as the wrench would, rope aside (for tests); why it can't, or null. */
    public static String tie(ServerLevel level, BlockPos a, BlockPos b) {
        String why = why(level, a, b);
        if (why == null) string(level, a, b, 0);
        return why;
    }

    private static void string(ServerLevel level, BlockPos a, BlockPos b, int items) {
        set(level, a, PulleyBlock.End.OWNER, b, items);
        set(level, b, PulleyBlock.End.FAR, a, 0);
    }

    private static void set(ServerLevel level, BlockPos pos, PulleyBlock.End end, BlockPos to, int items) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof PulleyBlock) {
            level.setBlock(pos, s.setValue(PulleyBlock.ROPE, end).setValue(PulleyBlock.JOINED, end == PulleyBlock.End.OWNER), 3);
        }
        if (level.getBlockEntity(pos) instanceof PulleyBlockEntity p) p.rope(to, items);
        Power.changed(level, pos);
    }

    /**
     * Takes the rope at pos down: both ends let go, and its items go to the player, or fall at pos
     * (a pulley broken, the rope knocked off).
     */
    static void cut(ServerLevel level, BlockPos pos, Player player) {
        cut(level, pos, player, 0);
    }

    /** Takes the rope down, less some items (a snapped length, lost). */
    private static void cut(ServerLevel level, BlockPos pos, Player player, int lost) {
        BlockPos q = partner(level, pos);
        if (q == null) return;
        int items = -lost;
        if (level.getBlockEntity(pos) instanceof PulleyBlockEntity p) items += p.items();
        if (level.isLoaded(q) && level.getBlockEntity(q) instanceof PulleyBlockEntity p && pos.equals(p.partner())) {
            items += p.items();
            set(level, q, PulleyBlock.End.NONE, null, 0);
        }
        if (level.getBlockState(pos).getBlock() instanceof PulleyBlock) set(level, pos, PulleyBlock.End.NONE, null, 0);
        else if (level.getBlockEntity(pos) instanceof PulleyBlockEntity p) p.rope(null, 0);
        Power.changed(level, pos);
        if (items <= 0) return;
        ItemStack rope = new ItemStack(ConcordRegistry.DRIVE_ROPE.get(), items);
        if (player != null && !player.getAbilities().instabuild) {
            if (!player.getInventory().add(rope)) player.drop(rope, false);
        } else if (player == null) {
            net.minecraft.world.Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, rope);
        }
    }

    /**
     * Every so often (Power's check, every so many seconds): a rope with something put in its way
     * comes off, its rope falling; one worked past its limit wears, and snaps when worn through,
     * a length of it lost.
     */
    static void check(ServerLevel level, BlockPos owner, double seconds) {
        BlockPos q = partner(level, owner);
        if (q == null || !level.isLoaded(q)) return;
        if (!owner.equals(partner(level, q))) {
            // Its far end went while this end was unloaded: the rope's lying here.
            cut(level, owner, null);
            return;
        }
        if (!clear(level, owner, q)) {
            cut(level, owner, null);
            level.playSound(null, owner, SoundEvents.LEASH_KNOT_BREAK, SoundSource.BLOCKS, 1f, 0.6f);
            announce(level, owner, Component.translatable("concord.rope.off"));
            return;
        }
        if (!(level.getBlockEntity(owner) instanceof PulleyBlockEntity pe)) return;
        double[] pull = Rope.tensions(pe.strung(), pe.torque(), PulleyBlock.radius(level.getBlockState(q)));
        if (!pe.wear(Rope.wear(Math.max(pull[0], pull[1]), seconds))) return;
        cut(level, owner, null, 1);
        level.playSound(null, owner, SoundEvents.LEASH_KNOT_BREAK, SoundSource.BLOCKS, 1.5f, 0.5f);
        level.playSound(null, q, SoundEvents.LEASH_KNOT_BREAK, SoundSource.BLOCKS, 1.5f, 0.5f);
        announce(level, owner, Component.translatable("concord.rope.snapped"));
    }

    private static void announce(ServerLevel level, BlockPos at, Component msg) {
        for (ServerPlayer p : level.players()) if (p.blockPosition().closerThan(at, 48)) p.sendSystemMessage(msg);
    }

    /** Takes n rope items from the player; false (and none taken) if they haven't that many. */
    private static boolean take(Player player, int n) {
        var inv = player.getInventory();
        int have = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(ConcordRegistry.DRIVE_ROPE.get())) have += inv.getItem(i).getCount();
        if (have < n) return false;
        for (int i = 0; i < inv.getContainerSize() && n > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(ConcordRegistry.DRIVE_ROPE.get())) continue;
            int t = Math.min(n, s.getCount());
            s.shrink(t);
            n -= t;
        }
        inv.setChanged();
        return true;
    }

    private static void tell(Player player, Component c, ChatFormatting colour) {
        player.displayClientMessage(c.copy().withStyle(colour), true);
    }
}
