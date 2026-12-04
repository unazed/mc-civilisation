package dev.concord.network;

import dev.concord.Concord;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server to client: open a Workbench. Each option is a settlement block, whether it's unlocked
 * (and by which tech), and what it needs from the stockpiles against what they hold.
 */
public record WorkbenchViewPayload(BlockPos workbench, String settlement, List<Option> options) implements CustomPacketPayload {

    /** label is a translation key (an item, or an "any of" tag); have is what the stockpiles hold. */
    public record Need(String label, int count, long have) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Need> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Need::label,
                ByteBufCodecs.VAR_INT, Need::count,
                ByteBufCodecs.VAR_LONG, Need::have,
                Need::new);
    }

    /** group: which of the Workbench's groups it's listed under (Construction.group). */
    public record Option(String block, ItemStack icon, boolean unlocked, String tech, String group, List<Need> needs) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Option> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Option::block,
                ItemStack.OPTIONAL_STREAM_CODEC, Option::icon,
                ByteBufCodecs.BOOL, Option::unlocked,
                ByteBufCodecs.STRING_UTF8, Option::tech,
                ByteBufCodecs.STRING_UTF8, Option::group,
                Need.STREAM_CODEC.apply(ByteBufCodecs.list()), Option::needs,
                Option::new);

        public boolean affordable() {
            return needs.stream().allMatch(n -> n.have() >= n.count());
        }
    }

    public static final Type<WorkbenchViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "workbench_view"));

    public static final StreamCodec<RegistryFriendlyByteBuf, WorkbenchViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, WorkbenchViewPayload::workbench,
            ByteBufCodecs.STRING_UTF8, WorkbenchViewPayload::settlement,
            Option.STREAM_CODEC.apply(ByteBufCodecs.list()), WorkbenchViewPayload::options,
            WorkbenchViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
