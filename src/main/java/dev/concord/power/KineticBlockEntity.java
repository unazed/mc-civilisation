package dev.concord.power;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A kinetic part's speed (rad/s about its axis' positive direction), kept so a network loaded
 * again starts turning as it was, and sent to clients when it changes enough to see. The client
 * turns it smoothly from that: its angle carries on where it was when a new speed comes.
 */
public class KineticBlockEntity extends BlockEntity {
    private float speed;
    /** Client: the angle at time 0 that keeps the turn continuous across speed changes. */
    private double offset;

    public KineticBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.KINETIC_ENTITY.get(), pos, state);
    }

    protected KineticBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public float speed() {
        return speed;
    }

    /** Server: a new speed from the network, sent on when it's moved by a noticeable amount. */
    public void sync(float now) {
        // A crawl too slow to see is a stop, and a stop always goes out: a speed left a hair off
        // zero on the client turned stopped parts slowly forever (and to an arbitrary angle when
        // loaded, the angle being speed × game time).
        if (Math.abs(now) < 0.005f) now = 0;
        if (now == speed) return;
        float d = Math.abs(now - speed);
        if (now != 0 && (d < 0.005f || d < 0.03f * Math.abs(speed) && Math.signum(now) == Math.signum(speed))) return;
        speed = now;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Client: the angle (radians) at this time. */
    public double angle(float partialTick) {
        if (level == null) return offset;
        return offset + speed * (level.getGameTime() + partialTick) / 20.0;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) Power.changed(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) Power.changed(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putFloat("speed", speed);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        float now = tag.getFloat("speed");
        if (level != null && level.isClientSide) {
            double t = level.getGameTime() / 20.0;
            offset = offset + speed * t - now * t;
        }
        speed = now;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("speed", speed);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
