package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * A well head's place in the liquid networks (it holds nothing: its water is the chunk's aquifer).
 * It keeps its headings as last found (liquid/Wells.headings): by chunk, each column's floor.
 */
public class WellBlockEntity extends BlockEntity {
    /** How long a look for its headings stands (ticks). */
    private static final long LOOK = 200;
    private Map<Long, int[]> headings = Map.of();
    private long looked = Long.MIN_VALUE;

    public WellBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WELL_ENTITY.get(), pos, state);
    }

    public Map<Long, int[]> headings() {
        return headings;
    }

    /** Whether its headings are to be looked for again. */
    public boolean stale(long now) {
        return looked == Long.MIN_VALUE || now < looked || now - looked >= LOOK;
    }

    /** What a look found (null: it couldn't see them all, so what it had stands). */
    public void found(Map<Long, int[]> found, long now) {
        looked = now;
        if (found == null || same(found, headings)) return;
        headings = Map.copyOf(found);
        setChanged();
    }

    private static boolean same(Map<Long, int[]> a, Map<Long, int[]> b) {
        if (a.size() != b.size()) return false;
        for (var e : a.entrySet()) if (!java.util.Arrays.equals(e.getValue(), b.get(e.getKey()))) return false;
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag list = new ListTag();
        headings.forEach((chunk, floors) -> {
            CompoundTag t = new CompoundTag();
            t.putLong("chunk", chunk);
            t.putIntArray("floors", floors);
            list.add(t);
        });
        tag.put("headings", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        Map<Long, int[]> found = new HashMap<>();
        for (Tag t : tag.getList("headings", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            found.put(c.getLong("chunk"), c.getIntArray("floors"));
        }
        headings = Map.copyOf(found);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }
}
