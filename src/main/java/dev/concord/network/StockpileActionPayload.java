package dev.concord.network;

import dev.concord.Concord;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Client to server: a click in the stockpile grid. item is the entry clicked (or the item dropped). */
public record StockpileActionPayload(Action action, ItemStack item) implements CustomPacketPayload {

    public enum Action {
        /** Empty hand: pick up a stack (left) or half a stack (right). */
        TAKE_STACK, TAKE_HALF,
        /** Shift + left-click: move a stack into the inventory. */
        TAKE_TO_INVENTORY,
        /** Shift + left-click on an entry with none left: free its containers. */
        UNASSIGN,
        /** Holding items over the grid: store all of them (left) or one (right). */
        INSERT_ALL, INSERT_ONE,
        /** Holding items over a free slot: assign a free container to them, then store them. */
        ASSIGN_INSERT,
        /** A reference (e.g. dragged from JEI): assign a free container, store nothing. */
        ASSIGN_GHOST
    }

    public static final Type<StockpileActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "stockpile_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StockpileActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.map(i -> i >= 0 && i < Action.values().length ? Action.values()[i] : Action.TAKE_STACK, Action::ordinal), StockpileActionPayload::action,
            ItemStack.OPTIONAL_STREAM_CODEC, StockpileActionPayload::item,
            StockpileActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
