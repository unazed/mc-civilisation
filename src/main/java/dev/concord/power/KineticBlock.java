package dev.concord.power;

import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block that's a part of a rotational network: what turns in it (its axis, or none for a
 * gearbox), which faces an axle comes out of, whether it's a cogwheel, and its numbers for the
 * model. Placing, breaking, loading or unloading one tells {@link Power} to rebuild around it.
 */
public abstract class KineticBlock extends Block implements EntityBlock {
    public enum Gear { NONE, SMALL, LARGE }

    /** How well a part's made: plain, or joinery (chosen timber, iron-bound: stronger, smoother). */
    public enum Tier { PLAIN, JOINERY }

    /** Its tier (shafts, cogwheels and gearboxes come in more than one). */
    public Tier tier() {
        return Tier.PLAIN;
    }

    protected KineticBlock(Properties properties) {
        super(properties);
    }

    /** Its tooltip past the name: what it's rated for, how it's used, its numbers. */
    protected void tips(java.util.List<Component> out) {
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, java.util.List<Component> tooltip, TooltipFlag flag) {
        java.util.List<Component> out = new java.util.ArrayList<>();
        tips(out);
        for (Component c : out) tooltip.add(c.copy().withStyle(ChatFormatting.GRAY));
    }

    /** A tooltip line, `concord.power.tip.<key>`; numbers go through {@link #num}. */
    public static Component tip(String key, Object... args) {
        Object[] a = args.clone();
        for (int i = 0; i < a.length; i++) if (a[i] instanceof Number n) a[i] = num(n.doubleValue());
        return Component.translatable("concord.power.tip." + key, a);
    }

    /** 0.5, 1200, 100 000: grouped in threes past four digits, up to two decimals, no trailing zeros. */
    public static String num(double v) {
        String s = java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        int dot = s.indexOf('.');
        String whole = dot < 0 ? s : s.substring(0, dot), rest = dot < 0 ? "" : s.substring(dot);
        if (whole.replace("-", "").length() > 4) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < whole.length(); i++) {
                int left = whole.length() - i;
                if (i > 0 && left % 3 == 0 && whole.charAt(i - 1) != '-') b.append(' ');
                b.append(whole.charAt(i));
            }
            whole = b.toString();
        }
        return whole + rest;
    }

    /** The axis its turning part turns on (its speed is about that axis' positive direction), or null. */
    public abstract Direction.Axis axis(BlockState state);

    /** Whether an axle comes out of this face. */
    public abstract boolean axle(BlockState state, Direction face);

    /**
     * The speed of the axle out of this face as a multiple of the part's own (about its axis' positive
     * direction): 1 for anything turning on an axis, ±1 by the face for a gearbox (no axis of its own).
     */
    public double axleSpeed(BlockState state, Direction face) {
        if (axis(state) != null) return 1;
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : -1;
    }

    public Gear gear() {
        return Gear.NONE;
    }

    /** Whether it fills the 3 × 3 in its plane (a large cogwheel, a flywheel), so nothing kinetic may stand there but what meshes. */
    public boolean wide() {
        return gear() == Gear.LARGE;
    }

    /** Whether it counts as wall for a room (a wall bearing, a machine's body); bare shafts and cogs don't. */
    public boolean seals() {
        return false;
    }

    /** Its part in the model: inertia, rating, drive, drag and friction. */
    public abstract Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state);

    /** Whether it's drawn turning (by the block entity renderer) rather than as a still model. */
    public boolean turns() {
        return true;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return turns() ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new KineticBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) Power.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        if (!now.is(state.getBlock())) Power.changed(level, pos);
    }

    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;
    }
}
