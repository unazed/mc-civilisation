package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What one tank block holds (slice 4): a fluid (by id; "" empty), its mass (kg, at most a cubic metre's
 * worth), its temperature and what it carries (shares, in the fluid's order). Stacked tanks are one
 * column to Liquids, which fills them bottom up.
 */
public class TankBlockEntity extends BlockEntity {
    /** A tank block's volume (m³). */
    public static final double VOLUME = 1;
    private String fluid = "";
    private double mass, kelvin = 288.15;
    private double[] shares = new double[0];
    /** Whether its column runs over when full, rather than shutting its inlets (asked of the lowest tank). */
    private boolean overflows;

    public boolean overflows() {
        return overflows;
    }

    public void overflows(boolean on) {
        overflows = on;
        setChanged();
    }

    public TankBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.TANK_ENTITY.get(), pos, state);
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

    public String fluid() {
        return fluid;
    }

    public double mass() {
        return mass;
    }

    public double kelvin() {
        return kelvin;
    }

    public double[] shares() {
        return shares.clone();
    }

    /** Sets what it holds (none: an empty fluid id and no mass). Unchanged, it isn't marked to be saved again. */
    public void hold(String fluid, double mass, double kelvin, double[] shares) {
        String f = mass > 1e-6 ? fluid : "";
        double m = Math.max(0, mass);
        if (this.fluid.equals(f) && this.mass == m && this.kelvin == kelvin
                && java.util.Arrays.equals(this.shares, shares == null ? new double[0] : shares)) return;
        boolean moved = !this.fluid.equals(fluid) || Math.abs(this.mass - mass) > 1;
        this.fluid = f;
        this.mass = Math.max(0, mass);
        this.kelvin = kelvin;
        this.shares = shares == null ? new double[0] : shares.clone();
        setChanged();
        if (moved && level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("fluid", fluid);
        tag.putDouble("mass", mass);
        tag.putDouble("kelvin", kelvin);
        tag.putBoolean("overflows", overflows);
        long[] bits = new long[shares.length];
        for (int i = 0; i < bits.length; i++) bits[i] = Double.doubleToLongBits(shares[i]);
        tag.putLongArray("shares", bits);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fluid = tag.getString("fluid");
        mass = tag.getDouble("mass");
        kelvin = tag.contains("kelvin") ? tag.getDouble("kelvin") : 288.15;
        overflows = tag.getBoolean("overflows");
        long[] bits = tag.getLongArray("shares");
        shares = new double[bits.length];
        for (int i = 0; i < bits.length; i++) shares[i] = Double.longBitsToDouble(bits[i]);
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }
}
