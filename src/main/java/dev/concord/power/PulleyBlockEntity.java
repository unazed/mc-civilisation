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
 * torque it puts on the far pulley (N·m there; its sign says which strand pulls) and what it's strung
 * at (N, from a take-up bearing), which clients draw the strands' sag from, and how worn it is (1:
 * worn through).
 */
public class PulleyBlockEntity extends KineticBlockEntity {
    private BlockPos partner;
    private int items;
    private float torque;
    private float strung = (float) Rope.STRUNG;
    private double wear;
    /** What the rope's strung at with no take-up bearing on it (N; the owning end's, set with the wrench). */
    private float setting = (float) Rope.STRUNG;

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

    /** What the rope is strung at (N), as last sent. */
    public float strung() {
        return strung;
    }

    /** What the rope's strung at with no take-up on it (N; on the owning end). */
    public float setting() {
        return setting;
    }

    /** Server: sets that. */
    public void setting(double n) {
        setting = (float) n;
        setChanged();
    }

    /** How worn the rope is: 1 is worn through (kept on the owning end). */
    public double wear() {
        return wear;
    }

    /** Server: the rope wears; true once it's worn through. */
    public boolean wear(double by) {
        if (by <= 0) return false;
        wear += by;
        setChanged();
        return wear >= 1;
    }

    /** Server: strung to another pulley (items: what it took, on the owning end), or unstrung (null). */
    public void rope(BlockPos to, int items) {
        partner = to;
        this.items = to == null ? 0 : items;
        torque = 0;
        wear = 0;
        setting = (float) Rope.STRUNG;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Server: the rope's torque and tension now, sent on when they move enough to change the sag. */
    public void torque(float now, float strung) {
        if (strung == this.strung && Math.abs(now - torque) < Math.max(5, 0.05 * Math.abs(torque))) return;
        torque = now;
        this.strung = strung;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** The tachometer's lines: the span, each strand's pull, where it slips, and its wear. */
    public void reading(Readout out) {
        BlockPos owner = PulleyBlock.owning(getBlockState()) ? worldPosition : partner;
        if (partner == null || level == null) {
            out.line("concord.power.label.rope", Readout.value(Component.translatable("concord.rope.none")));
            return;
        }
        PulleyBlockEntity o = level.getBlockEntity(owner) instanceof PulleyBlockEntity p ? p : this;
        // Its torque is on the far pulley; the grip as the owning end feels it.
        BlockPos far = owner.equals(worldPosition) ? partner : worldPosition;
        double[] pull = Rope.tensions(o.strung(), o.torque(), PulleyBlock.radius(level.getBlockState(far)));
        double span = Math.sqrt(worldPosition.distSqr(partner));
        out.line("concord.power.label.rope", Readout.value(Component.translatable("concord.rope.reading",
                KineticBlock.num(span), Math.round(o.strung()), Math.round(Math.max(pull[0], pull[1])), Math.round(Math.min(pull[0], pull[1])),
                Math.round(Rope.capacity(PulleyBlock.radius(level.getBlockState(owner)), o.strung())))));
        if (o.wear() > 0) out.line("concord.power.label.rope_wear", Readout.value(Component.literal(Math.round(100 * o.wear()) + "%")));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (partner != null) tag.put("partner", NbtUtils.writeBlockPos(partner));
        tag.putInt("items", items);
        tag.putFloat("torque", torque);
        tag.putFloat("strung", strung);
        tag.putDouble("wear", wear);
        tag.putFloat("setting", setting);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        partner = NbtUtils.readBlockPos(tag, "partner").orElse(null);
        items = tag.getInt("items");
        torque = tag.getFloat("torque");
        if (tag.contains("strung")) strung = tag.getFloat("strung");
        wear = tag.getDouble("wear");
        if (tag.contains("setting")) setting = tag.getFloat("setting");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        if (partner != null) tag.put("partner", NbtUtils.writeBlockPos(partner));
        tag.putFloat("torque", torque);
        tag.putFloat("strung", strung);
        tag.putDouble("wear", wear);
        return tag;
    }
}
