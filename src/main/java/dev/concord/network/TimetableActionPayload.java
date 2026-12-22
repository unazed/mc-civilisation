package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/**
 * Client to server: a change from the Timetables page or the People page. A job's own week goes by
 * Week.JOBS and its profession: it can be edited and "reset", as the standard one. Actions on timetable:
 * "new" and "rename" (to value), "delete" ("" is the standard week: it can't be renamed or
 * deleted, "reset" puts it back to the config's); on its day (0 to 6) "add_block", "meal+", "meal-",
 * "copy" (that day onto the days in value, digits: "0123456" for every day), and on the day's
 * block at index "kind" (cycle), "kind:job", "kind:farm", "kind:study",
 * "start+", "start-", "end+", "end-", "remove". "assign" puts villager on timetable ("" for the
 * standard week).
 */
public record TimetableActionPayload(String timetable, String action, int day, int index, String value, UUID villager)
        implements CustomPacketPayload {
    public static final Type<TimetableActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "timetable_action"));

    public static final StreamCodec<ByteBuf, TimetableActionPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, TimetableActionPayload::timetable,
            ByteBufCodecs.STRING_UTF8, TimetableActionPayload::action,
            ByteBufCodecs.VAR_INT, TimetableActionPayload::day,
            ByteBufCodecs.VAR_INT, TimetableActionPayload::index,
            ByteBufCodecs.STRING_UTF8, TimetableActionPayload::value,
            UUIDUtil.STREAM_CODEC, TimetableActionPayload::villager,
            TimetableActionPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
