package dev.concord.power;

import dev.concord.ConcordRegistry;
import dev.concord.sim.kinetics.Rope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A rope pulley's turning (as any kinetic part's) and its rope: the pulley at its other end, how
 * many rope items it took (given back when it's taken down), and on the end that owns the rope, the
 * torque it puts on the far pulley (N·m there; its sign says which strand pulls), which clients draw
 * the strands' sag from.
 */
public class PulleyBlockEntity extends KineticBlockEntity {
    private BlockPos partner;
    private int items;
    private float torque;

    public PulleyBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.PULLEY_ENTITY.get(), pos, state);
    }

    /** The pulley at the rope's other end, or null: no rope. */
    public BlockPos partner() {
        return partner;
    }

    /** The rope items stringing it took (kept on the owning end). */
    public int items() {
        return items;
    }

    /** The torque the rope puts on the far pulley (N·m), as last sent. */
    public float torque() {
        return torque;
    }

    /** Server: strung to another pulley (items: what it took, on the owning end), or unstrung (null). */
    public void rope(BlockPos to, int items) {
        partner = to;
        this.items = to == null ? 0 : items;
        torque = 0;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Server: the rope's torque now, sent on when it moves enough to change the sag. */
    public void torque(float now) {
        if (Math.abs(now - torque) < Math.max(5, 0.05 * Math.abs(torque))) return;
        torque = now;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** The tachometer's lines: the span, each strand's pull, and where it slips. */
    public void reading(Readout out) {
        BlockPos owner = PulleyBlock.owning(getBlockState()) ? worldPosition : partner;
        if (partner == null || level == null) {
            out.line("concord.power.label.rope", Readout.value(Component.translatable("concord.rope.none")));
            return;
        }
        float t = level.getBlockEntity(owner) instanceof PulleyBlockEntity o ? o.torque() : 0;
        double[] pull = Rope.tensions(Rope.STRUNG, t, PulleyBlock.RADIUS);
        double span = Math.sqrt(worldPosition.distSqr(partner));
        out.line("concord.power.label.rope", Readout.value(Component.translatable("concord.rope.reading",
                KineticBlock.num(span), Math.round(Math.max(pull[0], pull[1])), Math.round(Math.min(pull[0], pull[1])),
                Math.round(Rope.capacity(PulleyBlock.RADIUS, Rope.STRUNG)))));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (partner != null) tag.put("partner", NbtUtils.writeBlockPos(partner));
        tag.putInt("items", items);
        tag.putFloat("torque", torque);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        partner = NbtUtils.readBlockPos(tag, "partner").orElse(null);
        items = tag.getInt("items");
        torque = tag.getFloat("torque");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (partner != null) tag.put("partner", NbtUtils.writeBlockPos(partner));
        tag.putFloat("torque", torque);
        return tag;
    }
}
