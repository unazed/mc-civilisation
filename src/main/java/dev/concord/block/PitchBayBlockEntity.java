package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pitch bay's pitch: what's still hot (kg, at a temperature), cooling each second its still steps it
 * (TarStills), and what's set (a kg a piece). Set pitch can be taken out of its bottom as a container's
 * one slot (a hopper under it); nothing goes in that way.
 */
public class PitchBayBlockEntity extends BlockEntity implements WorldlyContainer {
    /** What it holds at most (kg, hot and set together). */
    public static final double HOLDS = 200;
    /** Pitch sets below this (K, 60 °C). */
    public static final double SETS = 333.15;
    /** Seconds for pitch in a bay to lose about two thirds of its heat over the air's. */
    public static final double COOLS = 600;
    private double hot, kelvin = 288.15;
    private int set;
    /** Set pitch short of a whole piece (kg): kept for the next draw to make up (the owner's call, 2026-12-11: it was thrown away). */
    private double scrap;
    /** When it last cooled (game time; -1, not since it loaded), and the air it cools to (K). */
    private long cooled = -1;
    private double ambient = 288.15;

    public PitchBayBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.PITCH_BAY_ENTITY.get(), pos, state);
    }

    /** Set pitch short of a whole piece (kg), kept for the next draw. */
    public double scrap() {
        settle();
        return scrap;
    }

    public double hot() {
        return hot;
    }

    public double kelvin() {
        return kelvin;
    }

    public int set() {
        settle();
        return set;
    }

    public double room() {
        return Math.max(0, HOLDS - hot - set - scrap);
    }

    /**
     * Cooled for the time since it last was, by its own clock: whoever asks (its still each second, a
     * hopper, a stillman), so a bay whose still's gone still sets, and one beside two stills cools once.
     */
    private void settle() {
        if (level == null || level.isClientSide) return;
        long now = level.getGameTime();
        double seconds = cooled < 0 || now < cooled ? 0 : (now - cooled) / 20.0;
        cooled = now;
        if (hot <= 0 || seconds <= 0) return;
        kelvin = ambient + (kelvin - ambient) * Math.exp(-seconds / COOLS);
        if (kelvin <= SETS) {
            int pieces = (int) Math.floor(hot + scrap + 1e-9);
            set += pieces;
            scrap = Math.max(0, hot + scrap - pieces);
            hot = 0;
        }
        setChanged();
    }

    /** Pitch run in hot (kg, K); returns what it took. */
    public double fill(double kg, double k) {
        settle();
        double took = Math.min(room(), Math.max(0, kg));
        if (took <= 0) return 0;
        kelvin = hot <= 0 ? k : (hot * kelvin + took * k) / (hot + took);
        hot += took;
        setChanged();
        return took;
    }

    /** Cooling toward the air (K) since it last did: below SETS it's all set. */
    public void cool(double ambient) {
        this.ambient = ambient;
        settle();
    }

    /** Up to so many pieces of set pitch out. */
    public ItemStack breakOut(int most) {
        settle();
        int n = Math.min(most, Math.min(set, 64));
        if (n <= 0) return ItemStack.EMPTY;
        set -= n;
        setChanged();
        return new ItemStack(ConcordRegistry.PITCH.get(), n);
    }

    // ---- a container of its set pitch, to draw from below ----

    @Override
    public int getContainerSize() {
        return 1;
    }

    @Override
    public boolean isEmpty() {
        settle();
        return set <= 0;
    }

    @Override
    public ItemStack getItem(int slot) {
        return set <= 0 ? ItemStack.EMPTY : new ItemStack(ConcordRegistry.PITCH.get(), Math.min(set, 64));
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        return breakOut(amount);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return breakOut(64);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        // What's left after a hopper took some: the rest stays as it was counted.
        int now = Math.min(set, 64), after = stack.isEmpty() ? 0 : stack.getCount();
        set = Math.max(0, set - now + after);
        setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return false;
    }

    @Override
    public void clearContent() {
        set = 0;
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return side == Direction.DOWN ? new int[]{0} : new int[0];
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
        return false;
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return side == Direction.DOWN;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return false;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("hot", hot);
        tag.putDouble("scrap", scrap);
        tag.putDouble("kelvin", kelvin);
        tag.putInt("set", set);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        hot = tag.getDouble("hot");
        scrap = tag.getDouble("scrap");
        kelvin = tag.contains("kelvin") ? tag.getDouble("kelvin") : 288.15;
        set = tag.getInt("set");
    }
}
